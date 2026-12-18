#!/usr/bin/env python3
"""Bounded, local-only reliability experiments in an isolated Compose project."""
import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timezone
import hashlib
import hmac
import http.cookiejar
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
import re
from pathlib import Path
import secrets
import socket
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
import uuid

ROOT=Path(__file__).resolve().parents[1]
PROVIDER_TOKEN='local-provider-service-token-change-before-deploy'
SCENARIOS={}

def scenario(name):
    def wrap(fn): SCENARIOS[name]=fn;return fn
    return wrap

def free_port():
    with socket.socket() as s:
        s.bind(('127.0.0.1',0));return s.getsockname()[1]

def now(): return datetime.now(timezone.utc).isoformat()

def source_fingerprint():
    digest=hashlib.sha256()
    files=sorted((ROOT/'backend').rglob('*.java'))+sorted((ROOT/'experiments').glob('*.py'))
    files += [ROOT/'docker-compose.yml',ROOT/'scripts'/'check-financial-invariants.py']
    for path in files:
        if 'target' in path.parts:continue
        digest.update(str(path.relative_to(ROOT)).encode());digest.update(path.read_bytes())
    return digest.hexdigest()

def require(value,message):
    if not value: raise AssertionError(message)

def until(fn,seconds=45):
    deadline=time.monotonic()+seconds
    while time.monotonic()<deadline:
        value=fn()
        if value:return value
        time.sleep(.25)
    raise AssertionError(f'Condition did not resolve within {seconds}s')

class Lab:
    def __init__(self,seed,output,keep=False,amount_paise=100000,target_provider='ALPHA',
                 concurrency=64,fault_duration_ms=400,routing_strategy='STATIC'):
        self.seed=seed;self.output=output;self.keep=keep
        self.amount_paise=amount_paise;self.target_provider=target_provider
        self.concurrency=concurrency;self.fault_duration_ms=fault_duration_ms
        self.routing_strategy=routing_strategy
        self.project='paysentinel_lab_'+uuid.uuid4().hex[:10]
        self.ports={name:free_port() for name in ['POSTGRES_PORT','PROVIDER_ALPHA_DB_PORT','PROVIDER_BETA_DB_PORT','PROVIDER_GAMMA_DB_PORT','REDIS_PORT','KAFKA_HOST_PORT','BACKEND_PORT','PROVIDER_ALPHA_PORT','PROVIDER_BETA_PORT','PROVIDER_GAMMA_PORT','LAB_RECEIVER_PORT','TOXIPROXY_API_PORT']}
        self.env={**os.environ,'COMPOSE_PROJECT_NAME':self.project,'WEBHOOK_LAB_RECEIVER_ALLOWED':'true','LAB_ALPHA_PROVIDER_URL':'http://toxiproxy:18081',**{k:str(v) for k,v in self.ports.items()}}
        self.base=f"http://127.0.0.1:{self.ports['BACKEND_PORT']}"
        self.timeline=[];self.started=False;self.client=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def event(self,action,**details): self.timeline.append({'at':now(),'action':action,**details})
    def compose(self,*args,check=True,input=None,timeout=180):
        try:
            return subprocess.run(['docker','compose','--profile','app','--profile','lab',*args],cwd=ROOT,env=self.env,text=True,input=input,capture_output=True,timeout=timeout,check=check)
        except subprocess.CalledProcessError as error:
            raise RuntimeError(f"Compose {' '.join(args)} failed: {(error.stderr or error.stdout)[-1500:]}") from error
    def sql(self,query,service='postgres',database='paysentinel',user='paysentinel_migrator'):
        return self.compose('exec','-T',service,'psql','-X','-q','-A','-t','-v','ON_ERROR_STOP=1','-U',user,'-d',database,'-c',query,timeout=30).stdout.strip()
    def scalar(self,query,**kwargs): return self.sql('SELECT '+query,**kwargs).splitlines()[-1]
    def provider_scalar(self,code,query):
        service={'ALPHA':'provider-db','BETA':'beta-db','GAMMA':'gamma-db'}[code]
        return self.scalar(query,service=service,database='provider_'+code.lower(),user='provider_'+code.lower())
    def start(self):
        require(self.project.startswith('paysentinel_lab_'),'Unsafe Compose project name')
        self.event('start_isolated_project',project=self.project,ports=self.ports)
        self.started=True
        self.compose('up','-d','--wait','postgres','provider-db','beta-db','gamma-db','redis','kafka','lab-receiver','toxiproxy',timeout=240)
        until(lambda:self.proxy('/version',method='GET',quiet=True),30)
        self.proxy('/proxies',{'name':'alpha','listen':'0.0.0.0:18081','upstream':'provider-alpha:8081'})
        self.compose('exec','-T','postgres','psql','-v','ON_ERROR_STOP=1','-U','paysentinel_migrator','-d','paysentinel',input="""
          DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='paysentinel_app') THEN
           CREATE ROLE paysentinel_app LOGIN PASSWORD 'local-app-only'; END IF; END $$;
          GRANT CONNECT ON DATABASE paysentinel TO paysentinel_app;
          GRANT USAGE ON SCHEMA public TO paysentinel_app;
          ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT,INSERT,UPDATE,DELETE ON TABLES TO paysentinel_app;
        """)
        self.compose('up','-d','provider-alpha','provider-beta','provider-gamma','payment-core',timeout=180)
        until(lambda:self.health(),90)
        self.event('services_healthy')
    def health(self):
        try:
            with urllib.request.urlopen(self.base+'/actuator/health',timeout=2) as r:return r.status==200
        except Exception:return False
    def stop(self):
        if not self.started:return
        if self.keep:
            self.compose('up','-d','--wait','redis','kafka','lab-receiver','toxiproxy',timeout=120)
            self.compose('up','-d','payment-core','provider-alpha','provider-beta','provider-gamma',timeout=90)
            until(self.health,90);self.reset_providers()
            self.event('preserved_isolated_project_after_fault_restoration')
        else:
            self.event('stop_isolated_project')
            self.compose('down','-v','--remove-orphans',check=False,timeout=180)
    def request(self,path,body=None,method=None,headers=None,auth=True,timeout=20):
        headers=dict(headers or {})
        if body is not None:
            data=json.dumps(body,separators=(',',':')).encode();headers['Content-Type']='application/json'
            if auth and not path.startswith('/api/v1/checkout') and 'X-CSRF-TOKEN' not in headers and not headers.get('Authorization','').startswith('Bearer '):
                with self.client.open(self.base+'/api/v1/auth/csrf',timeout=timeout) as r: csrf=json.load(r)
                headers[csrf['headerName']]=csrf['token']
        else:data=None
        req=urllib.request.Request(self.base+path,data=data,headers=headers,method=method or ('POST' if body is not None else 'GET'))
        try:
            opener=self.client.open if auth else urllib.request.urlopen
            with opener(req,timeout=timeout) as r:return r.status,json.loads(r.read() or b'{}')
        except urllib.error.HTTPError as e:
            raw=e.read()
            try: payload=json.loads(raw)
            except Exception: payload={'detail':raw.decode(errors='replace')[:300]}
            return e.code,payload
    def ok(self,path,body=None,method=None,headers=None,auth=True,timeout=20):
        status,value=self.request(path,body,method,headers,auth,timeout)
        require(200<=status<300,f'{path}: HTTP {status} {value}')
        return value
    def merchant(self):
        email=f'lab-{uuid.uuid4()}@synthetic.test';password=secrets.token_urlsafe(24)
        self.ok('/api/v1/auth/register',{'email':email,'password':password,'businessName':'Isolated Lab Merchant'})
        self.ok('/api/v1/auth/login',{'email':email,'password':password})
        profile=self.ok('/api/v1/auth/me')
        self.sql(f"INSERT INTO user_roles(user_id,role) VALUES ('{uuid.UUID(profile['userId'])}','ENGINEER') ON CONFLICT DO NOTHING")
        self.ok('/api/v1/auth/login',{'email':email,'password':password})
        profile=self.ok('/api/v1/auth/me');self.event('merchant_created',merchant=profile['merchantId'])
        return profile
    def order(self,amount=100000):
        return self.ok('/api/v1/orders',{'merchantReference':str(uuid.uuid4()),'amountPaise':amount,'currency':'INR','description':'Isolated synthetic experiment','metadata':{},'expiresInSeconds':3600},headers={'Idempotency-Key':str(uuid.uuid4())})
    def checkout(self,order):
        return self.ok('/api/v1/orders/'+order['id']+'/checkout-sessions',{})['checkoutUrl'].split('#token=')[1]
    def pay(self,token,key=None,instrument='upi_success',timeout=30):
        return self.request('/api/v1/checkout/payments',{'method':'UPI','instrument':instrument},headers={'X-Checkout-Token':token,'Idempotency-Key':key or str(uuid.uuid4())},auth=False,timeout=timeout)
    def purchase(self,instrument='upi_success',amount=100000):
        order=self.order(amount);token=self.checkout(order);status,payment=self.pay(token,instrument=instrument)
        require(status in (200,202),f'payment HTTP {status} {payment}')
        return order,payment
    def provider_behavior(self,code,**changes):
        port=self.ports['PROVIDER_'+code+'_PORT'];url=f'http://127.0.0.1:{port}/provider/v1/behavior'
        headers={'X-Provider-Token':PROVIDER_TOKEN}
        with urllib.request.urlopen(urllib.request.Request(url,headers=headers),timeout=10) as r: current=json.load(r)
        current.update(changes)
        req=urllib.request.Request(url,data=json.dumps(current).encode(),method='PUT',headers={**headers,'Content-Type':'application/json'})
        with urllib.request.urlopen(req,timeout=10) as r: result=json.load(r)
        self.event('provider_behavior',provider=code,behavior=result)
        return result
    def reset_providers(self):
        try:
            self.proxy('/proxies/alpha/toxics/latency',method='DELETE',quiet=True)
            self.proxy('/proxies/alpha',{'enabled':True})
        except Exception as e:self.event('proxy_restore_failed',error=str(e))
        for code in ('ALPHA','BETA','GAMMA'):
            try:self.provider_behavior(code,unavailable=False,latencyMs=0,declinePercent=0,lostResponsePercent=0,reportAmountOffsetPaise=0,seed=self.seed)
            except Exception as e:self.event('provider_restore_failed',provider=code,error=str(e))
        until(lambda:all(self.scalar(f"outcome FROM provider_health_samples WHERE provider_code='{code}' AND operation='HEALTH' ORDER BY created_at DESC LIMIT 1")=='HEALTHY' for code in ('ALPHA','BETA','GAMMA')),30)
    def proxy(self,path,body=None,method=None,quiet=False):
        url=f"http://127.0.0.1:{self.ports['TOXIPROXY_API_PORT']}"+path
        request=urllib.request.Request(url,data=None if body is None else json.dumps(body).encode(),
            headers={'Content-Type':'application/json'} if body is not None else {},method=method or ('POST' if body is not None else 'GET'))
        try:
            with urllib.request.urlopen(request,timeout=5) as response:
                raw=response.read();return json.loads(raw) if raw else {'status':response.status}
        except Exception:
            if quiet:return None
            raise
    def config_routing(self,code,policy='STATIC'):
        for item in ('ALPHA','BETA','GAMMA'):
            self.ok('/api/v1/operations/providers/configurations',{'providerCode':item,'enabled':True,'supportedMethods':['UPI','CARD'],'weight':100,'costBasisPoints':100,'priority':{'ALPHA':1,'BETA':2,'GAMMA':3}[item]})
        self.ok('/api/v1/operations/providers/policy',{'strategy':policy,'preferredProvider':code})
    def invariant_report(self,merchant):
        args=[sys.executable,'scripts/check-financial-invariants.py','--quiescent','--merchant-id',merchant]
        result=subprocess.run(args,cwd=ROOT,env=self.env,capture_output=True,text=True,timeout=60)
        require(result.returncode in (0,1),f'Independent checker could not run: {result.stderr[:500]}')
        return json.loads(result.stdout)

@scenario('duplicate_payment_storm')
def duplicate_storm(lab,count=1000,prewarm=True):
    require(1<=count<=1000,'Storm count must be 1..1000')
    merchant=lab.merchant();lab.config_routing(lab.target_provider)
    order=lab.order(lab.amount_paise);token=lab.checkout(order);key=str(uuid.uuid4())
    if prewarm:
        initial_status,initial=lab.pay(token,key)
        require(initial_status==200 and initial['state']=='CAPTURED','Initial payment did not reach a known captured state')
    headers={'X-Checkout-Token':token,'Idempotency-Key':key}
    start=threading.Event();durations=[];responses=[]
    def send(_):
        start.wait();t=time.monotonic()
        try:status,payment=lab.pay(token,key,timeout=8)
        except Exception as exc:status,payment=-1,{'detail':type(exc).__name__+': '+str(exc)}
        return status,payment,time.monotonic()-t
    workers=min(count,lab.concurrency)
    with ThreadPoolExecutor(max_workers=workers) as pool:
        jobs=[pool.submit(send,i) for i in range(count)];start.set()
        for job in as_completed(jobs):
            status,payment,elapsed=job.result();responses.append((status,payment));durations.append(elapsed)
    ids={v.get('id') for s,v in responses if s in (200,202)}-{None}
    pid=lab.scalar(f"id FROM payments WHERE order_id='{order['id']}'")
    require(pid and ids<={pid},f'HTTP responses disagreed with persisted payment: {ids} vs {pid}')
    require(lab.scalar(f"state FROM payments WHERE id='{pid}'")=='CAPTURED','Storm did not leave one captured payment')
    debits=int(lab.provider_scalar(lab.target_provider,f"count(*) FROM customer_debits WHERE payment_reference='{pid}'"))
    journals=int(lab.scalar(f"count(*) FROM ledger_journals WHERE source_type='PAYMENT_CAPTURE' AND source_id='{pid}'"))
    require((debits,journals)==(1,1),f'debits={debits} journals={journals}')
    require(lab.scalar(f"count(*) FROM payments WHERE order_id='{order['id']}'")=='1','Storm created multiple logical payments')
    lab.event('storm_completed',submitted=count,concurrency=workers,payment=pid,debits=debits,journals=journals)
    return merchant,{'paymentId':pid,'initialCaptureBeforeStorm':prewarm,'duplicateRequestsSubmitted':count,'concurrency':workers,'accepted':sum(s in (200,202) for s,_ in responses),'transportOrHttpFailures':sum(s not in (200,202) for s,_ in responses),'logicalPayments':1,'providerDebits':debits,'captureJournals':journals,'latenciesMs':[round(x*1000,2) for x in durations]}

@scenario('lost_provider_response')
def lost_response(lab,count=1):
    merchant=lab.merchant();_,payment=lab.purchase('upi_lost_response');pid=payment['id']
    require(payment['state']=='UNKNOWN','Lost response did not leave UNKNOWN')
    require(payment['providerCode']=='ALPHA','Unexpected original provider')
    resolved=lab.ok('/api/v1/payments/'+pid+'/recheck',{})
    require(resolved['state']=='CAPTURED','Original provider recheck did not resolve')
    debits=int(lab.provider_scalar('ALPHA',f"count(*) FROM customer_debits WHERE payment_reference='{pid}'"))
    require(debits==1,'Lost response caused duplicate debit')
    lab.event('unknown_recovered',payment=pid,provider='ALPHA',debits=debits)
    return merchant,{'paymentId':pid,'initialState':'UNKNOWN','finalState':resolved['state'],'providerDebits':debits}

@scenario('provider_outage')
def provider_outage(lab,count=1):
    merchant=lab.merchant();lab.config_routing('ALPHA');lab.provider_behavior('ALPHA',unavailable=True)
    until(lambda:lab.sql("SELECT outcome FROM provider_health_samples WHERE provider_code='ALPHA' AND operation='HEALTH' ORDER BY created_at DESC LIMIT 1")=='INFRA_FAILURE',25)
    _,fallback=lab.purchase();require(fallback['state']=='CAPTURED','Fallback payment not captured')
    require(fallback['providerCode']=='BETA',f"Expected Beta fallback, got {fallback['providerCode']}")
    lab.config_routing('BETA');_,unknown=lab.purchase('upi_lost_response');require(unknown['state']=='UNKNOWN','Expected unknown on Beta')
    lab.provider_behavior('BETA',unavailable=True);lab.config_routing('GAMMA')
    unresolved=lab.ok('/api/v1/payments/'+unknown['id']+'/recheck',{})
    require(unresolved['state']=='UNKNOWN','Uncertain payment was incorrectly rerouted')
    lab.provider_behavior('BETA',unavailable=False)
    resolved=until(lambda:(p if (p:=lab.ok('/api/v1/payments/'+unknown['id']+'/recheck',{}))['state']=='CAPTURED' else None),30)
    beta_debits=int(lab.provider_scalar('BETA',f"count(*) FROM customer_debits WHERE payment_reference='{unknown['id']}'"))
    gamma_debits=int(lab.provider_scalar('GAMMA',f"count(*) FROM customer_debits WHERE payment_reference='{unknown['id']}'"))
    require((beta_debits,gamma_debits)==(1,0),'Unknown payment moved providers or duplicated debit')
    lab.provider_behavior('ALPHA',unavailable=False)
    lab.event('outage_recovered',fallback=fallback['id'],sticky=unknown['id'])
    return merchant,{'fallbackProvider':fallback['providerCode'],'unknownProvider':unknown['providerCode'],'unknownFinalState':resolved['state'],'betaDebits':beta_debits,'gammaDebits':gamma_debits}

@scenario('crash_after_financial_commit')
def crash_after_commit(lab,count=1):
    merchant=lab.merchant();lab.compose('stop','kafka',timeout=45);lab.event('kafka_stopped')
    try:
        _,payment=lab.purchase();pid=payment['id'];require(payment['state']=='CAPTURED','Capture did not commit')
        event=lab.scalar(f"status FROM outbox_events WHERE aggregate_id='{pid}' AND event_type='payment.captured'")
        require(event in ('PENDING','CLAIMED'),'Outbox event not durable before crash')
        lab.compose('stop','payment-core',timeout=45);lab.event('gateway_stopped_after_commit',payment=pid)
    finally:
        lab.compose('up','-d','--wait','kafka',timeout=120);lab.compose('up','-d','payment-core',timeout=90);until(lab.health,90)
    published=until(lambda:lab.scalar(f"status FROM outbox_events WHERE aggregate_id='{pid}' AND event_type='payment.captured'")=='PUBLISHED',90)
    journal=int(lab.scalar(f"count(*) FROM ledger_journals WHERE source_id='{pid}' AND source_type='PAYMENT_CAPTURE'"))
    require(published and journal==1,'Committed financial event did not recover')
    lab.event('event_published_after_restart',payment=pid)
    return merchant,{'paymentId':pid,'beforeCrashEvent':event,'afterRestartEvent':'PUBLISHED','captureJournals':journal}

@scenario('duplicate_event_delivery')
def duplicate_event(lab,count=3):
    require(2<=count<=20,'Duplicate count must be 2..20')
    merchant=lab.merchant();_,payment=lab.purchase();pid=payment['id']
    row=json.loads(lab.scalar(f"row_to_json(t) FROM (SELECT id,merchant_id,aggregate_type,aggregate_id,aggregate_version,event_type,schema_version,payload,correlation_id,created_at FROM outbox_events WHERE aggregate_id='{pid}' AND event_type='payment.captured') t"))
    until(lambda:lab.scalar(f"count(*) FROM processed_events WHERE event_id='{row['id']}'")=='1',45)
    envelope={'id':row['id'],'merchantId':row['merchant_id'],'aggregateType':row['aggregate_type'],'aggregateId':row['aggregate_id'],'aggregateVersion':row['aggregate_version'],'eventType':row['event_type'],'schemaVersion':row['schema_version'],'payload':row['payload'],'correlationId':row['correlation_id'],'createdAt':row['created_at']}
    raw=json.dumps(envelope,separators=(',',':'))+'\n'
    for _ in range(count):
        lab.compose('exec','-T','kafka','/opt/kafka/bin/kafka-console-producer.sh','--bootstrap-server','localhost:9092','--topic','paysentinel.events.v1',input=raw,timeout=30)
    time.sleep(2)
    markers=int(lab.scalar(f"count(*) FROM processed_events WHERE event_id='{row['id']}'"))
    journals=int(lab.scalar(f"count(*) FROM ledger_journals WHERE source_id='{pid}' AND source_type='PAYMENT_CAPTURE'"))
    require((markers,journals)==(1,1),'Duplicate event caused duplicate processing or journal')
    lab.event('duplicate_events_delivered',event=row['id'],duplicates=count)
    return merchant,{'eventId':row['id'],'duplicatesInjected':count,'consumerMarkers':markers,'captureJournals':journals}

@scenario('concurrent_refunds')
def concurrent_refunds(lab,count=2):
    merchant=lab.merchant();_,payment=lab.purchase();pid=payment['id']
    secret=lab.ok('/api/v1/merchants/api-keys',{'name':'Lab refund race'})['secret']
    key1,key2=str(uuid.uuid4()),str(uuid.uuid4())
    start=threading.Event()
    def refund(key):
        start.wait();return lab.request('/api/v1/payments/'+pid+'/refunds',{'amountPaise':70000,'scenario':'success'},headers={'Idempotency-Key':key,'Authorization':'Bearer '+secret})
    with ThreadPoolExecutor(max_workers=2) as pool:
        a=pool.submit(refund,key1);b=pool.submit(refund,key2);start.set();responses=[a.result(),b.result()]
    succeeded=sum(status in (200,202) and body.get('status')=='SUCCEEDED' for status,body in responses)
    blocked=sum(status==409 for status,_ in responses)
    total=int(lab.scalar(f"coalesce(sum(amount_paise),0) FROM refunds WHERE payment_id='{pid}' AND status='SUCCEEDED'"))
    require((succeeded,blocked,total)==(1,1,70000),f'Unexpected refund outcomes: {responses}, total={total}')
    lab.event('refund_race_completed',payment=pid,succeeded=succeeded,blocked=blocked)
    return merchant,{'paymentId':pid,'successfulRefunds':succeeded,'rejectedRefunds':blocked,'refundedPaise':total}

INVARIANTS={
 'balancedJournals':('journalBalance','Every posted journal has equal debit and credit'),
 'paymentUniqueness':('paymentUniqueness','Each order has at most one successful capture'),
 'providerDebitUniqueness':('providerDebit','Each captured payment has one matching original-provider debit'),
 'refundBounds':('refundBounds','Refunded and reserved amounts stay within captured gross'),
 'ledgerProjection':('balanceProjection','Stored balances equal posted ledger entries'),
 'settlementCorrectness':('settlementFunding','Allocations do not exceed funded merchant obligations'),
 'stateTransitions':('stateHistory','Persisted transitions follow the payment state machine'),
 'financialEvents':('financialEventConsistency','Every current-book capture has one durable outbox event'),
 'consumerIdempotency':('consumerDeduplication','Duplicate delivery has one logical consumer marker'),
 'merchantIsolation':('tenantIsolation','Financial records belong to their merchant'),
 'providerReconciliation':('providerLifecycle','Provider lifecycle records match internal operations'),
 'boundedRecovery':('boundedRecovery','Recovery jobs respect bounded attempts and resolution evidence'),
}

def summarize_latency(values):
    if not values:return {}
    ordered=sorted(values)
    def percentile(p):return ordered[min(len(ordered)-1,int((len(ordered)-1)*p))]
    return {'p50Ms':percentile(.5),'p95Ms':percentile(.95),'p99Ms':percentile(.99),'maxMs':ordered[-1]}

def markdown(report):
    lines=[f"# {report['scenario'].replace('_',' ').title()}","",f"Result: **{report['status']}**",'',f"Run: `{report['runId']}`",f"Seed: `{report['config']['seed']}`",'']
    if report.get('error'):lines.extend([f"Error: {report['error']}",''])
    lines.extend(['## Observed metrics','', '```json',json.dumps(report.get('metrics',{}),indent=2),'```','', '## Independent invariants',''])
    for name,check in report.get('invariants',{}).items():lines.append(f"- {name}: **{check['status']}**; checked {check['observed']['checked']} records")
    lines.extend(['','## Timeline',''])
    for event in report['timeline']:lines.append(f"- {event['at']}: {event['action']}")
    lines.extend(['','## Limits','', 'Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.'])
    return '\n'.join(lines)+'\n'

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    choice=parser.add_mutually_exclusive_group(required=True)
    choice.add_argument('--scenario',choices=sorted(SCENARIOS))
    choice.add_argument('--all',action='store_true',help='run the 15 mandatory scenarios and differential comparison')
    choice.add_argument('--stop-project',help='emergency stop for an isolated paysentinel_lab project')
    choice.add_argument('--replay',type=Path,help='replay a prior scenario report configuration')
    parser.add_argument('--seed',type=int,default=1)
    parser.add_argument('--count',type=int,default=1000)
    parser.add_argument('--output',type=Path,default=ROOT/'experiments'/'reports')
    parser.add_argument('--keep',action='store_true',help='keep only the newly created isolated Compose project for debugging')
    parser.add_argument('--amount-paise',type=int,default=100000)
    parser.add_argument('--provider',choices=['ALPHA','BETA','GAMMA'],default='ALPHA')
    parser.add_argument('--concurrency',type=int,default=64)
    parser.add_argument('--fault-duration-ms',type=int,default=400)
    parser.add_argument('--routing-strategy',choices=['STATIC','ROUND_ROBIN','HEALTH_AWARE'],default='STATIC')
    args=parser.parse_args()
    if args.stop_project:
        require(re.fullmatch(r'paysentinel_lab_[0-9a-f]{10}',args.stop_project),'Only isolated lab projects can be stopped')
        env={**os.environ,'COMPOSE_PROJECT_NAME':args.stop_project}
        subprocess.run(['docker','compose','--profile','app','--profile','lab','down','-v','--remove-orphans'],cwd=ROOT,env=env,check=True,timeout=180)
        print(json.dumps({'result':'STOPPED','project':args.stop_project}))
        return 0
    if args.replay:
        previous=json.loads(args.replay.read_text())
        require(previous['scenario'] in SCENARIOS,'Replay scenario is not allowlisted')
        args.scenario=previous['scenario'];args.seed=int(previous['config']['seed']);args.count=int(previous['config']['count'])
        args.amount_paise=int(previous['config'].get('amountPaise',100000))
        args.provider=previous['config'].get('provider','ALPHA')
        args.concurrency=int(previous['config'].get('concurrency',64))
        args.fault_duration_ms=int(previous['config'].get('faultDurationMs',400))
        args.routing_strategy=previous['config'].get('routingStrategy','STATIC')
    require(0<=args.seed<=2**31-1,'Seed out of range')
    require(1<=args.count<=1000,'Count out of range')
    require(20000<=args.amount_paise<=100000000,'Synthetic amount out of range')
    require(1<=args.concurrency<=64,'Concurrency out of range')
    require(200<=args.fault_duration_ms<=2000,'Fault duration out of range')
    require(args.provider in ('ALPHA','BETA','GAMMA'),'Provider out of range')
    require(args.routing_strategy in ('STATIC','ROUND_ROBIN','HEALTH_AWARE'),'Routing strategy out of range')
    suite_id=datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')+'-'+uuid.uuid4().hex[:8]
    selected=list(SCENARIOS) if args.all else [args.scenario]
    defaults={'duplicate_payment_storm':1000,'duplicate_event_delivery':3,'concurrent_refunds':2,
              'concurrent_settlements':2,'multiple_recovery_workers':2,'mixed_workload':20,
              'differential_reference':20}
    lab=Lab(args.seed,args.output,args.keep,args.amount_paise,args.provider,
            args.concurrency,args.fault_duration_ms,args.routing_strategy)
    git=subprocess.run(['git','rev-parse','HEAD'],cwd=ROOT,text=True,capture_output=True)
    git_commit=git.stdout.strip() if git.returncode==0 else None
    reports=[];startup_error=None;cleanup_error=None
    try:
        lab.start()
        for name in selected:
            count=defaults.get(name,1) if args.all else args.count
            run_id=suite_id+'-'+name
            report={'runId':run_id,'scenario':name,'status':'ERROR','startedAt':now(),
                'config':{'seed':args.seed,'count':count,'isolated':True,'project':lab.project,
                          'amountPaise':args.amount_paise,'provider':args.provider,
                          'concurrency':args.concurrency,'faultDurationMs':args.fault_duration_ms,
                          'routingStrategy':args.routing_strategy},
                'environment':{'composeProject':lab.project,'ports':lab.ports,'gitCommit':git_commit,'sourceSha256':source_fingerprint()},'metrics':{},'timeline':[]}
            begin=len(lab.timeline);merchant=None
            try:
                lab.compose('up','-d','--wait','redis','kafka','lab-receiver','toxiproxy',timeout=120)
                lab.compose('up','-d','payment-core','provider-alpha','provider-beta','provider-gamma',timeout=90)
                until(lab.health,90)
                lab.reset_providers()
                merchant,metrics=SCENARIOS[name](lab,count)
                latencies=metrics.pop('latenciesMs',[])
                if latencies:metrics['latency']=summarize_latency(latencies)
                report['merchantId']=merchant['merchantId'];report['metrics']=metrics
                evidence=lab.invariant_report(merchant['merchantId']);report['independentChecker']=evidence
                report['invariants']={key:{'status':evidence['checks'][source]['status'],'expected':expected,
                    'observed':evidence['checks'][source],
                    'affectedRecords':[item['id'] for item in evidence['checks'][source]['failures']],
                    'supportingEvidence':{'source':'independent read-only database snapshots','check':source,'merchantId':merchant['merchantId']},
                    'timestamp':now(),'experimentReference':run_id}
                    for key,(source,expected) in INVARIANTS.items()}
                require(evidence['result']=='PASS',f"Independent checker: {evidence['result']}")
                report['status']='PASS'
            except Exception as exc:
                report['error']=f'{type(exc).__name__}: {exc}'
                try:
                    if merchant:report['independentChecker']=lab.invariant_report(merchant['merchantId'])
                except Exception as checker_error:report['checkerError']=str(checker_error)
            finally:
                report['finishedAt']=now();report['timeline']=lab.timeline[begin:]
                args.output.mkdir(parents=True,exist_ok=True)
                base=args.output/run_id
                (base.with_suffix('.json')).write_text(json.dumps(report,indent=2)+'\n')
                (base.with_suffix('.md')).write_text(markdown(report))
                reports.append({'scenario':name,'status':report['status'],'report':str(base.with_suffix('.json')),'error':report.get('error')})
                print(json.dumps(reports[-1]),flush=True)
                if args.all and name=='duplicate_payment_storm':
                    lab.compose('restart','payment-core',timeout=90)
                    until(lab.health,90)
                    lab.event('gateway_restarted_after_bounded_storm')
    except Exception as exc:
        startup_error=f'{type(exc).__name__}: {exc}'
    finally:
        try:lab.stop()
        except Exception as exc:cleanup_error=str(exc)
    if args.all:
        args.output.mkdir(parents=True,exist_ok=True)
        (args.output/(suite_id+'-index.json')).write_text(json.dumps({'suiteId':suite_id,'project':lab.project,
            'scenarios':reports,'startupError':startup_error,'cleanupError':cleanup_error},indent=2)+'\n')
    if startup_error:print(startup_error,file=sys.stderr)
    if cleanup_error:print('Cleanup failed: '+cleanup_error,file=sys.stderr)
    return 0 if not startup_error and not cleanup_error and len(reports)==len(selected) and all(x['status']=='PASS' for x in reports) else 1


@scenario('redis_outage')
def redis_outage(lab,count=1):
    merchant=lab.merchant();lab.ok('/api/v1/operations/risk/policy',{'enabled':True,'highAmountPaise':1000000000,'reviewScore':50,'blockScore':100,'merchantLimit':500,'instrumentLimit':300,'ipLimit':500,'customerLimit':300,'windowSeconds':60},method='PUT')
    first=lab.order();token=lab.checkout(first);key=str(uuid.uuid4());status,paid=lab.pay(token,key)
    require(status in (200,202) and paid['state']=='CAPTURED','Initial risk-approved payment failed')
    lab.compose('stop','redis',timeout=45);lab.event('redis_stopped')
    try:
        replay_status,replay=lab.pay(token,key)
        require(replay_status in (200,202) and replay.get('id')==paid['id'],'Durable idempotent replay failed during Redis outage')
        second=lab.order();second_token=lab.checkout(second);second_key=str(uuid.uuid4())
        unavailable_status,body=lab.pay(second_token,second_key)
        require(unavailable_status==503,f'New payment did not fail closed: {unavailable_status} {body}')
    finally:
        lab.compose('up','-d','--wait','redis',timeout=90);lab.event('redis_restored')
    status,recovered=lab.pay(second_token,second_key)
    require(status in (200,202) and recovered['state']=='CAPTURED','Payment did not resume after Redis recovery')
    return merchant,{'oldPaymentId':paid['id'],'replayStatusDuringOutage':replay_status,'newPaymentStatusDuringOutage':unavailable_status,'newPaymentAfterRecovery':recovered['state']}

@scenario('kafka_outage')
def kafka_outage(lab,count=1):
    merchant=lab.merchant();lab.compose('stop','kafka',timeout=45);lab.event('kafka_stopped')
    try:
        _,payment=lab.purchase();pid=payment['id'];require(payment['state']=='CAPTURED','Financial commit failed while Kafka was unavailable')
        pending=lab.scalar(f"status FROM outbox_events WHERE aggregate_id='{pid}' AND event_type='payment.captured'")
        require(pending in ('PENDING','CLAIMED'),'Outbox did not retain committed event')
    finally:
        lab.compose('up','-d','--wait','kafka',timeout=120);lab.event('kafka_restored')
    until(lambda:lab.scalar(f"status FROM outbox_events WHERE aggregate_id='{pid}' AND event_type='payment.captured'")=='PUBLISHED',90)
    until(lambda:lab.scalar(f"count(*) FROM processed_events WHERE event_id=(SELECT id FROM outbox_events WHERE aggregate_id='{pid}' AND event_type='payment.captured')")=='1',45)
    return merchant,{'paymentId':pid,'outboxDuringOutage':pending,'outboxAfterRecovery':'PUBLISHED','consumerMarkers':1}

@scenario('settlement_discrepancy')
def settlement_discrepancy(lab,count=1):
    merchant=lab.merchant();_,payment=lab.purchase();pid=payment['id']
    headers='provider_transaction_id,merchant_reference,payment_reference,transaction_type,amount_paise,currency,transaction_status,settlement_reference,occurred_at\n'
    row=f"{payment['providerReference']},,{pid},PAYMENT,99999,INR,CAPTURED,,2026-12-08T00:00:00Z\n"
    raw=(headers+row+row).encode()
    with lab.client.open(lab.base+'/api/v1/auth/csrf',timeout=10) as response:csrf=json.load(response)
    request=urllib.request.Request(lab.base+'/api/v1/operations/reconciliation/import',data=raw,headers={'Content-Type':'text/csv','X-Report-Name':'Synthetic corrupted report',csrf['headerName']:csrf['token']})
    with lab.client.open(request,timeout=20) as response:report=json.load(response)
    run=lab.ok('/api/v1/operations/reconciliation/run',{'reportId':report['id']})
    cases=lab.ok('/api/v1/operations/reconciliation/discrepancies?limit=100&offset=0')['items']
    matching=[x for x in cases if x['run_id']==run['id']]
    kinds={x['classification'] for x in matching}
    require({'AMOUNT_MISMATCH','DUPLICATE_REPORT_ENTRY'}<=kinds,f'Corrupted provider report was not detected: {kinds}')
    require(lab.ok('/api/v1/payments/'+pid)['state']=='CAPTURED','Reconciliation silently changed payment state')
    return merchant,{'paymentId':pid,'reportId':report['id'],'runId':run['id'],'classifications':sorted(kinds),'discrepancyCount':len(matching)}

@scenario('concurrent_settlements')
def concurrent_settlements(lab,count=2):
    merchant=lab.merchant();_,payment=lab.purchase()
    remittance=lab.ok('/api/v1/operations/remittances/'+payment['id']+'/run',{})
    require(remittance['status']=='COMPLETED','Provider remittance failed')
    amount=remittance['fundedPaise'];start=threading.Event()
    with lab.client.open(lab.base+'/api/v1/auth/csrf',timeout=10) as response:csrf=json.load(response)
    def settle(_):
        start.wait()
        return lab.request('/api/v1/operations/settlements/run',{'businessReference':'LAB-'+str(uuid.uuid4()),'amountPaise':amount,'scenario':'success'},headers={'Idempotency-Key':str(uuid.uuid4()),csrf['headerName']:csrf['token']})
    with ThreadPoolExecutor(max_workers=2) as pool:
        a=pool.submit(settle,1);b=pool.submit(settle,2);start.set();responses=[a.result(),b.result()]
    successes=[body for status,body in responses if status in (200,202) and body.get('status')=='COMPLETED']
    rejected=[status for status,_ in responses if status==409]
    total=int(lab.scalar(f"coalesce(sum(amount_paise),0) FROM settlements WHERE merchant_id='{merchant['merchantId']}' AND status='COMPLETED'"))
    require(len(successes)==1 and len(rejected)==1 and total==amount,f'Settlement race: {responses}, total={total}')
    return merchant,{'paymentId':payment['id'],'fundedPaise':amount,'completedSettlements':len(successes),'rejectedJobs':len(rejected),'paidPaise':total}

@scenario('multiple_recovery_workers')
def multiple_recovery_workers(lab,count=2):
    merchant=lab.merchant();_,payment=lab.purchase('upi_lost_response');pid=payment['id'];require(payment['state']=='UNKNOWN','Expected uncertain payment')
    recovery_start=time.monotonic()
    job=until(lambda:(items[0] if (items:=[x for x in lab.ok('/api/v1/engineering/recovery-jobs') if x['operation_id']==pid]) else None),30)
    start=threading.Event()
    with lab.client.open(lab.base+'/api/v1/auth/csrf',timeout=10) as response:csrf=json.load(response)
    def recheck(_):
        start.wait();return lab.request('/api/v1/engineering/recovery-jobs/'+job['id']+'/recheck',{},headers={csrf['headerName']:csrf['token']})
    with ThreadPoolExecutor(max_workers=2) as pool:
        a=pool.submit(recheck,1);b=pool.submit(recheck,2);start.set();responses=[a.result(),b.result()]
    final=until(lambda:(p if (p:=lab.ok('/api/v1/payments/'+pid))['state']=='CAPTURED' else None),30)
    recovery_seconds=time.monotonic()-recovery_start
    debits=int(lab.provider_scalar('ALPHA',f"count(*) FROM customer_debits WHERE payment_reference='{pid}'"))
    journals=int(lab.scalar(f"count(*) FROM ledger_journals WHERE source_id='{pid}' AND source_type='PAYMENT_CAPTURE'"))
    require((debits,journals)==(1,1),'Recovery workers duplicated financial effects')
    require(recovery_seconds<=30,'Recovery exceeded the experiment deadline')
    return merchant,{'paymentId':pid,'workerResponses':[s for s,_ in responses],'finalState':final['state'],'providerDebits':debits,'captureJournals':journals,'recoverySeconds':round(recovery_seconds,3),'deadlineSeconds':30}

@scenario('mixed_workload')
def mixed_workload(lab,count=20):
    require(4<=count<=100,'Mixed workload count must be 4..100')
    merchant=lab.merchant();lab.config_routing(lab.target_provider,lab.routing_strategy)
    lab.provider_behavior(lab.target_provider,latencyMs=25,lostResponsePercent=0,seed=lab.seed)
    tokens=[lab.checkout(lab.order(lab.amount_paise)) for _ in range(count)]
    start=time.monotonic();latencies=[];payments=[]
    def one(item):
        index,token=item
        instrument='upi_lost_response' if (index+lab.seed)%5==0 else 'upi_success'
        t=time.monotonic();status,p=lab.pay(token,instrument=instrument)
        return status,p,(time.monotonic()-t)*1000
    with ThreadPoolExecutor(max_workers=min(12,count,lab.concurrency)) as pool:
        for job in as_completed([pool.submit(one,item) for item in enumerate(tokens)]):
            status,p,elapsed=job.result();latencies.append(elapsed)
            require(status in (200,202),f'Mixed payment HTTP {status}: {p}')
            payments.append(p)
    resolved=[]
    for p in payments:
        final=until(lambda:(q if (q:=lab.ok('/api/v1/payments/'+p['id']+'/recheck',{}))['state']=='CAPTURED' else None),30)
        resolved.append(final)
    for p in resolved[:max(1,count//4)]:
        refund=lab.ok('/api/v1/payments/'+p['id']+'/refunds',{'amountPaise':10000,'scenario':'success'},headers={'Idempotency-Key':str(uuid.uuid4())})
        require(refund['status']=='SUCCEEDED','Mixed refund failed')
    for p in resolved:
        r=lab.ok('/api/v1/operations/remittances/'+p['id']+'/run',{})
        require(r['status']=='COMPLETED','Mixed remittance failed')
    payable=int(lab.scalar(f"coalesce(sum(CASE WHEN a.code='MERCHANT_PAYABLE' THEN CASE WHEN e.direction='CREDIT' THEN e.amount_paise ELSE -e.amount_paise END ELSE 0 END),0) FROM ledger_entries e JOIN ledger_accounts a ON a.id=e.account_id WHERE e.merchant_id='{merchant['merchantId']}'"))
    require(payable>0,'Mixed workload has no merchant payable')
    settlement=lab.ok('/api/v1/operations/settlements/run',{'businessReference':'LAB-'+str(uuid.uuid4()),'amountPaise':payable,'scenario':'success'},headers={'Idempotency-Key':str(uuid.uuid4())})
    require(settlement['status']=='COMPLETED','Mixed settlement failed')
    lab.provider_behavior(lab.target_provider,latencyMs=0,lostResponsePercent=0)
    elapsed=time.monotonic()-start
    return merchant,{'requests':count,'initialUnknown':sum(p['state']=='UNKNOWN' for p in payments),'captured':len(resolved),'refunds':max(1,count//4),'settledPaise':payable,'durationSeconds':round(elapsed,3),'throughputPaymentsPerSecond':round(count/elapsed,3),'latenciesMs':latencies}



@scenario('differential_reference')
def differential_reference(lab,count=20):
    require(2<=count<=50,'Differential count must be 2..50')
    from defective_reference import run as run_defective
    from tempfile import TemporaryDirectory
    with TemporaryDirectory(prefix='paysentinel-defective-') as directory:
        defective=run_defective(Path(directory)/'reference.sqlite',count)
    merchant,corrected=duplicate_storm(lab,count,prewarm=False)
    pid=corrected['paymentId'];start=threading.Event()
    secret=lab.ok('/api/v1/merchants/api-keys',{'name':'Lab differential race'})['secret']
    def refund(_):
        start.wait();return lab.request('/api/v1/payments/'+pid+'/refunds',{'amountPaise':70000,'scenario':'success'},headers={'Idempotency-Key':str(uuid.uuid4()),'Authorization':'Bearer '+secret})
    with ThreadPoolExecutor(max_workers=2) as pool:
        a=pool.submit(refund,1);b=pool.submit(refund,2);start.set();responses=[a.result(),b.result()]
    refunded=int(lab.scalar(f"coalesce(sum(amount_paise),0) FROM refunds WHERE payment_id='{pid}' AND status='SUCCEEDED'"))
    events=int(lab.scalar(f"count(*) FROM outbox_events WHERE aggregate_id='{pid}' AND event_type='payment.captured'"))
    corrected_checks={'singleCapture':corrected['logicalPayments']==1,'singleDebit':corrected['providerDebits']==1,
                      'refundBound':refunded<=100000,'durableCaptureEvent':events==1}
    require(all(corrected_checks.values()),f'Corrected behavior violated {corrected_checks}')
    require(all(not value for value in defective['checks'].values()),f'Defective reference did not reproduce all intended failures: {defective}')
    corrected.pop('latenciesMs',None)
    return merchant,{'workload':{'concurrentPaymentRequests':count,'concurrentRefunds':2},'defective':defective,
                     'corrected':{**corrected,'refundedPaise':refunded,'captureOutboxEvents':events,'checks':corrected_checks,
                                  'refundStatuses':[status for status,_ in responses]},
                     'rootCauses':['read-check-write idempotency race','missing refund reservation','missing transactional outbox'],
                     'corrections':['unique durable payment key and provider operation','locked refund capacity reservation','atomic capture journal and outbox']}



@scenario('merchant_endpoint_outage')
def merchant_endpoint_outage(lab,count=1):
    merchant=lab.merchant()
    issued=lab.ok('/api/v1/webhooks/endpoints',{'url':'http://lab-receiver:8088/hook','eventTypes':['payment.captured']})
    receiver=f"http://127.0.0.1:{lab.ports['LAB_RECEIVER_PORT']}"
    req=urllib.request.Request(receiver+'/control',data=json.dumps({'secret':issued['signingSecret'],'available':False}).encode(),headers={'Content-Type':'application/json'})
    with urllib.request.urlopen(req,timeout=5):pass
    _,payment=lab.purchase();pid=payment['id']
    def state():
        with urllib.request.urlopen(receiver+'/state',timeout=5) as r:return json.load(r)
    outage=until(lambda:(s if (s:=state())['outage']>0 else None),45)
    req=urllib.request.Request(receiver+'/control',data=json.dumps({'available':True}).encode(),headers={'Content-Type':'application/json'})
    with urllib.request.urlopen(req,timeout=5):pass
    def delivered_state():
        current=state()
        return current if any(e.get('payload',{}).get('paymentId')==pid for e in current['events'].values()) else None
    delivered=until(delivered_state,90)
    lab.event('merchant_receiver_restored',payment=pid,outageAttempts=outage['outage'])
    return merchant,{'paymentId':pid,'failedWebhookAttempts':outage['outage'],'validWebhookRequests':delivered['valid'],'deliveredEvents':len(delivered['events'])}

@scenario('webhook_signature_modification')
def webhook_signature_modification(lab,count=1):
    merchant=lab.merchant()
    issued=lab.ok('/api/v1/webhooks/endpoints',{'url':'http://lab-receiver:8088/hook','eventTypes':['payment.captured']})
    receiver=f"http://127.0.0.1:{lab.ports['LAB_RECEIVER_PORT']}"
    control=urllib.request.Request(receiver+'/control',data=json.dumps({'secret':issued['signingSecret'],'available':True}).encode(),headers={'Content-Type':'application/json'})
    with urllib.request.urlopen(control,timeout=5):pass
    _,payment=lab.purchase();pid=payment['id']
    def events():
        with urllib.request.urlopen(receiver+'/state',timeout=5) as r:return json.load(r)['events']
    until(lambda:any(e.get('payload',{}).get('paymentId')==pid for e in events().values()),60)
    event_id=str(uuid.uuid4());stamp=str(int(time.time()))
    original=json.dumps({'id':event_id,'payload':{'amountPaise':100000}},separators=(',',':')).encode()
    signature='v1='+hmac.new(issued['signingSecret'].encode(),stamp.encode()+b'.'+original,hashlib.sha256).hexdigest()
    tampered=json.dumps({'id':event_id,'payload':{'amountPaise':100001}},separators=(',',':')).encode()
    headers={'X-PaySentinel-Timestamp':stamp,'X-PaySentinel-Signature':signature,'X-PaySentinel-Event-Id':event_id,'Content-Type':'application/json'}
    request=urllib.request.Request(receiver+'/hook',data=tampered,headers=headers)
    try:
        with urllib.request.urlopen(request,timeout=5) as response:status=response.status
    except urllib.error.HTTPError as error:status=error.code
    require(status==401,f'Modified signed payload accepted: {status}')
    with urllib.request.urlopen(receiver+'/state',timeout=5) as r:state=json.load(r)
    require(event_id not in state['events'],'Tampered event persisted at merchant receiver')
    return merchant,{'paymentId':pid,'tamperedStatus':status,'invalidSignatures':state['invalid'],'acceptedCapturedEvents':len(state['events'])}

@scenario('out_of_order_callbacks')
def out_of_order_callbacks(lab,count=1):
    merchant=lab.merchant();_,payment=lab.purchase();pid=payment['id']
    require(payment['state']=='CAPTURED','Expected terminal payment before stale callback')
    before=int(lab.scalar(f"version FROM payments WHERE id='{pid}'"))
    status,result=lab.request('/api/v1/internal/provider-callbacks/ALPHA/'+pid,{'observedState':'AUTHORIZED'},headers={'X-Provider-Token':PROVIDER_TOKEN},auth=False)
    require(status==200 and result['state']=='CAPTURED',f'Stale callback regressed payment: {status} {result}')
    after=int(lab.scalar(f"version FROM payments WHERE id='{pid}'"))
    require(before==after,'Stale callback advanced terminal state version')
    invalid_status,_=lab.request('/api/v1/internal/provider-callbacks/ALPHA/'+pid,{'observedState':'DECLINED'},headers={'X-Provider-Token':'incorrect'},auth=False)
    require(invalid_status==401,'Unauthenticated provider callback was accepted')
    return merchant,{'paymentId':pid,'callbackObservedState':'AUTHORIZED','terminalStateAfterCallback':result['state'],'versionBefore':before,'versionAfter':after,'invalidTokenStatus':invalid_status}



@scenario('network_latency_and_interruption')
def network_latency_and_interruption(lab,count=1):
    merchant=lab.merchant();lab.config_routing('ALPHA')
    lab.proxy('/proxies/alpha/toxics',{'name':'latency','type':'latency','stream':'downstream','toxicity':1.0,'attributes':{'latency':lab.fault_duration_ms,'jitter':0}})
    try:
        start=time.monotonic();_,slow=lab.purchase(amount=lab.amount_paise);elapsed=(time.monotonic()-start)*1000
        require(slow['state']=='CAPTURED' and slow['providerCode']=='ALPHA','Slow provider did not capture safely')
        require(elapsed>=lab.fault_duration_ms-50,f'Toxiproxy did not add expected latency: {elapsed:.1f}ms')
    finally:lab.proxy('/proxies/alpha/toxics/latency',method='DELETE',quiet=True)
    lab.proxy('/proxies/alpha',{'enabled':False});lab.event('network_proxy_disabled',provider='ALPHA')
    try:
        until(lambda:lab.scalar("outcome FROM provider_health_samples WHERE provider_code='ALPHA' AND operation='HEALTH' ORDER BY created_at DESC LIMIT 1")=='INFRA_FAILURE',30)
        _,fallback=lab.purchase(amount=lab.amount_paise);require(fallback['providerCode']=='BETA' and fallback['state']=='CAPTURED','Network interruption did not route new payment to Beta')
    finally:lab.proxy('/proxies/alpha',{'enabled':True});lab.event('network_proxy_restored',provider='ALPHA')
    return merchant,{'latencyToxicMs':lab.fault_duration_ms,'observedPurchaseMs':round(elapsed,2),'slowPaymentId':slow['id'],'fallbackPaymentId':fallback['id'],'fallbackProvider':fallback['providerCode']}

if __name__=='__main__':sys.exit(main())

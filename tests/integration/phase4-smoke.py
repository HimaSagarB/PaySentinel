#!/usr/bin/env python3
"""Live synthetic Kafka outage, UNKNOWN recovery, and signed webhook retry smoke."""
import hashlib
import hmac
import http.cookiejar
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
import secrets
import subprocess
import threading
import time
import urllib.request
import uuid

BASE=os.environ.get('PAYSENTINEL_URL','http://127.0.0.1:8180')
client=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
state={'secret':None,'available':False,'valid':[], 'failed':0}

class Receiver(BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def do_POST(self):
        raw=self.rfile.read(int(self.headers.get('Content-Length','0')))
        stamp=self.headers.get('X-PaySentinel-Timestamp','')
        signature=self.headers.get('X-PaySentinel-Signature','')
        expected='v1='+hmac.new(state['secret'].encode(),stamp.encode()+b'.'+raw,hashlib.sha256).hexdigest()
        valid=hmac.compare_digest(signature,expected) and abs(time.time()-int(stamp))<=300
        event=json.loads(raw)
        valid=valid and event.get('id')==self.headers.get('X-PaySentinel-Event-Id')
        if valid: state['valid'].append(event)
        if not state['available']: state['failed']+=1
        status=200 if valid and state['available'] else 503 if valid else 401
        self.send_response(status);self.send_header('Content-Type','application/json');self.end_headers();self.wfile.write(b'{}')

def call(path,body=None,headers=None):
    headers=dict(headers or {})
    if body is not None:
        with client.open(BASE+'/api/v1/auth/csrf',timeout=10) as response: csrf=json.load(response)
        headers[csrf['headerName']]=csrf['token'];headers['Content-Type']='application/json'
    request=urllib.request.Request(BASE+path,data=None if body is None else json.dumps(body).encode(),headers=headers)
    with client.open(request,timeout=20) as response: return json.load(response)

def key(): return {'Idempotency-Key':str(uuid.uuid4())}

def await_result(check,timeout=90):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        value=check()
        if value: return value
        time.sleep(.3)
    raise AssertionError('Timed out waiting for Phase 4 result')

def purchase(instrument):
    order=call('/api/v1/orders',{'merchantReference':str(uuid.uuid4()),'amountPaise':100000,'currency':'INR','description':'Phase 4 synthetic','metadata':{},'expiresInSeconds':3600},key())
    session=call('/api/v1/orders/'+order['id']+'/checkout-sessions',{})
    token=session['checkoutUrl'].split('#token=')[1]
    payment=call('/api/v1/checkout/payments',{'method':'UPI','instrument':instrument},{'X-Checkout-Token':token,**key()})
    return order,payment

def sql_scalar(query):
    result=subprocess.run(['docker','compose','exec','-T','postgres','psql','-X','-q','-A','-t','-v','ON_ERROR_STOP=1','-U','paysentinel_migrator','-d','paysentinel','-c',query],check=True,capture_output=True,text=True)
    return result.stdout.strip()

def main():
    receiver=ThreadingHTTPServer(('127.0.0.1',0),Receiver)
    thread=threading.Thread(target=receiver.serve_forever,daemon=True);thread.start()
    kafka_stopped=False
    try:
        email=f'phase4-{uuid.uuid4()}@synthetic.test';password=secrets.token_urlsafe(24)
        call('/api/v1/auth/register',{'email':email,'password':password,'businessName':'Phase 4 Synthetic Merchant'})
        call('/api/v1/auth/login',{'email':email,'password':password})
        issued=call('/api/v1/webhooks/endpoints',{'url':f'http://127.0.0.1:{receiver.server_port}/hook','eventTypes':['payment.captured']})
        state['secret']=issued['signingSecret']
        order,unknown=purchase('upi_lost_response')
        assert unknown['state']=='UNKNOWN',unknown
        paid=await_result(lambda: (p if (p:=call('/api/v1/payments/'+unknown['id']))['state']=='CAPTURED' else None))
        assert paid['journalId']
        await_result(lambda: state['failed']>0)
        state['available']=True
        await_result(lambda: any(e['payload'].get('paymentId')==paid['id'] for e in state['valid']))
        await_result(lambda: any(d['status']=='DELIVERED' for d in call('/api/v1/webhooks/deliveries')['items']))
        assert call('/api/v1/orders/'+order['id'])['status']=='PAID'
        subprocess.run(['docker','compose','stop','kafka'],check=True,stdout=subprocess.DEVNULL);kafka_stopped=True
        _,second=purchase('upi_success')
        assert second['state']=='CAPTURED'
        durable=sql_scalar(f"SELECT status FROM outbox_events WHERE aggregate_id='{second['id']}' AND event_type='payment.captured'")
        assert durable in {'PENDING','CLAIMED'},durable
        subprocess.run(['docker','compose','up','-d','--wait','kafka'],check=True,stdout=subprocess.DEVNULL);kafka_stopped=False
        await_result(lambda: sql_scalar(f"SELECT status FROM outbox_events WHERE aggregate_id='{second['id']}' AND event_type='payment.captured'")=='PUBLISHED',120)
        await_result(lambda: any(e['payload'].get('paymentId')==second['id'] for e in state['valid']),120)
        await_result(lambda: len([d for d in call('/api/v1/webhooks/deliveries')['items'] if d['status']=='DELIVERED'])>=2,120)
        print(json.dumps({'result':'PASS','recoveredPaymentId':paid['id'],'outagePaymentId':second['id'],
            'signedWebhookRequests':len(state['valid']),'failedWebhookAttempts':state['failed'],
            'outageEventDurableState':durable,'outageEventFinalState':'PUBLISHED'},indent=2))
    finally:
        if kafka_stopped: subprocess.run(['docker','compose','up','-d','--wait','kafka'],check=True,stdout=subprocess.DEVNULL)
        receiver.shutdown();receiver.server_close()

if __name__=='__main__': main()

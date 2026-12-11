#!/usr/bin/env python3
"""Stop/restart the sample merchant receiver and verify signed delivery deduplication."""
import hashlib, hmac, http.cookiejar, json, os, secrets, socket, sqlite3, subprocess, time, urllib.request, uuid
from pathlib import Path

ROOT=Path(__file__).resolve().parents[2]
BASE=os.environ.get('PAYSENTINEL_URL','http://127.0.0.1:8180')
client=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
def call(path,body=None,headers=None,base=BASE):
    headers=dict(headers or {})
    if body is not None:
        if base==BASE:
            with client.open(BASE+'/api/v1/auth/csrf',timeout=10) as response: csrf=json.load(response)
            headers[csrf['headerName']]=csrf['token']
        headers['Content-Type']='application/json'
    req=urllib.request.Request(base+path,data=None if body is None else json.dumps(body).encode(),headers=headers)
    with client.open(req,timeout=15) as response:return json.load(response)
def wait(check,timeout=60):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        try:value=check()
        except (OSError,TimeoutError):value=None
        if value:return value
        time.sleep(.3)
    raise AssertionError('Merchant webhook delivery timed out')
def main():
    email=f'merchant-webhook-{uuid.uuid4()}@synthetic.test';password=secrets.token_urlsafe(24)
    call('/api/v1/auth/register',{'email':email,'password':password,'businessName':'Merchant Receiver Synthetic'})
    call('/api/v1/auth/login',{'email':email,'password':password})
    issued_key=call('/api/v1/merchants/api-keys',{'name':'Webhook receiver smoke'})
    with socket.socket() as s:s.bind(('127.0.0.1',0));port=s.getsockname()[1]
    base=f'http://127.0.0.1:{port}'
    endpoint=call('/api/v1/webhooks/endpoints',{'url':base+'/webhooks/paysentinel','eventTypes':['payment.captured']})
    reference=str(uuid.uuid4())
    order=call('/api/v1/orders',{'merchantReference':reference,'amountPaise':100000,'currency':'INR','description':'Receiver outage smoke','metadata':{},'expiresInSeconds':3600},{'Idempotency-Key':reference})
    checkout=call('/api/v1/orders/'+order['id']+'/checkout-sessions',{})
    token=checkout['checkoutUrl'].split('#token=')[1]
    payment=call('/api/v1/checkout/payments',{'method':'UPI','instrument':'upi_success'},{'X-Checkout-Token':token,'Idempotency-Key':str(uuid.uuid4())})
    assert payment['state']=='CAPTURED'
    delivery=wait(lambda:next((d for d in call('/api/v1/webhooks/deliveries')['items'] if d['event_id'] and d['status']=='RETRY_SCHEDULED'),None))
    env={**os.environ,'PAYSENTINEL_URL':BASE,'MERCHANT_API_KEY':issued_key['secret'],
         'PAYSENTINEL_WEBHOOK_SECRET':endpoint['signingSecret'],'PORT':str(port)}
    process=subprocess.Popen(['node','server.mjs'],cwd=ROOT/'merchant-demo',env=env,stdout=subprocess.DEVNULL,stderr=subprocess.PIPE)
    try:
        wait(lambda:process.poll() is None and call('/api/products',base=base))
        wait(lambda:next((d for d in call('/api/v1/webhooks/deliveries')['items'] if d['id']==delivery['id'] and d['status']=='DELIVERED'),None))
        event_id=delivery['event_id']
        db=sqlite3.connect(ROOT/'merchant-demo/.data/store.sqlite')
        count=db.execute('SELECT count(*) FROM webhook_events WHERE event_id=?',(event_id,)).fetchone()[0]
        assert count==1,count
        body=json.dumps({'id':event_id,'eventType':'payment.captured','payload':{'orderId':order['id']}}).encode()
        stamp=str(int(time.time()))
        signature='v1='+hmac.new(endpoint['signingSecret'].encode(),stamp.encode()+b'.'+body,hashlib.sha256).hexdigest()
        req=urllib.request.Request(base+'/webhooks/paysentinel',data=body,headers={'Content-Type':'application/json',
            'X-PaySentinel-Event-Id':event_id,'X-PaySentinel-Timestamp':stamp,'X-PaySentinel-Signature':signature})
        with urllib.request.urlopen(req,timeout=10) as response: replay=json.load(response)
        assert replay['duplicate'] is True,replay
        assert db.execute('SELECT count(*) FROM webhook_events WHERE event_id=?',(event_id,)).fetchone()[0]==1
        db.close()
        print(json.dumps({'result':'PASS','paymentId':payment['id'],'deliveryId':delivery['id'],
            'firstState':'RETRY_SCHEDULED','finalState':'DELIVERED','merchantEventRows':1,'duplicateReplayAcknowledged':True},indent=2))
    finally:
        process.terminate()
        try:process.wait(timeout=5)
        except subprocess.TimeoutExpired:process.kill();process.wait()
if __name__=='__main__':main()

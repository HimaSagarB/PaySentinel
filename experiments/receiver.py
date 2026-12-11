#!/usr/bin/env python3
"""Isolated lab-only merchant webhook receiver with toggleable availability."""
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
import hashlib,hmac,json,time

state={'secret':None,'available':False,'requests':0,'valid':0,'invalid':0,'events':{},'outage':0}
class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):pass
    def send(self,status,value):
        raw=json.dumps(value).encode();self.send_response(status);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(raw)));self.end_headers();self.wfile.write(raw)
    def do_GET(self):
        if self.path=='/health':self.send(200,{'status':'UP'})
        elif self.path=='/state':self.send(200,state)
        else:self.send(404,{})
    def do_POST(self):
        raw=self.rfile.read(int(self.headers.get('Content-Length','0')))
        if self.path=='/control':
            body=json.loads(raw);state['secret']=body.get('secret',state['secret']);state['available']=bool(body.get('available',state['available']));self.send(200,state);return
        if self.path!='/hook':self.send(404,{});return
        state['requests']+=1
        stamp=self.headers.get('X-PaySentinel-Timestamp','')
        signature=self.headers.get('X-PaySentinel-Signature','')
        try:
            event=json.loads(raw)
            expected='v1='+hmac.new(state['secret'].encode(),stamp.encode()+b'.'+raw,hashlib.sha256).hexdigest()
            valid=hmac.compare_digest(signature,expected) and abs(time.time()-int(stamp))<=300 and event.get('id')==self.headers.get('X-PaySentinel-Event-Id')
        except Exception:valid=False;event={}
        if not valid:
            state['invalid']+=1;self.send(401,{'accepted':False});return
        state['valid']+=1
        if not state['available']:
            state['outage']+=1;self.send(503,{'accepted':False});return
        state['events'][event['id']]=event
        self.send(200,{'accepted':True})
ThreadingHTTPServer(('0.0.0.0',8088),Handler).serve_forever()

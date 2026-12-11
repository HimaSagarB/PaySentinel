#!/usr/bin/env python3
"""Live, synthetic HTTP smoke test. Requires core + provider; starts its own merchant demo."""
import http.cookiejar
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import time
import urllib.error
import urllib.request
import uuid

ROOT = Path(__file__).resolve().parents[2]
BASE = os.environ.get('PAYSENTINEL_URL', 'http://127.0.0.1:8080')
client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
def request(path, body=None, headers=None, base=BASE, authenticated=True):
    headers = dict(headers or {})
    if body is not None:
        headers['Content-Type'] = 'application/json'
        if authenticated and base == BASE and not path.startswith('/api/v1/checkout'):
            with client.open(BASE + '/api/v1/auth/csrf', timeout=10) as response:
                csrf = json.load(response)
            headers[csrf['headerName']] = csrf['token']
    req = urllib.request.Request(base + path, data=None if body is None else json.dumps(body).encode(), headers=headers)
    with client.open(req, timeout=15) as response:
        return response.status, json.load(response)

def run():
    password = secrets.token_urlsafe(24)
    email = f'smoke-{uuid.uuid4()}@synthetic.test'
    request('/api/v1/auth/register', {'email': email, 'password': password, 'businessName': 'HTTP Smoke Merchant'})
    request('/api/v1/auth/login', {'email': email, 'password': password})
    _, issued = request('/api/v1/merchants/api-keys', {'name': 'Independent storefront smoke'})
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        port = sock.getsockname()[1]
    env = {**os.environ, 'MERCHANT_API_KEY': issued['secret'], 'PORT': str(port), 'PAYSENTINEL_URL': BASE}
    demo_base = f'http://127.0.0.1:{port}'
    process = subprocess.Popen(['node', 'server.mjs'], cwd=ROOT / 'merchant-demo', env=env, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
    try:
        for _ in range(50):
            if process.poll() is not None:
                raise RuntimeError('Merchant demo failed to start: ' + process.stderr.read().decode())
            try:
                _, products = request('/api/products', base=demo_base, authenticated=False)
                break
            except (OSError, urllib.error.URLError):
                time.sleep(0.1)
        else:
            raise RuntimeError('Merchant demo startup deadline exceeded')
        purchase_key = str(uuid.uuid4())
        _, purchase = request('/api/purchases', {'productId': products[0]['id'], 'requestKey': purchase_key}, base=demo_base, authenticated=False)
        token = purchase['checkoutUrl'].split('#token=')[1]
        payment_key = str(uuid.uuid4())
        status, paid = request('/api/v1/checkout/payments', {'method': 'UPI', 'instrument': 'upi_success'}, {'X-Checkout-Token': token, 'Idempotency-Key': payment_key}, authenticated=False)
        assert status == 200 and paid['state'] == 'CAPTURED', 'Payment did not capture'
        assert paid['accountingVersion'] == 1 and paid['journalId'] and paid['feePaise'] == paid['amountPaise'] * 200 // 10000
        _, replay = request('/api/v1/checkout/payments', {'method': 'UPI', 'instrument': 'upi_success'}, {'X-Checkout-Token': token, 'Idempotency-Key': payment_key}, authenticated=False)
        assert replay == paid, 'Completed payment key did not replay the exact response'
        _, receipt = request('/api/purchases/' + purchase_key, base=demo_base, authenticated=False)
        assert receipt['status'] == 'PAID' and receipt['orderId'] == paid['orderId'], 'Independent merchant status not updated'
        _, history = request('/api/v1/payments/' + paid['id'] + '/timeline')
        assert [row['to_state'] for row in history] == ['CREATED', 'PROCESSING', 'AUTHORIZED', 'CAPTURE_PENDING', 'CAPTURED']
        _, ledger = request('/api/v1/ledger/journals/' + paid['journalId'])
        assert ledger['journal']['debitPaise'] == ledger['journal']['creditPaise'] == str(paid['amountPaise'])
        assert sum(int(entry['amountPaise']) for entry in ledger['entries'] if entry['direction'] == 'CREDIT') == paid['amountPaise']
        _, checks = request('/api/v1/ledger/invariants')
        assert all(v['status'] == 'PASS' for k, v in checks['checks'].items() if k in ('journalBalance', 'captureBundle', 'projections'))
        print(json.dumps({'result': 'PASS', 'checks': ['real cookie authentication and CSRF', 'API key merchant integration', 'independent storefront order and checkout', 'HTTP provider capture', 'completed payment key replay', 'atomic balanced journal and outbox', 'independent merchant status refresh', 'ordered payment history', 'ledger invariant API'], 'paymentId': paid['id'], 'orderId': paid['orderId'], 'journalId': paid['journalId']}, indent=2))
    finally:
        process.terminate()
        try:
            process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()

if __name__ == '__main__':
    run()

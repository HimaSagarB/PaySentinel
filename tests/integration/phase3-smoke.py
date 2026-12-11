#!/usr/bin/env python3
"""Synthetic Phase 3 HTTP lifecycle smoke against a running gateway and provider."""
import http.cookiejar
import json
import os
import secrets
import subprocess
import urllib.request
import uuid

BASE = os.environ.get('PAYSENTINEL_URL', 'http://127.0.0.1:8080')
client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

def call(path, body=None, headers=None):
    headers = dict(headers or {})
    if body is not None:
        headers['Content-Type'] = 'application/json'
        with client.open(BASE + '/api/v1/auth/csrf', timeout=10) as response:
            token = json.load(response)
        headers[token['headerName']] = token['token']
    request = urllib.request.Request(BASE + path, data=None if body is None else json.dumps(body).encode(), headers=headers)
    with client.open(request, timeout=15) as response:
        return json.load(response)

def key():
    return {'Idempotency-Key': str(uuid.uuid4())}

def main():
    email = f'phase3-{uuid.uuid4()}@synthetic.test'
    password = secrets.token_urlsafe(24)
    call('/api/v1/auth/register', {'email': email, 'password': password, 'businessName': 'Phase 3 Synthetic Merchant'})
    profile = call('/api/v1/auth/login', {'email': email, 'password': password})
    order = call('/api/v1/orders', {'merchantReference': str(uuid.uuid4()), 'amountPaise': 100000, 'currency': 'INR', 'description': 'Lifecycle smoke', 'metadata': {}, 'expiresInSeconds': 3600}, key())
    session = call('/api/v1/orders/' + order['id'] + '/checkout-sessions', {})
    token = session['checkoutUrl'].split('#token=')[1]
    payment = call('/api/v1/checkout/payments', {'method': 'UPI', 'instrument': 'upi_success'}, {'X-Checkout-Token': token, **key()})
    assert payment['state'] == 'CAPTURED'
    refund = call('/api/v1/payments/' + payment['id'] + '/refunds', {'amountPaise': 20000, 'scenario': 'success'}, key())
    assert refund['status'] == 'SUCCEEDED'
    sql = f"INSERT INTO user_roles(user_id,role) VALUES ('{profile['userId']}','FINANCE')"
    subprocess.run(['docker','compose','exec','-T','postgres','psql','-X','-q','-v','ON_ERROR_STOP=1','-U','paysentinel_migrator','-d','paysentinel','-c',sql], check=True)
    call('/api/v1/auth/login', {'email': email, 'password': password})
    remittance = call('/api/v1/operations/remittances/' + payment['id'] + '/run', {})
    assert remittance['status'] == 'COMPLETED' and remittance['amountPaise'] == 80000
    settlement = call('/api/v1/operations/settlements/run', {'businessReference': str(uuid.uuid4()), 'amountPaise': 78000, 'scenario': 'success'}, key())
    assert settlement['status'] == 'COMPLETED'
    report = call('/api/v1/operations/reconciliation/fetch', {})
    run = call('/api/v1/operations/reconciliation/run', {'reportId': report['id']})
    assert run['discrepancyCount'] == 0, run
    checks = call('/api/v1/ledger/invariants')
    assert all(v['status'] in ('PASS', 'INCONCLUSIVE') for v in checks['checks'].values()), checks
    print(json.dumps({'result': 'PASS', 'paymentId': payment['id'], 'refundId': refund['id'], 'remittanceId': remittance['id'], 'settlementId': settlement['id'], 'reconciliationReportId': report['id'], 'reconciliationDiscrepancies': run['discrepancyCount']}, indent=2))

if __name__ == '__main__':
    main()

#!/usr/bin/env python3
"""Run bounded synthetic k6 workloads against an already running local stack."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import uuid

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tests/integration'))
import importlib
smoke = importlib.import_module('phase1-smoke')

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--vus', type=int, default=10)
    parser.add_argument('--duration-seconds', type=int, default=15)
    parser.add_argument('--workload', choices=['status_reads', 'duplicate_payment_requests', 'unique_payments'], default='status_reads')
    args = parser.parse_args()
    if not 1 <= args.vus <= 100 or not 5 <= args.duration_seconds <= 60:
        parser.error('vus must be 1..100 and duration 5..60 seconds')
    email = f'benchmark-{uuid.uuid4()}@synthetic.test'
    password = uuid.uuid4().hex + 'Aa1!'
    smoke.request('/api/v1/auth/register', {'email': email, 'password': password, 'businessName': 'Synthetic Benchmark'})
    smoke.request('/api/v1/auth/login', {'email': email, 'password': password})
    _, issued = smoke.request('/api/v1/merchants/api-keys', {'name': 'Local benchmark'})
    env = {**os.environ, 'API_KEY': issued['secret'], 'BASE_URL': 'http://host.docker.internal:8080',
           'WORKLOAD': args.workload, 'VUS': str(args.vus), 'DURATION': str(args.duration_seconds) + 's'}
    if args.workload == 'duplicate_payment_requests':
        _, order = smoke.request('/api/v1/orders', {'merchantReference': 'BENCH-' + uuid.uuid4().hex,
            'amountPaise': 100000, 'currency': 'INR', 'description': 'Synthetic benchmark', 'metadata': {},
            'expiresInSeconds': 3600}, {'Idempotency-Key': str(uuid.uuid4())})
        _, checkout = smoke.request('/api/v1/orders/' + order['id'] + '/checkout-sessions', {})
        env['CHECKOUT_TOKEN'] = checkout['checkoutUrl'].split('#token=')[1]
        env['PAYMENT_KEY'] = str(uuid.uuid4())
        smoke.request('/api/v1/checkout/payments', {'method': 'UPI', 'instrument': 'upi_success'},
                      {'X-Checkout-Token': env['CHECKOUT_TOKEN'], 'Idempotency-Key': env['PAYMENT_KEY']})
    out = ROOT / '.tools' / 'benchmarks'; out.mkdir(parents=True, exist_ok=True)
    name = f'{args.workload}-{args.vus}vu-{args.duration_seconds}s'
    command = ['docker', 'run', '--rm', '-v', f'{ROOT}:/work', '-w', '/work',
               '-e', 'API_KEY', '-e', 'BASE_URL', '-e', 'WORKLOAD', '-e', 'VUS', '-e', 'DURATION',
               '-e', 'CHECKOUT_TOKEN', '-e', 'PAYMENT_KEY', 'grafana/k6:2.4.0', 'run',
               '--summary-export', f'/work/.tools/benchmarks/{name}.json', '/work/tests/benchmarks/payment.js']
    with (out / f'{name}.log').open('w') as log:
        result = subprocess.run(command, cwd=ROOT, env=env, stdout=log, stderr=subprocess.STDOUT)
    print(json.dumps({'workload': args.workload, 'vus': args.vus, 'durationSeconds': args.duration_seconds,
                      'exitCode': result.returncode, 'summary': str(out / f'{name}.json'), 'log': str(out / f'{name}.log')}))
    return result.returncode

if __name__ == '__main__': sys.exit(main())

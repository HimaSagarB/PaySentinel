#!/usr/bin/env python3
"""Read-only, independent financial checker against both local PostgreSQL databases.

Run while writes are quiescent for cross-database provider evidence. No gateway API,
cached balance, or production posting/validation function is trusted as the oracle.
"""
import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
GATEWAY = {
    'orders': 'SELECT id,merchant_id,amount_paise,currency,status FROM orders',
    'payments': '''SELECT id,merchant_id,order_id,amount_paise,currency,method,state,version,
        accounting_version,fee_basis_points,fee_paise,provider_reference,provider_code FROM payments''',
    'history': 'SELECT payment_id,from_state,to_state,aggregate_version FROM payment_state_history',
    'accounts': 'SELECT id,merchant_id,code,category,normal_direction,currency FROM ledger_accounts',
    'journals': 'SELECT id,merchant_id,source_type,source_id,currency,status,posted_at FROM ledger_journals',
    'entries': 'SELECT id,journal_id,merchant_id,account_id,currency,direction,amount_paise FROM ledger_entries',
    'balances': 'SELECT account_id,debit_paise,credit_paise,version FROM balance_projections',
    'refunds': 'SELECT id,merchant_id,payment_id,amount_paise,status,funding_stage,provider_reference FROM refunds',
    'reservations': 'SELECT refund_id,amount_paise,status FROM refund_reservations',
    'remittances': 'SELECT id,merchant_id,payment_id,amount_paise,funded_paise,status,provider_reference FROM remittances',
    'settlements': 'SELECT id,merchant_id,amount_paise,status,provider_reference FROM settlements',
    'settlement_items': 'SELECT settlement_id,remittance_id,amount_paise FROM settlement_items',
    'refund_allocations': 'SELECT refund_id,remittance_id,amount_paise FROM refund_funding_allocations',
    'events': '''SELECT id,merchant_id,aggregate_type,aggregate_id,aggregate_version,event_type,payload,status,
        attempts,published_at,created_at FROM outbox_events''',
    'processed_events': 'SELECT event_id,event_type FROM processed_events',
    'webhook_endpoints': 'SELECT id,merchant_id,status,subscribed_events FROM webhook_endpoints',
    'webhook_deliveries': 'SELECT id,merchant_id,endpoint_id,event_id,status,attempts,last_status,delivered_at FROM webhook_deliveries',
    'webhook_attempts': 'SELECT delivery_id,attempt_number,http_status FROM webhook_delivery_attempts',
    'recovery_jobs': 'SELECT id,merchant_id,operation_kind,operation_id,status,attempts,resolved_at FROM recovery_jobs',
    'recovery_attempts': 'SELECT job_id,attempt_number,outcome FROM recovery_attempts',
    'keys': '''SELECT id,merchant_id,operation_scope,resource_id,status,response_status,safe_response
        FROM idempotency_records WHERE operation_scope='payment.create' ''',
}
PROVIDER = {
    'transactions': '''SELECT id,payment_reference,amount_paise,currency,method,state FROM provider_transactions''',
    'debits': '''SELECT id,transaction_id,payment_reference,amount_paise,currency FROM customer_debits''',
    'refunds': 'SELECT id,refund_reference,payment_reference,amount_paise,state FROM provider_refunds',
    'credits': 'SELECT refund_reference,payment_reference,amount_paise FROM customer_credits',
    'remittances': 'SELECT id,payment_reference,amount_paise FROM provider_remittances',
    'payouts': 'SELECT id,settlement_reference,amount_paise,state FROM provider_payouts',
    'merchant_credits': 'SELECT settlement_reference,amount_paise FROM merchant_credits',
}
EDGES = {
    'CREATED': {'PROCESSING', 'CANCELLED'},
    'PROCESSING': {'AUTHORIZED', 'FAILED', 'UNKNOWN'},
    'AUTHORIZED': {'CAPTURE_PENDING'},
    'CAPTURE_PENDING': {'CAPTURED', 'FAILED', 'UNKNOWN'},
    'UNKNOWN': {'AUTHORIZED', 'CAPTURED', 'FAILED'},
}

def snapshot(service, database, user, queries):
    fields = ','.join("'" + name + "',(SELECT coalesce(jsonb_agg(to_jsonb(r)),'[]'::jsonb) FROM (" + sql + ") r)"
                      for name, sql in queries.items())
    sql = 'BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY; SELECT jsonb_build_object(' + fields + '); COMMIT;'
    command = ['docker', 'compose', 'exec', '-T', service, 'psql', '-X', '-q', '-A', '-t', '-v', 'ON_ERROR_STOP=1',
               '-U', user, '-d', database, '-c', sql]
    result = subprocess.run(command, cwd=ROOT, capture_output=True, text=True, check=True)
    lines = [line for line in result.stdout.splitlines() if line.startswith('{')]
    if len(lines) != 1:
        raise RuntimeError(f'Expected one {service} snapshot, got: {result.stdout[:300]} {result.stderr[:300]}')
    return json.loads(lines[0])

def inspect(g, p, quiescent=False, merchant_id=None):
    payments = {x['id']: x for x in g['payments'] if merchant_id is None or x['merchant_id'] == merchant_id}
    merchants = {x['merchant_id'] for x in payments.values()}
    if merchant_id is not None:
        merchants.add(merchant_id)
    orders = {x['id']: x for x in g['orders'] if x['merchant_id'] in merchants}
    accounts = {x['id']: x for x in g['accounts'] if x['merchant_id'] in merchants}
    journals = {x['id']: x for x in g['journals'] if x['merchant_id'] in merchants}
    entries = [x for x in g['entries'] if x['journal_id'] in journals]
    balances = {x['account_id']: x for x in g['balances'] if x['account_id'] in accounts}
    events = [x for x in g['events'] if x['merchant_id'] in merchants]
    event_by_id = {x['id']: x for x in events}
    endpoints = {x['id']: x for x in g['webhook_endpoints'] if x['merchant_id'] in merchants}
    deliveries = [x for x in g['webhook_deliveries'] if x['merchant_id'] in merchants]
    recovery_jobs = [x for x in g['recovery_jobs'] if x['merchant_id'] in merchants]
    keys = [x for x in g['keys'] if x['merchant_id'] in merchants]
    refunds = {x['id']: x for x in g['refunds'] if x['merchant_id'] in merchants}
    remittances = {x['id']: x for x in g['remittances'] if x['merchant_id'] in merchants}
    settlements = {x['id']: x for x in g['settlements'] if x['merchant_id'] in merchants}
    history = defaultdict(list)
    for h in g['history']:
        if h['payment_id'] in payments:
            history[h['payment_id']].append(h)
    lines = defaultdict(list)
    for e in entries:
        lines[e['journal_id']].append(e)
    captured = [x for x in payments.values() if x['accounting_version'] == 1 and x['state'] == 'CAPTURED']
    legacy = [x['id'] for x in payments.values() if x['accounting_version'] == 0 and x['state'] == 'CAPTURED']
    failures = defaultdict(list)
    counts = {'journalBalance': len(journals), 'paymentUniqueness': len(orders),
              'financialEventConsistency': len(captured)+len(refunds)+len(remittances)+len(settlements), 'captureAllocation': len(captured),
              'stateHistory': sum(x['accounting_version'] == 1 for x in payments.values()),
              'balanceProjection': len(accounts), 'idempotency': len(keys),
              'providerDebit': len(captured), 'tenantIsolation': len(journals) + len(entries),
              'refundBounds': len(refunds), 'refundJournals': len(refunds),
              'remittanceJournals': len(remittances), 'settlementFunding': len(settlements),
              'settlementJournals': len(settlements), 'providerLifecycle': len(refunds)+len(remittances)+len(settlements),
              'outboxDelivery': len(events), 'consumerDeduplication': len(g['processed_events']),
              'webhookDelivery': len(deliveries), 'boundedRecovery': len(recovery_jobs)}

    def fail(kind, identifier, detail):
        failures[kind].append({'id': str(identifier), 'detail': detail})

    for order in orders.values():
        successful = [x for x in payments.values() if x['order_id'] == order['id'] and x['state'] == 'CAPTURED']
        if len(successful) > 1:
            fail('paymentUniqueness',order['id'],f'{len(successful)} successful captures for one order')
    for payment in captured:
        matching = [x for x in events if x['aggregate_id'] == payment['id'] and x['event_type'] == 'payment.captured']
        if len(matching) != 1:
            fail('financialEventConsistency',payment['id'],f'{len(matching)} capture outbox events')
    for collection,expected in ((refunds,'refund'),(remittances,'remittance'),(settlements,'settlement')):
        for operation in collection.values():
            status=operation['status']
            suffix={'SUCCEEDED':'succeeded','FAILED':'failed','COMPLETED':'completed'}.get(status)
            if suffix is None:continue
            kind=f'{expected}.{suffix}'
            matching=[x for x in events if x['aggregate_id']==operation['id'] and x['event_type']==kind]
            if len(matching)!=1:
                fail('financialEventConsistency',operation['id'],f'{len(matching)} {kind} outbox events')

    for j in journals.values():
        es = lines[j['id']]
        debit = sum(int(e['amount_paise']) for e in es if e['direction'] == 'DEBIT')
        credit = sum(int(e['amount_paise']) for e in es if e['direction'] == 'CREDIT')
        if j['status'] != 'POSTED' or j['posted_at'] is None or len(es) < 2 or debit <= 0 or debit != credit:
            fail('journalBalance', j['id'], f'entries={len(es)} debit={debit} credit={credit} status={j["status"]}')
        source = (payments if j['source_type'] == 'PAYMENT_CAPTURE' else
                  refunds if j['source_type'].startswith('REFUND_') else
                  remittances if j['source_type'] == 'PROVIDER_REMITTANCE' else settlements).get(j['source_id'])
        if not source or j['merchant_id'] != source['merchant_id']:
            fail('tenantIsolation', j['id'], 'journal source does not match merchant operation')
        for e in es:
            a = accounts.get(e['account_id'])
            if not a or e['merchant_id'] != j['merchant_id'] or (a and a['merchant_id'] != j['merchant_id']) or e['currency'] != j['currency']:
                fail('tenantIsolation', e['id'], 'entry account, journal, merchant or currency mismatch')

    for payment in payments.values():
        pid = payment['id']
        if payment['accounting_version'] == 0:
            continue
        hs = sorted(history[pid], key=lambda h: h['aggregate_version'])
        if not hs or len(hs) != payment['version'] + 1 or hs[0]['aggregate_version'] != 0 or hs[0]['to_state'] != 'CREATED' or hs[0]['from_state'] is not None or hs[-1]['to_state'] != payment['state']:
            fail('stateHistory', pid, 'history count, initial state or final state disagrees')
        else:
            for i in range(1, len(hs)):
                if hs[i]['aggregate_version'] != i or hs[i]['from_state'] != hs[i-1]['to_state'] or hs[i]['to_state'] not in EDGES.get(hs[i]['from_state'], set()):
                    fail('stateHistory', pid, f'invalid transition at version {i}')
                    break
        js = [j for j in journals.values() if j['source_type'] == 'PAYMENT_CAPTURE' and j['source_id'] == pid]
        if payment['state'] != 'CAPTURED':
            if js:
                fail('captureAllocation', pid, 'uncaptured payment has capture journal')
            continue
        fee = int(payment['fee_paise']) if payment['fee_paise'] is not None else -1
        gross = int(payment['amount_paise'])
        if fee != gross * int(payment['fee_basis_points']) // 10000 or not 0 <= fee <= gross:
            fail('captureAllocation', pid, 'fee snapshot inconsistent with gross amount')
        if len(js) != 1:
            fail('captureAllocation', pid, f'expected one journal, found {len(js)}')
            continue
        j = js[0]
        expected = {('PROVIDER_RECEIVABLE', 'DEBIT'): gross}
        if gross - fee:
            expected[('MERCHANT_PAYABLE', 'CREDIT')] = gross - fee
        if fee:
            expected[('PLATFORM_FEE_REVENUE', 'CREDIT')] = fee
        actual = Counter()
        for e in lines[j['id']]:
            a = accounts.get(e['account_id'])
            actual[(a['code'] if a else 'MISSING', e['direction'])] += int(e['amount_paise'])
        if dict(actual) != expected or len(lines[j['id']]) != len(expected):
            fail('captureAllocation', pid, f'expected {expected}, found {dict(actual)}')
        o = orders.get(payment['order_id'])
        if not o or o['status'] != 'PAID' or o['merchant_id'] != payment['merchant_id'] or int(o['amount_paise']) != gross:
            fail('captureAllocation', pid, 'paid order identity or amount mismatch')
        matches = [e for e in events if e['aggregate_type'] == 'payment' and e['aggregate_id'] == pid
                   and e['aggregate_version'] == payment['version'] and e['payload'].get('journalId') == j['id']
                   and int(e['payload'].get('amountPaise', -1)) == gross
                   and int(e['payload'].get('feePaise', -1)) == fee]
        if len(matches) != 1:
            fail('captureAllocation', pid, f'expected one matching outbox event, found {len(matches)}')
        if not payment['provider_reference']:
            fail('captureAllocation', pid, 'missing provider reference')

    for a in accounts.values():
        es = [e for e in entries if e['account_id'] == a['id'] and journals[e['journal_id']]['status'] == 'POSTED']
        debit = sum(int(e['amount_paise']) for e in es if e['direction'] == 'DEBIT')
        credit = sum(int(e['amount_paise']) for e in es if e['direction'] == 'CREDIT')
        b = balances.get(a['id'])
        if (debit or credit) and not b or b and (int(b['debit_paise']) != debit or int(b['credit_paise']) != credit or int(b['version']) != len(es)):
            fail('balanceProjection', a['id'], f'calculated {debit}/{credit}/{len(es)}, stored {b}')

    for k in keys:
        payment = payments.get(k['resource_id'])
        if k['resource_id'] and (not payment or payment['merchant_id'] != k['merchant_id']):
            fail('idempotency', k['id'], 'resource is missing or belongs to a different merchant')
        if k['status'] == 'COMPLETED' and (not payment or payment['state'] not in {'CAPTURED','FAILED','CANCELLED'}
                                          or k['response_status'] != 200 or not k['safe_response']
                                          or k['safe_response'].get('id') != k['resource_id']):
            fail('idempotency', k['id'], 'completed key does not describe a terminal payment')

    for event in events:
        if event['status'] == 'PUBLISHED' and not event['published_at'] or event['status'] != 'PUBLISHED' and event['published_at']:
            fail('outboxDelivery', event['id'], 'publication timestamp disagrees with outbox state')
        if event['status'] in {'CLAIMED','PENDING'} and int(event['attempts']) >= 20:
            fail('outboxDelivery', event['id'], 'outbox retry budget exceeded without dead lettering')
    for marker in g['processed_events']:
        event = event_by_id.get(marker['event_id'])
        if event and event['event_type'] != marker['event_type']:
            fail('consumerDeduplication', marker['event_id'], 'consumer marker type differs from source event')
    seen_deliveries = set()
    for delivery in deliveries:
        identity=(delivery['endpoint_id'],delivery['event_id'])
        endpoint,event=endpoints.get(delivery['endpoint_id']),event_by_id.get(delivery['event_id'])
        if identity in seen_deliveries:
            fail('webhookDelivery',delivery['id'],'duplicate logical endpoint/event delivery')
        seen_deliveries.add(identity)
        if not endpoint or not event or endpoint['merchant_id'] != delivery['merchant_id'] or event['merchant_id'] != delivery['merchant_id']:
            fail('webhookDelivery',delivery['id'],'delivery crosses tenant or references missing endpoint/event')
        if delivery['status']=='DELIVERED' and (delivery['delivered_at'] is None or not 200<=int(delivery['last_status'] or 0)<300):
            fail('webhookDelivery',delivery['id'],'delivered state lacks successful HTTP acknowledgement')
        if delivery['status']=='RETRY_SCHEDULED' and int(delivery['attempts'])>=8:
            fail('webhookDelivery',delivery['id'],'retry budget exhausted without dead lettering')
    for job in recovery_jobs:
        if job['status']=='RESOLVED' and job['resolved_at'] is None or job['status']=='ESCALATED' and int(job['attempts'])<8:
            fail('boundedRecovery',job['id'],'resolution timestamp or escalation threshold is inconsistent')
        attempts=[a for a in g['recovery_attempts'] if a['job_id']==job['id']]
        if len(attempts)>int(job['attempts']):
            fail('boundedRecovery',job['id'],'attempt log exceeds claim count')

    def journal_count(source, kind):
        return sum(j['source_id'] == source and j['source_type'] == kind for j in journals.values())

    for refund in refunds.values():
        rid, pid = refund['id'], refund['payment_id']
        payment = payments.get(pid)
        related = [r for r in refunds.values() if r['payment_id'] == pid and r['status'] != 'FAILED']
        if not payment or payment['state'] != 'CAPTURED' or sum(int(r['amount_paise']) for r in related) > int(payment['amount_paise']):
            fail('refundBounds', rid, 'successful and reserved refunds exceed captured payment or payment missing')
        reservation = next((r for r in g['reservations'] if r['refund_id'] == rid), None)
        expected_reservation = 'RELEASED' if refund['status'] == 'FAILED' else 'CONSUMED' if refund['status'] == 'SUCCEEDED' else 'ACTIVE'
        if not reservation or reservation['status'] != expected_reservation:
            fail('refundBounds', rid, 'reservation status disagrees with refund outcome')
        outcome = 'REFUND_SUCCEED' if refund['status'] == 'SUCCEEDED' else 'REFUND_RELEASE' if refund['status'] == 'FAILED' else None
        if journal_count(rid, 'REFUND_RESERVE') != 1 or (outcome and journal_count(rid, outcome) != 1) or (not outcome and journal_count(rid, 'REFUND_SUCCEED') + journal_count(rid, 'REFUND_RELEASE')):
            fail('refundJournals', rid, 'reservation or outcome journal count differs from lifecycle state')

    for remittance in remittances.values():
        mid = remittance['id']
        if remittance['status'] == 'COMPLETED' and journal_count(mid, 'PROVIDER_REMITTANCE') != 1 or remittance['status'] != 'COMPLETED' and journal_count(mid, 'PROVIDER_REMITTANCE'):
            fail('remittanceJournals', mid, 'journal count differs from remittance state')
        allocated = sum(int(x['amount_paise']) for x in g['settlement_items'] if x['remittance_id'] == mid and settlements.get(x['settlement_id'], {}).get('status') != 'FAILED')
        allocated += sum(int(x['amount_paise']) for x in g['refund_allocations'] if x['remittance_id'] == mid and refunds.get(x['refund_id'], {}).get('status') != 'FAILED')
        if allocated > int(remittance['funded_paise']):
            fail('settlementFunding', mid, 'allocations exceed remitted merchant funds')

    for settlement in settlements.values():
        sid = settlement['id']
        items = [x for x in g['settlement_items'] if x['settlement_id'] == sid]
        if sum(int(x['amount_paise']) for x in items) != int(settlement['amount_paise']):
            fail('settlementFunding', sid, 'settlement item sum differs from payout amount')
        outcome = 'SETTLEMENT_COMPLETE' if settlement['status'] == 'COMPLETED' else 'SETTLEMENT_RELEASE' if settlement['status'] == 'FAILED' else None
        if journal_count(sid, 'SETTLEMENT_RESERVE') != 1 or (outcome and journal_count(sid, outcome) != 1) or (not outcome and journal_count(sid, 'SETTLEMENT_COMPLETE') + journal_count(sid, 'SETTLEMENT_RELEASE')):
            fail('settlementJournals', sid, 'reservation or outcome journal count differs from lifecycle state')

    if quiescent:
        transactions = defaultdict(list)
        debits = defaultdict(list)
        for t in p['transactions']:
            transactions[t['payment_reference']].append(t)
        for d in p['debits']:
            debits[d['payment_reference']].append(d)
        for payment in captured:
            pid = payment['id']
            ts, ds = transactions[pid], debits[pid]
            if len(ts) != 1 or len(ds) != 1 or ts[0]['state'] != 'CAPTURED' or ts[0]['id'] != payment['provider_reference'] or ds[0]['transaction_id'] != ts[0]['id'] or int(ds[0]['amount_paise']) != int(payment['amount_paise']) or ds[0]['currency'] != payment['currency'] or ts[0]['_provider'] != payment['provider_code'] or ds[0]['_provider'] != payment['provider_code']:
                fail('providerDebit', pid, f'provider transactions={len(ts)} debits={len(ds)} or identity/amount mismatch')
        for d in p['debits']:
            payment = payments.get(d['payment_reference'])
            if payment and payment['accounting_version'] == 1 and payment['state'] != 'CAPTURED':
                fail('providerDebit', payment['id'], 'provider debit exists but gateway capture is unresolved')
            if merchant_id is None and not payment:
                fail('providerDebit', d['payment_reference'], 'provider debit has no gateway payment')

        for refund in refunds.values():
            rows = [x for x in p['refunds'] if x['refund_reference'] == refund['id']]
            credits = [x for x in p['credits'] if x['refund_reference'] == refund['id']]
            if refund['status'] in {'SUCCEEDED', 'FAILED'} and (len(rows) != 1 or len(credits) != (1 if refund['status'] == 'SUCCEEDED' else 0)):
                fail('providerLifecycle', refund['id'], 'provider refund or customer credit count differs')
            if rows and (int(rows[0]['amount_paise']) != int(refund['amount_paise']) or rows[0]['payment_reference'] != refund['payment_id'] or rows[0]['_provider'] != payments[refund['payment_id']]['provider_code']):
                fail('providerLifecycle', refund['id'], 'provider refund amount or payment differs')
        for remittance in remittances.values():
            if remittance['status'] == 'COMPLETED':
                rows = [x for x in p['remittances'] if x['payment_reference'] == remittance['payment_id']]
                if len(rows) != 1 or int(rows[0]['amount_paise']) != int(remittance['amount_paise']) or rows[0]['_provider'] != payments[remittance['payment_id']]['provider_code']:
                    fail('providerLifecycle', remittance['id'], 'provider remittance count or amount differs')
        for settlement in settlements.values():
            if settlement['status'] in {'COMPLETED', 'FAILED'}:
                rows = [x for x in p['payouts'] if x['settlement_reference'] == settlement['id']]
                credits = [x for x in p['merchant_credits'] if x['settlement_reference'] == settlement['id']]
                if len(rows) != 1 or len(credits) != (1 if settlement['status'] == 'COMPLETED' else 0) or rows and int(rows[0]['amount_paise']) != int(settlement['amount_paise']):
                    fail('providerLifecycle', settlement['id'], 'provider payout or merchant credit differs')

    checks = {}
    for name, checked in counts.items():
        status = ('INCONCLUSIVE' if name in {'providerDebit', 'providerLifecycle'} and not quiescent else
                  'FAIL' if failures[name] else 'NOT_APPLICABLE' if checked == 0 else 'PASS')
        checks[name] = {'status': status, 'checked': checked, 'failures': failures[name][:50]}
    return {'result': 'FAIL' if any(c['status'] == 'FAIL' for c in checks.values()) else 'PASS_WITH_INCONCLUSIVE' if not quiescent else 'PASS',
            'quiescent': quiescent, 'legacyCapturedExcluded': legacy, 'checks': checks,
            'note': 'Snapshots are atomic within each database, not across databases. Quiescent mode requires external write pause.'}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--quiescent', action='store_true', help='assert application/provider writes are paused for cross-DB comparison')
    parser.add_argument('--merchant-id', help='merchant UUID to examine; all merchants by default')
    parser.add_argument('--output', type=Path, help='write the JSON report')
    args = parser.parse_args()
    if args.merchant_id:
        import uuid
        args.merchant_id = str(uuid.UUID(args.merchant_id))
    providers = {name: [] for name in PROVIDER}
    for code, service, database in [('ALPHA','provider-db','provider_alpha'),('BETA','beta-db','provider_beta'),('GAMMA','gamma-db','provider_gamma')]:
        data = snapshot(service,database,database,PROVIDER)
        for name, rows in data.items():
            providers[name].extend(dict(row, _provider=code) for row in rows)
    report = inspect(snapshot('postgres', 'paysentinel', 'paysentinel_migrator', GATEWAY),
                     providers,
                     args.quiescent, args.merchant_id)
    rendered = json.dumps(report, indent=2)
    if args.output:
        args.output.write_text(rendered + '\n')
    print(rendered)
    return 1 if report['result'] == 'FAIL' else 0

if __name__ == '__main__':
    try:
        sys.exit(main())
    except (subprocess.CalledProcessError, RuntimeError) as exc:
        print(f'Checker could not obtain evidence: {exc}', file=sys.stderr)
        sys.exit(2)

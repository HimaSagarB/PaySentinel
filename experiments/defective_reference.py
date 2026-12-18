#!/usr/bin/env python3
"""Deliberately defective, isolated SQLite payment service for differential experiments.

Never imported by the gateway. Each worker checks before a barrier, then writes
without a unique key or transaction spanning the check. The missing outbox and
refund reservation are deliberate defects whose effects are measured from SQLite.
"""
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing, contextmanager
from pathlib import Path
import sqlite3
import threading

SCHEMA='''
CREATE TABLE orders(id TEXT, amount_paise INTEGER NOT NULL);
CREATE TABLE payments(id INTEGER PRIMARY KEY, order_id TEXT, state TEXT);
CREATE TABLE debits(id INTEGER PRIMARY KEY, order_id TEXT, amount_paise INTEGER);
CREATE TABLE refunds(id INTEGER PRIMARY KEY, order_id TEXT, amount_paise INTEGER);
CREATE TABLE outbox(id INTEGER PRIMARY KEY, order_id TEXT, event_type TEXT);
'''

@contextmanager
def connect(path):
    # SQLite's transaction context commits or rolls back but does not close
    # the handle. Release it before TemporaryDirectory removes the file.
    with closing(sqlite3.connect(path,timeout=30)) as db, db:
        db.execute('PRAGMA busy_timeout=30000')
        yield db

def run(path:Path,count:int):
    if not 2<=count<=1000:raise ValueError('count must be 2..1000')
    with connect(path) as db:
        db.executescript(SCHEMA)
        db.execute("INSERT INTO orders VALUES ('logical-order',100000)")
    barrier=threading.Barrier(count)
    def pay(_):
        with connect(path) as db:
            existing=db.execute("SELECT count(*) FROM payments WHERE order_id='logical-order'").fetchone()[0]
        barrier.wait(timeout=30)
        if existing==0:
            with connect(path) as db:
                db.execute("INSERT INTO payments(order_id,state) VALUES ('logical-order','CAPTURED')")
                db.execute("INSERT INTO debits(order_id,amount_paise) VALUES ('logical-order',100000)")
                # The defective service returns success without an outbox insert.
    with ThreadPoolExecutor(max_workers=count) as pool:list(pool.map(pay,range(count)))
    barrier=threading.Barrier(2)
    def refund(_):
        with connect(path) as db:
            used=db.execute("SELECT coalesce(sum(amount_paise),0) FROM refunds WHERE order_id='logical-order'").fetchone()[0]
        barrier.wait(timeout=30)
        if used+70000<=100000:
            with connect(path) as db:
                db.execute("INSERT INTO refunds(order_id,amount_paise) VALUES ('logical-order',70000)")
    with ThreadPoolExecutor(max_workers=2) as pool:list(pool.map(refund,range(2)))
    return inspect(path)

def inspect(path:Path):
    with connect(path) as db:
        amount=db.execute("SELECT amount_paise FROM orders WHERE id='logical-order'").fetchone()[0]
        captures=db.execute("SELECT count(*) FROM payments WHERE order_id='logical-order' AND state='CAPTURED'").fetchone()[0]
        debits=db.execute("SELECT count(*) FROM debits WHERE order_id='logical-order'").fetchone()[0]
        refunded=db.execute("SELECT coalesce(sum(amount_paise),0) FROM refunds WHERE order_id='logical-order'").fetchone()[0]
        events=db.execute("SELECT count(*) FROM outbox WHERE order_id='logical-order' AND event_type='payment.captured'").fetchone()[0]
    checks={'singleCapture':captures<=1,'singleDebit':debits<=1,'refundBound':refunded<=amount,'durableCaptureEvent':events==1}
    return {'source':'actual isolated SQLite records','orderAmountPaise':amount,'captures':captures,'providerDebits':debits,
            'refundedPaise':refunded,'captureOutboxEvents':events,'checks':checks,
            'violations':[name for name,passed in checks.items() if not passed]}

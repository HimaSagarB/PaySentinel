#!/usr/bin/env python3
"""Opt-in synthetic merchant seed through the public, CSRF-protected API."""
import http.cookiejar
import json
import os
import urllib.error
import urllib.request

BASE = os.environ.get('PAYSENTINEL_URL', 'http://127.0.0.1:8080')
EMAIL = os.environ.get('PAYSENTINEL_DEMO_EMAIL', 'demo@paysentinel.test')
PASSWORD = os.environ.get('PAYSENTINEL_DEMO_PASSWORD')
if not PASSWORD or len(PASSWORD) < 12:
    raise SystemExit('Set PAYSENTINEL_DEMO_PASSWORD to a unique synthetic password of at least 12 characters.')
client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
def call(path, body=None):
    headers = {'Accept': 'application/json'}
    if body is not None:
        with client.open(BASE + '/api/v1/auth/csrf', timeout=10) as response:
            csrf = json.load(response)
        headers[csrf['headerName']] = csrf['token']
        headers['Content-Type'] = 'application/json'
    request = urllib.request.Request(BASE + '/api/v1' + path, data=None if body is None else json.dumps(body).encode(), headers=headers)
    with client.open(request, timeout=10) as response:
        return json.load(response)
try:
    call('/auth/register', {'email': EMAIL, 'password': PASSWORD, 'businessName': 'Sentinel Demo Store'})
except urllib.error.HTTPError as error:
    if error.code != 409:
        raise SystemExit(f'Demo registration failed (HTTP {error.code}).') from None
try:
    profile = call('/auth/login', {'email': EMAIL, 'password': PASSWORD})
except urllib.error.HTTPError as error:
    raise SystemExit(f'Demo login failed (HTTP {error.code}); existing accounts are never overwritten.') from None
print(json.dumps({'email': profile['email'], 'merchantId': profile['merchantId'], 'status': 'Synthetic merchant ready'}, indent=2))

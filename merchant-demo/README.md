# Independent merchant storefront

The separate Node 24.15+ HTTP server keeps its merchant API key on the server, lists two synthetic products, creates orders and scoped checkout sessions through the real gateway, and persists purchases in its own SQLite database. It also accepts signed `payment.captured` webhooks and stores event IDs before updating receipts. No external npm dependency is needed. Node currently emits an experimental SQLite warning on the verified Node 24.15 runtime; no SQLite maturity guarantee is implied.

```sh
# Start gateway, Provider Alpha and frontend first. Generate a key and webhook endpoint in the merchant UI.
export MERCHANT_API_KEY='ps_test_your_one_time_secret'
export PAYSENTINEL_WEBHOOK_SECRET='one_time_signing_secret_from_endpoint_creation'
node merchant-demo/server.mjs
```

Open http://127.0.0.1:4173. Buy a synthetic product, complete hosted checkout, then return to the storefront and refresh the latest purchase. Purchases persist under ignored merchant-demo/.data/store.sqlite. API keys and payment credentials never appear in browser source. A per-purchase idempotency key is retained across an in-page retry; gateway order creation remains authoritative. The receiver is local-only and is not a hardened public storefront.

Register `http://127.0.0.1:4173/webhooks/paysentinel` for `payment.captured` in the local gateway, which explicitly allows loopback for development. The receiver checks the HMAC-SHA256 signature over `timestamp + "." + raw body`, rejects timestamps outside five minutes and deduplicates event IDs in SQLite. `PORT` and `PAYSENTINEL_URL` configure its listener port and gateway base URL. The Phase 4 smoke test stops/restarts the receiver and verifies retry plus deduplication. Its SQLite data remains local synthetic evidence; the test never resets it.

GET receipt polling remains available as a recovery path if a delivery is delayed. The webhook can mark the local receipt PAID before that poll.

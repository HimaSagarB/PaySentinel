# Phase 1 API contracts

Historical Phase 1 snapshot. [Phase 2 API additions](PHASE2.md) supersede payment creation, payment response and ledger details below.

Base: http://127.0.0.1:8080/api/v1. [OpenAPI 3.1 JSON](openapi.json) describes implemented routes; no Swagger UI is installed yet.

## Authentication and request protection

Browser: GET /auth/csrf sets HttpOnly PS_CSRF cookie and returns {token, headerName}. Send that masked token in the returned header with browser POST/DELETE calls and preserve cookies. Login sets HttpOnly PS_ACCESS / PS_REFRESH, SameSite Strict. Browser requests use same-origin credentials through Vite. GET /auth/me returns the signed-in profile. POST /auth/refresh rotates access + refresh tokens; POST /auth/logout revokes the session. A browser can call logout even after access expiry if CSRF protection is satisfied.

Merchant server: Authorization: Bearer ps_test_... . Valid API keys can access orders/payments/checkout-session creation, not credential management. They do not require CSRF. Never embed these keys in client JavaScript.

Customer: X-Checkout-Token scopes access to one checkout order. It is not a merchant login or API key. No cookie authentication or CSRF token is used on checkout endpoints.

| Method / path | Contract |
| --- | --- |
| GET /auth/csrf | Public; masked CSRF token and headerName |
| POST /auth/register | email, password, businessName; creates MERCHANT only; 201 profile |
| POST /auth/login | email, password; 200 profile plus cookies |
| POST /auth/refresh | Refresh cookie + CSRF; 204, rotated cookies |
| POST /auth/logout | CSRF; 204, revoke session and clear cookies |
| GET /auth/me | Browser session; profile/roles |
| GET /merchants/me | Merchant browser session; id/businessName/status |
| GET /merchants/api-keys | Merchant browser session; metadata only |
| POST /merchants/api-keys | Browser + CSRF; {name}; 201, one-time secret |
| POST /merchants/api-keys/{id}/rotate | Browser + CSRF; revoke previous and return replacement secret |
| DELETE /merchants/api-keys/{id} | Browser + CSRF; 204 |
| POST /orders | Browser + CSRF or API key; Idempotency-Key required; 201 order |
| GET /orders | Tenant-scoped {items,total,limit,offset}; limit 1–100, offset 0–10000 |
| GET /orders/{id} | Tenant-scoped order |
| POST /orders/{id}/cancel | Only CREATED order; cancelled order cannot pay |
| POST /orders/{id}/checkout-sessions | 201 {id,checkoutUrl,expiresAt}; 15 min maximum |
| GET /payments | Tenant-scoped paginated payment attempts |
| POST /payments | {orderId,method,instrument}; authorize and auto-capture; 200 final or 202 pending |
| GET /payments/{id} | Tenant-scoped payment |
| GET /payments/{id}/timeline | Ordered persisted state history |
| POST /payments/{id}/recheck | Query original provider; 200 final or 202 unresolved |
| GET /checkout | X-Checkout-Token; order, businessName, payments |
| POST /checkout/payments | X-Checkout-Token; {method,instrument}; 200 final or 202 pending |
| POST /checkout/payments/{id}/recheck | X-Checkout-Token; validates same order; original-provider query |

## Merchant integration example

Set MERCHANT_API_KEY in your terminal from the one-time UI secret. Do not put it into version control.

```sh
curl -sS http://127.0.0.1:8080/api/v1/orders \
  -H "Authorization: Bearer $MERCHANT_API_KEY" \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: example-invoice-001' \
  -d '{"merchantReference":"INV-001","amountPaise":100000,"currency":"INR","description":"Synthetic purchase","metadata":{},"expiresInSeconds":3600}'
```

Use the returned order ID:

```sh
curl -sS http://127.0.0.1:8080/api/v1/orders/ORDER_ID/checkout-sessions \
  -H "Authorization: Bearer $MERCHANT_API_KEY" -X POST
```

Open checkoutUrl. INR amounts are integer paise, 1–100000000000. Order expiry is 60–86400 seconds. Metadata has at most 20 top-level keys and a serialized length cap of 4096 characters. Reuse the original Idempotency-Key and body when retrying order creation. Identical replay returns the original creation snapshot, not an updated current order; GET the order for current status.

## Predefined provider instruments

UPI: upi_success, upi_decline, upi_lost_response. Card: card_success, card_decline, card_lost_response. Method must match instrument. A decline is definitive and allows another order attempt. Lost confirmation yields UNKNOWN with a provider debit already committed. Retrying the same active order/instrument returns its existing payment; a different instrument is blocked until resolution. Payment-key request replay/payload tracking remains Phase 2; the implemented protection is order reservation plus stable provider operation identifiers.

Typical errors: 400 invalid request, 401 missing/expired auth, 403 role/CSRF denial, 404 missing or wrong-tenant resource/expired checkout token, 409 conflicting replay/order state, 429 authentication limit. Problem Details responses expose safe detail/status and, for application errors, code/correlationId. Every gateway response has X-Correlation-ID. Authentication limits use a fixed five-minute window, so retry after the window expires.

Provider endpoints on 8081 use X-Provider-Token and are not merchant APIs: POST /provider/v1/authorizations, POST /provider/v1/transactions/{paymentReference}/capture, GET /provider/v1/transactions/{paymentReference}. No real bank network is involved.

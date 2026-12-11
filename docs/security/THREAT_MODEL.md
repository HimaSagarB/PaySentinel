# Phase 1 threat model

All data and instruments are synthetic. Assets are merchant isolation, API/session credentials, provider operation identity and persisted evidence. Browser, merchant server, gateway database and independent provider are distinct trust boundaries.

| Threat | Implemented control | Verification / residual risk |
| --- | --- | --- |
| Password database disclosure | BCrypt cost 12; token/key values stored as hashes | Hash-storage and auth tests; no email verification/password reset or complete credential-stuffing defense |
| Session replay/expiry | 30-minute access, absolute seven-day refresh, atomic rotation and logout revocation | Expired access, old refresh rejection and logout tested; cross-tab refresh coordination and family-reuse alerts pending |
| Browser CSRF | HttpOnly expected-token cookie, masked header token, SameSite Strict | Real CSRF endpoint/cookies exercised in integration/live HTTP/browser; no permissive CORS |
| Merchant B reading/altering merchant A records | Principal-derived merchant ID and ownership predicates; composite order FK | Cross-tenant order/payment/session/key calls rejected; no arbitrary caller merchant ID accepted |
| API-key escalation | Merchant-only permissions; browser session required for key management | Key cannot mint keys or use browser profile route; runtime host compromise remains out of scope |
| Checkout token abuse | 256-bit random token, hash storage, expiry, same-order payment/recheck checks | Expired/cross-tenant token paths rejected; links are bearer capabilities and must be protected |
| Concurrent duplicate debit | Short order lock, partial unique chargeable index, stable provider identifiers | Eight concurrent requests yielded one provider debit; complete payment-key engine/1,000-request invariant test pending Phase 2 |
| Lost provider confirmation | UNKNOWN blocks another potentially chargeable attempt; original-provider query | Commit-before-HTTP-504 and safe recheck tested; automatic recovery and wider chaos scenarios pending |
| State-history tampering | Immutable financial identity and append-only audit/history; versioned transitions | Mutation rejected; complete SQL transition graph and ledger controls pending Phase 2; DBA remains privileged |
| Role escalation | Registration grants only MERCHANT; backend roles checked each request | AUDITOR write denial tested; no public assignment endpoint, full operations UIs pending |
| Authentication flood | Atomic fixed-window account/IP counters, failure counts commit | Account limit tested; trusted proxy identity, retention cleanup and distributed abuse protections pending |
| SQL injection / XSS | Parameterized SQL, React escaping, sample storefront textContent + CSP | No complete injection/XSS penetration suite yet; rich untrusted HTML is not rendered |
| Provider record tampering by gateway | Separate database server/user and HTTP service token | Provider restart/query and unauthenticated rejection tested; provider least privilege and callback authentication pending |
| SSRF/webhook forgery/replay | Webhook configuration/delivery endpoints are not exposed yet | Implement allowlisted HTTPS resolution, network egress, signing, encryption and replay tests in Phase 4 |
| Unauthorized fault injection | No laboratory/destructive API exists in Phase 1 | Future lab must be isolated, authorized and bounded |

Local defaults are not public deployment credentials. No independent security review, dependency vulnerability scan, regulatory compliance, real fraud accuracy or production readiness is asserted.

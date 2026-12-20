# Paytm करो Money Home demo

## Open the demo

From `frontend`, run `npm ci` and `npm run dev`. Open
`http://127.0.0.1:5173/money-demo` for the standalone browser demo.
The signed-in merchant workspace also links to Money home at `/money-home`.
The optional AI explanation needs the full backend, a merchant session and
the configured LLM provider described in the main README.

## Demonstrate the journey

1. Open Money home. Compare the monthly budget, category totals and prior month.
   Expand the comparison to inspect the figures behind each explanation.
2. Review the seven-day estimate and its listed bills. Change the demo balance
   and budget in Privacy settings to see the estimate and budget change.
3. Open Goals, create a target and record a simulated contribution.
4. Open Family circle, enable it, invite the demo member and simulate acceptance.
   Share one bill and open the member preview. Stop sharing or disable the circle
   to revoke access in the preview.
5. In Privacy settings, turn spending insights off. External AI sharing is off
   by default. If enabled, a signed-in merchant can explicitly request an AI
   summary of category totals and budget. Names, goals and family bills are omitted.
6. In hosted checkout, the connection check probes the application's readiness
   endpoint. Slow responses show a warning; offline or unreachable service
   prevents starting payment until a successful recheck.

## What the demo proves

The money dashboard uses synthetic sample transactions, an entered balance and
local browser storage. Family invitations, contributions and sharing are local
simulations. There is no real bank connection, cross-device sharing, transfer,
push delivery or live prediction of bank availability. Clearing browser data
removes the local state. Do not enter real financial information.

Category comparisons and forecasts use arithmetic and explicit thresholds.
The optional LLM explains supplied aggregates in English, Hindi or Kannada;
browser speech synthesis reads the explanation when supported. The payment
recovery model separately ranks synthetic recovery options using method health,
amount, attempt count and method. Its scores are estimates, and its training
data is synthetic (see `ai/train.py`).

## ACID and payment reasons

Atomicity, consistency, isolation and durability help keep database changes
reliable. A transaction can be durably recorded with an unknown outcome.
The provider's recorded response or status lookup supplies a known failure
reason when available. A timeout alone cannot establish the cause or whether
money moved. The application rechecks the original payment before allowing
another charge. AI can explain evidence or rank eligible recovery options;
it cannot establish an unobserved bank outcome.

## Production boundary

A real launch would need authorized payment and financial-data integrations,
appropriate consent, access controls, retention and security review, and
validation of forecast accuracy. Account-wide history would require an
appropriate regulated integration and explicit consent. The local demo's
privacy controls are illustrative and are not a production consent service.

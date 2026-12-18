# PaySentinel AI • Presenter guide

## Before taking the stage
Open PaySentinel.html locally. This edition runs without the payment server or network. Rehearse the hosted version separately with the stack running. Keep the checkout video ready. Use only synthetic records.

To rebuild the single file, open frontend and run npm ci followed by npm run offline. The file appears under dist. For a full installation follow the repository README. Start a new synthetic merchant and create a ₹1,200 order. In Orders, select Checkout and open the hosted link.

## Three minutes

**0:00–0:30** A shopper sees a payment error. The merchant wants the sale, but a timeout could mean the bank already took the money. PaySentinel separates two questions. Is another attempt safe? If it is, which next step is most likely to help?

**0:30–1:20** Select definitive decline in the hosted checkout, then pay. The server checks the order and asks three trained classifiers about the next step. Select the suggested method, explicitly choose a successful test instrument and confirm. Open Payments and show the captured row and journal. Explain that the simulator controls the outcome. In the offline backup, click Decline and move the health slider from 45% to 95% to see the ranking change.

**1:20–1:50** In the demo center, reset and select Timeout. Try Capture. The second attempt is blocked. Choose Verify. Point out that the attempt count remains one. Even if an AI model is unavailable, the original provider determines the outcome.

**1:50–2:25** Open Network review. Select Mango Market and show its refund share and links. Click Shared only. A common bank and device justify investigation but can have a legitimate explanation. Enter a review note. Escalation never moves money.

**2:25–3:00** Run Policy comparison. Read the actual two counts. The simulation gives both policies the same checkout contexts. We need a controlled test to learn what happens with real shoppers. Our request is a 60-day pilot with 50 consenting merchants. The primary threshold is one extra completed order per 100 eligible failures and no duplicate debit.

## Five minutes
Add one minute after the checkout. Request a ₹500 refund and show the Intelligence page. The finance reviewer signs in separately. Where an authorised synthetic FINANCE account is available, refresh the queue after projection and show the evidence, reason and recorded decision. Merchant accounts have no access. Otherwise show the practice network.

Add one minute before closing. Explain that 4,000 eligible failures at a ₹1,000 ticket would yield ₹40,000 incremental monthly payment volume at the target. Paytm must separately validate method economics, consent and partner permissions. Describe shadow mode for the first 30 days and the controlled comparison for the next 30.

## Likely panel questions

**Why use AI?** A fixed rule cannot adapt the ranking to combinations of ticket size, prior failures and method performance without manually specifying each interaction. Compare with current rules before expanding.

**How do you prevent a double debit?** Payment state, idempotency, the database constraint on chargeable attempts and provider verification operate independently of the recommendation. A model score never posts a journal.

**How much improvement is proven?** The offline training evaluation found 306 more completions in 4,000 simulated contexts. The generator sets the outcome assumptions. We have no measured live lift.

**Why combine recovery and AML?** The same committed payment record lets a reviewer examine subsequent refunds and payouts. Recovery can optimize completion without granting the model control over settlement.

**How reliable is detection?** The model flagged 61 of 1,000 synthetic controls. We need adjudicated cases, prevalence estimates and a review budget before setting a live threshold.

**What is the fallback?** A model outage leaves manual checkout and provider reconciliation available. If venue connectivity fails, the self-contained HTML file runs local scoring. Show the recorded browser journey for persistence.

## Test notes
The local run used Java 21, PostgreSQL 18, a separate Alpha provider database, Vite and Chromium. Maven package ran 17 tests. Three browser scenarios passed together, and the FINANCE-only scenario passed separately with an isolated fixture. Set TEST_FINANCE_EMAIL only for a disposable synthetic reviewer with a matching test password and one open case. The full Docker, Redis, Kafka, image scanning and Testcontainers suites require separate verification.

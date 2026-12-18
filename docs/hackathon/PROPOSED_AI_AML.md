> Historical proposal. See [implemented prototype and evaluation](FINALE.md) for the current scope.

# PaySentinel AI: proposed payment recovery and AML intelligence

**Status: proposal for the Paytm Payments hackathon.** The public PaySentinel repository currently implements synthetic checkout, rule-based provider routing, provider simulation, idempotency, ledger posting, reconciliation, event delivery, basic risk controls and audited review. It does **not** implement AI recovery, an AML model, live KYC integration, sanctions screening, FIU-IND reporting or real-money processing. This document describes the proposed extension and the evidence needed before any live use.

## Why this belongs in the Payments theme

Paytm's merchant payment mix can grow only if legitimate payments complete reliably and the payment network can identify suspicious patterns without indiscriminately disrupting merchants. PaySentinel already addresses duplicate charges, lost confirmations and financial consistency. The proposed AI layer would recommend safe recovery actions for failed payments and prioritise suspicious merchant activity for human investigation while preserving an auditable payment record. AML triage is internal compliance decision support, not a customer-facing claim that a payment is “AML-safe.”

## Proposed solution architecture

```mermaid
flowchart LR
    Merchant[Merchant checkout] --> Core[PaySentinel payment core]
    Providers[Independent provider evidence] --> Core
    Core --> Recovery[Proposed recovery model]
    Recovery --> Safety[Deterministic retry and UNKNOWN-state gate]
    Safety --> Core
    Core --> Ledger[(Payment state + double-entry ledger)]
    Ledger --> Outbox[Transactional outbox]
    Outbox --> Events[Versioned payment / refund / settlement events]
    Profile[Authorised merchant KYC + expected activity profile] --> Features
    Events --> Features[Privacy-minimised feature pipeline]
    Features --> Rules[Rules baseline]
    Features --> Model[Proposed anomaly + graph models]
    Rules --> Triage[Policy and explainable alert triage]
    Model --> Triage
    Triage --> Case[Role-gated compliance case + evidence]
    Case --> Officer[Authorised compliance officer]
    Officer --> Reporting[Regulated-entity reporting route]
```

The payment, ledger and provider-recovery path remains deterministic. The recovery model ranks eligible actions, including doing nothing; the existing idempotency and original-provider checks authorise execution. Model output never posts a journal, blindly retries an `UNKNOWN` payment, changes a settlement, freezes a merchant, or files a suspicious transaction report on its own. Any AML intervention requires an approved policy and the authorised operator's review. The proposed AML service consumes a versioned, deduplicated event stream after the payment transaction commits, so a model outage cannot corrupt the financial book.

### AI recovery decision

For a failed checkout with a definitive outcome, compare no action, delayed retry and an allowed alternative method using observable context such as method, error category, recent route health, merchant preferences and prior attempts. Estimate incremental completion probability and intervention cost, then choose only among actions permitted by the deterministic policy. For an uncertain provider outcome, preserve `UNKNOWN` and query the original provider before considering a new action. Evaluate the model against the existing rule-based route and recovery policy on held-out synthetic data before any live pilot; do not claim conversion lift from the current repository.

### Data and detection

1. **Merchant context:** Use an authorised merchant risk profile, verified business category and expected transaction pattern. KYC records remain in the regulated operator's controlled system; the model receives only the fields approved for this purpose.
2. **Event features:** Aggregate payment, refund, remittance and payout behaviour over short and longer windows. Candidate signals include abrupt volume changes, repeated near-identical amounts, unusually concentrated counterparties, rapid refund cycles, links between merchant accounts and patterns inconsistent with the verified business profile. These are *investigation signals*, not proof of laundering.
3. **Hybrid detection:** Begin with transparent rules as a baseline. Add an anomaly model for unusual merchant trajectories and a graph model for linked-entity patterns only after data access and validation. If reliable adjudicated labels become available, evaluate a supervised alert-ranking model. Keep model versions, feature definitions and thresholds reproducible.
4. **Explainable cases:** Store the triggering event IDs, time window, feature values, rule hits, model version and score, reviewer actions and final disposition. Deduplicate repeated alerts from the same evidence. Restrict case visibility by role, retain evidence under the applicable policy, and audit all access.

### Safety and evaluation

- **Human authority:** The model prioritises cases; designated compliance staff decide investigation, escalation and any reporting through the authorised entity. Merchant/payment restrictions require separately approved policy and legal review.
- **Data protection:** Minimise personal data, avoid card credentials, encrypt data in transit and at rest, limit retention and access, and test for disparate alert burdens across merchant segments. Do not train on prohibited or unapproved data.
- **Reliability:** Kafka replay and idempotent consumers must not create duplicate cases. A delayed or unavailable model falls back to the rules baseline; core checkout and ledger posting remain available.
- **Metrics:** Measure alert precision, recall on adjudicated known cases, review time, false-positive impact on legitimate merchants, model drift and financial-invariant failures. Synthetic scenarios verify software behaviour; they cannot establish real-world AML detection accuracy.

## First 60-day pilot

**Days 1-30:** With Paytm compliance approval, run both models in shadow mode on a consented, permissioned merchant cohort. Define recovery and AML baselines, labels and eligibility; replay authorised historical data and synthetic edge cases through the same pipeline. No model-driven merchant action.

**Days 31-60:** If safety gates pass, compare AI-assisted recovery with current policy on eligible definitive failures and let compliance reviewers use ranked AML cases while existing rules remain active. Primary go/no-go target: at least **+1 percentage point in successful completion of eligible failed checkouts** versus control. AML target: **25% less analyst time per confirmed useful case** with no loss of recall on the adjudicated known-case set. Safety gates: **zero duplicate debits, unauthorised AML holds and ledger mismatches**. Targets are pilot hypotheses, not achieved results. If labels or sample sizes are insufficient, extend shadow evaluation rather than claim efficacy.

## Regulatory and partner route

The [RBI Payment Aggregator Master Direction](https://www.rbi.org.in/Scripts/BS_ViewMasDirections.aspx?id=12896) requires merchant CDD, subsequent transaction monitoring against the merchant's business profile, and FIU-IND registration/reporting for non-bank payment aggregators. Paytm's legal/compliance team must determine the applicable authorised entity, data-sharing basis, reporting ownership, record retention and any partner approval before live use. The proposed system is decision support for that entity; it is not an AML licence or a substitute for its obligations.

## Build sequence and GitHub evidence

1. Add a recovery decision module that compares eligible actions to the rule-based baseline, with deterministic safety checks and no action on unresolved `UNKNOWN` outcomes.
2. Add synthetic AML event schemas and a separate consumer to the existing PaySentinel outbox/Kafka path; prove replay and deduplication.
3. Add documented rules, privacy-minimised features, an anomaly/graph model trained on *labelled synthetic* scenarios, explainable case records and a compliance-only review UI. Publish baseline comparisons and false-positive controls.
4. Extend CI with model, access-control, replay, drift and financial-invariant tests. Publish a synthetic demo and limitations. A live pilot requires Paytm-controlled data and approvals not available to this repository.

The [existing verification record](../../PROJECT_STATUS.md) supports the payment foundation. No current PaySentinel test result is presented as evidence that the proposed AML model works.

# PaySentinel AI
## PaytmKaro • Payments • Bengaluru, 20 December 2026
Hima Sagar B, Shiva Krishna and Ram Jaideep

### The decision
Approve discovery for a capped, 50-merchant test of assisted payment recovery. The first customers are online and omnichannel retailers who accept multiple methods through one checkout. Target the moment after a definitive decline, when a customer can still choose another method on the same order. For an unresolved timeout, the original provider must establish what happened first.

### Evidence and limitations
On 18 December our local browser test created an order, declined UPI, displayed PS-1 advice, switched to card and captured ₹1,200. A ₹500 refund created a review case. A finance user escalated it with a reason and the decision survived reload. A merchant session received HTTP 403 on the restricted queue. This reproduces the mechanics with a simulated provider. It cannot estimate abandonment at Paytm. Request anonymised abandonment by reason, retry frequency and duplicate complaints before estimating demand.

### Why Paytm and how large?
[Paytm's FY26 earnings release, operating metrics](https://paytm.com/document/ir/financial-results/fy2025-26/Paytm_Earning-Release_Q4-FY2026-FY-2026.pdf#page=14) reports 1.51 crore subscription merchants including devices at March 2026. That population includes merchants outside online checkout. Assuming 1% suitability gives 151,000 candidates. At 5% adoption in 12–24 months that gives 7,550 merchants. At 0.5% suitability and 2% adoption the result is 1,510. Neither is a demand forecast. Validate channel overlap, eligibility and willingness to join with Paytm's merchant team.

Paytm can use established merchant relationships to recruit a cohort and acquiring partners to confirm provider outcomes. Test whether merchants retain a larger share of eligible checkout volume with Paytm when customers can finish the same order without leaving checkout.

### Merchant economics
Assume 100,000 attempts a month, 8% failures, half eligible, and a ₹1,000 mean ticket. Count incremental paid orders only once.

| Absolute improvement | Extra orders/month | Extra monthly payment volume |
|---|---:|---:|
| 0.5 percentage points | 20 | ₹20,000 |
| 1 percentage point | 40 | ₹40,000 |
| 5 percentage points | 200 | ₹2,00,000 |

For Paytm, multiply the incremental settled value of each method by its contracted net contribution rate. Subtract intervention, review, dispute and infrastructure expenses. At the middle scenario, a hypothetical 0.20% net rate yields ₹80 per merchant per month before those expenses. No rate is assumed for UPI. Confirm method mix and contribution with finance. A positive conversion result can still fail the economics test.

### What runs

The optional backend LLM integration adds finance investigation drafts with saved evidence snapshots and checkout questions grounded in payment state and synthetic recovery advice. Finance can supply a merchant explanation for comparison with records. The assistant has no financial-action tools. Configure the server key and exact model ID using [LLM setup](LLM-SETUP.md). Provider integration tests use a local stub; live BharatCode model quality and compatibility still require credentials and evaluation. The original recorded demo predates this addition.

```mermaid
flowchart LR
  Order --> Provider
  Provider -->|unknown| Verify[Original provider lookup]
  Provider -->|decline| Gate[Order and attempt checks]
  Gate --> Rank[Embedded boosted trees]
  Rank --> Customer[Customer selects a method]
  Customer --> Order
  Provider -->|capture| Ledger
  Ledger --> Outbox
  Outbox --> Projection[Deduplicated event projection]
  Projection --> Forest[Isolation Forest and refund rule]
  Forest --> Queue[Finance review and audit]
```

PS-1 fits three gradient boosting classifiers on 18,000 synthetic contexts. Features are the recent smoothed completion rate for the merchant and method, ticket size, number of failures and UPI indicator. Each classifier estimates an outcome under a different action. A separate POST endpoint validates the checkout token, locks the order, rejects stale or uncertain attempts and saves one decision per failed payment. The advice never initiates payment. Checkout still requires customer confirmation. Four failures stop prompts. Choosing a different method leaves the synthetic outcome selector unchanged, so explicitly choose the next test outcome.

The projection reads committed version 1 payment, refund and settlement events directly from the outbox, independent of Kafka delivery. Event IDs prevent duplicate projection. A rolling 24-hour aggregate compares captured volume with the previous seven days and calculates refund and payout ratios. With no prior volume, the ratio defaults to one. With no captures, the denominator floors at one paise. Delayed refunds and seasonal peaks can overstate risk. The console shows peak evidence per open case. FINANCE is a synthetic reviewer role. The review writes a rationale and audit entry and cannot change funds.

The offline lab uses the same model parameters. Four fictional merchant profiles link to pseudonymous devices and beneficiaries. The graph counts identifiers shared with another merchant and feeds the count into the anomaly score. The persisted path supplies zero shared links until authorised relationship data exists. The demo graph does not expose tenants to one another. Circular flow detection, verified profiles, segment baselines and production-grade compliance reporting remain pilot work.

### Evaluation and safety
Run `python ai/train.py` from the root after installing `ai/requirements.txt` in an isolated environment. This regenerates both model files. The reference run used scikit-learn 1.7.0. Model-only scoring on 4,000 separate synthetic examples produced 1,980 completions (49.50%) against 1,674 (41.85%) for always retrying. The difference is 306 orders or 7.65 percentage points. The browser runs a separate seeded cohort of 1,000 with the four-failure policy cap. Neither experiment measures Paytm's existing policy. Outcomes come from the same assumptions as training. Compare against actual rules and calibrate probabilities with independent data before using estimates externally.

At a threshold of 0.58 the forest alone flagged 198 of 200 injected anomalies and 61 of 1,000 controls. Synthetic precision was 76.4% and recall 99%. The full workflow additionally opens cases at a refund ratio of 30%. That policy requires separate validation. A flag identifies unusual activity, never guilt. At a lower real prevalence, precision could fall sharply. Report analyst capacity and missed cases by merchant segment.

### Pilot and controls
1. Days 1–30. Recruit 50 consenting merchants. Run shadow scoring only. Measure the baseline and establish independent case labels. Review data quality, calibration by segment, expiry, chargeback risk, incident procedures and sample size before exposing advice.
2. Days 31–60. Randomise eligible orders within merchant and method. Keep each order in one arm. Compare with existing policy by intention to treat. Primary outcome is a single captured order within 15 minutes divided by all eligible orders assigned to that arm. Target at least +1 percentage point with uncertainty intervals and no safety breach. Extend the test if inconclusive.
3. Compare analyst minutes per independently confirmed useful case with and without ranking. Target a 25% reduction with no drop in recall on adjudicated cases. Sample low-ranked events too. Record timestamps for active review separately from queue waiting time.
4. Halt intervention on any duplicate debit, unauthorised hold or ledger mismatch. Disable advice, retain evidence, reconcile with the original provider and require incident review. Monitor model availability, complaint rates, refunds, reversals and changes in input distributions.

### Partners, privacy and staffing
Use the applicable authorised payment aggregator and acquiring partners. Ask compliance to confirm the entity, permitted recovery actions, customer consent, KYC access, retention, grievance handling, regulatory reporting ownership and relevant NPCI and data protection requirements. Review the [RBI Payment Aggregator Directions](https://www.rbi.org.in/Scripts/BS_ViewMasDirections.aspx?id=12896) with counsel before a live pilot. Keep identifiers and raw KYC in the controlled environment. Restrict evidence by role, audit access and agree deletion schedules. Only authorised officers decide real interventions or reporting.

Request one product owner, two backend engineers, an ML engineer, a risk lead and acquiring support. Propose a ₹2 lakh ceiling for non-staff pilot expenses, subject to approval, with ₹80,000 for isolated infrastructure, ₹70,000 for review and validation and ₹50,000 contingency. No budget has been committed.

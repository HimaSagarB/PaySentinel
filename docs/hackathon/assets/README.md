# Finale demo assets

Download PaySentinel.html and open it in a browser to run the synthetic recovery, comparison and network demo offline. It is rebuilt with npm run offline from frontend.

Checkout.webm records the tested synthetic hosted checkout journey.

Reliability-evidence.zip contains the original 17-scenario run and isolated replays. The original run includes a Kafka restart timeout and a Windows SQLite cleanup failure. Both scenarios passed on replay. The subsequent sequential Maven run passed 17 unit/property tests and 40 integration tests.

The detailed business case is in ../FINALE.md and the presenter walkthrough is in ../SHOW.md.

The model scores and experimental results use synthetic data. The offline graph uses fictional relationships.

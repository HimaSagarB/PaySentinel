# LLM setup

Implemented: finance investigations with saved evidence snapshots and reviewer-supplied merchant explanations; checkout questions using the scoped payment state and existing synthetic model advice. These use a backend OpenAI-compatible chat-completions adapter. They cannot execute financial actions. The offline HTML demo does not call the LLM.

## Add your key

Create or edit `.env` in the repository root, next to `docker-compose.yml`. Preserve any existing settings. Add:

```dotenv
BHARATCODE_API_KEY=your_actual_key
BHARATCODE_MODEL=exact_model_id_from_your_BharatCode_account
BHARATCODE_BASE_URL=https://bharatcode.ai/api/model/v1
```

Use the exact model identifier your account supports. BharatCode's homepage advertises Qwen 4 while its developer examples still reference Qwen 3.6. No model ID is guessed or silently substituted. See https://bharatcode.ai/build and https://bharatcode.ai/account .

The root `.env` is ignored by Git. Never use a `VITE_` prefix, put the key in frontend files, paste it into chat, or commit it. `.env.example` contains empty placeholders only. Docker Compose reads root `.env`; a Java process started directly does not. For a direct Java launch, set these names in the process environment or your IDE run configuration.

From the repository root, rebuild/recreate the already-provisioned local application:

```powershell
docker compose -f docker-compose.yml -f ../lab-runtime.yml --profile app up -d --build --wait payment-core
```

`../lab-runtime.yml` is this workspace's existing local runtime override. On a fresh checkout, follow the repository's initial provisioning instructions and use its appropriate Compose overrides. Keep the same overrides used to start your stack. After key-only changes, recreate payment-core with the same command without `--build`. A simple container restart does not reload changed Compose environment variables.

If Vite is already running, it picks up frontend changes. Otherwise run `npm run dev` in `frontend` and open http://127.0.0.1:5173 .

## Use the UI

1. Sign in as finance, open Recovery intelligence / Compliance queue, and select a case.
2. In Investigate with AI, optionally enter a synthetic merchant explanation and click Generate investigation.
3. Read the draft, cited findings and questions. Expand Evidence snapshot to inspect sources. Reload to see the saved draft.
4. Enter your own review rationale and use the existing ESCALATED or DISMISSED action. Generating a draft does not submit a decision.
5. At checkout, after a definitive failure and a recovery recommendation, use Ask about this payment. Ask why card was suggested. The response cites the saved synthetic-model estimate; it does not invent a success probability.

An old draft is explicitly a snapshot, not a live assessment. Generate again after evidence or explanation changes. The finance evidence includes at most the latest 30 payments and 30 committed financial events, plus the case's retained peak metrics; it is not a complete ledger investigation. Explanations remain unverified claims. Evidence-ID validation checks that cited records exist, not that every generated statement is true. Review all outputs.

The adapter limits concurrency to two calls per process, uses a 60-second request deadline, bounds prompts and outputs and rejects missing/unknown citations. It exposes no mutation tools. Missing configuration, provider errors and invalid JSON show a visible unavailable state. No canned response is presented as live AI. Ordinary payments and manual reviews continue working.

Use synthetic data with this prototype. Live provider quality, account permissions and model compatibility must be checked after supplying credentials. Local tests use an HTTP provider stub and do not establish real model reasoning quality. No standalone merchant portal, receipt upload/OCR, multilingual quality guarantee or autonomous AML decision is included.

## Verification

The full backend run covered 23 unit/property tests and 41 integration tests. It found a saved-draft JSON serialization bug at the Jackson 2 / Jackson 3 boundary. After fixing that bug, all 23 unit tests and the affected integration test passed again; the other 40 integration tests had passed in the full run. The finance browser contract test verifies generation, evidence navigation, reload and visible provider errors without a decision submission. Frontend production build and ESLint passed. The repository-wide formatting check still reports pre-existing formatting issues in 25 unrelated files; the changed frontend files were formatted.

Live end-to-end verification (`LIVE_LLM_TEST=1 npx playwright test tests/e2e/live-llm.spec.ts`) passed against `qwen4-35b-a3b` on 2026-12-20 in 42.7s: checkout explanation (4.75s) and finance contradiction detection with reload and escalation persistence (6.63s). This covers one synthetic scenario and does not establish general model accuracy.


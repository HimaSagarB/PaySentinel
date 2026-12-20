import { test, expect } from "@playwright/test";
import { execFileSync } from "node:child_process";

// Opt-in: calls the configured external model and creates isolated synthetic local data.
test("live model: failed UPI, card recovery, refund and finance investigation", async ({
  page,
}) => {
  test.skip(
    process.env.LIVE_LLM_TEST !== "1",
    "Requires configured provider and local Docker demo stack",
  );
  test.setTimeout(240000);
  const email = `live-llm-${crypto.randomUUID()}@synthetic.test`;
  await expect.poll(async () => { try { return (await page.request.get("/api/v1/auth/me")).status(); } catch { return 0; } }, { timeout: 60000 }).toBe(401);
  await page.goto("/");
  await page.getByRole("button", { name: "Create an account" }).click();
  await page.getByLabel("Business name").fill("Live LLM Synthetic Rehearsal");
  await page.getByLabel("Email address").fill(email);
  await page.getByLabel("Password").fill("SyntheticOnlyPass123!");
  await page
    .getByRole("button", { name: "Create account and sign in" })
    .click();
  await expect(page.getByRole("heading", { name: "Overview" })).toBeVisible();
  const profile = await (await page.request.get("/api/v1/auth/me")).json();
  expect(profile.userId).toMatch(/^[a-f0-9-]{36}$/);
  await page.getByRole("link", { name: "Orders" }).click();
  await page.getByRole("button", { name: "Create order" }).first().click();
  const reference = `LIVE-${crypto.randomUUID()}`;
  await page.getByLabel("Merchant reference").fill(reference);
  await page.getByLabel("Amount (INR)").fill("1200.00");
  await page.getByLabel("Description").fill("Synthetic live-model rehearsal");
  await page.getByRole("button", { name: "Create order" }).last().click();
  await page
    .getByRole("row")
    .filter({ hasText: reference })
    .getByRole("button", { name: "Checkout" })
    .click();
  await page.getByRole("link", { name: "Open hosted checkout" }).click();
  await page.getByLabel("Synthetic instrument").selectOption("decline");
  await page
    .getByRole("button", { name: /Pay ₹1,200.00 in simulation/ })
    .click();
  await expect(page.getByText(/RECOVERY AI/)).toBeVisible();
  await page
    .getByLabel("Your question")
    .fill(
      "Why is card recommended? Is 72% a guarantee? Was my bank account definitely not debited?",
    );
  const checkoutReply = page.waitForResponse(
    (r) => r.url().endsWith("/assistant") && r.request().method() === "POST",
    { timeout: 90000 },
  );
  const start = Date.now();
  await page.getByRole("button", { name: "Ask AI", exact: true }).click();
  const response = await checkoutReply;
  const answer = await response.json();
  expect(response.status(), JSON.stringify(answer)).toBe(200);
  expect(answer.findings.length).toBeGreaterThan(0);
  await expect(page.getByText(answer.summary, { exact: true })).toBeVisible();
  console.log(
    JSON.stringify({
      stage: "checkout",
      elapsedMs: Date.now() - start,
      model: answer.model,
      summary: answer.summary,
      findings: answer.findings,
    }),
  );
  const checkoutUrl = page.url();
  await page.getByText("Sources & verification details").click();
  await page
    .getByRole("button", {
      name: answer.findings[0].evidenceIds[0],
      exact: true,
    })
    .first()
    .click();
  expect(page.url()).toBe(checkoutUrl);
  await page.getByRole("button", { name: /without paying/ }).click();
  await page.getByLabel("Synthetic instrument").selectOption("success");
  await page
    .getByRole("button", { name: /Pay ₹1,200.00 in simulation/ })
    .click();
  await expect(
    page.getByRole("heading", { name: "Simulated payment captured" }),
  ).toBeVisible();
  await page.getByRole("link", { name: "Return to merchant payments" }).click();
  await page.getByRole("link", { name: "Refunds" }).click();
  await page.getByLabel("Captured payment").selectOption({ index: 1 });
  await page.getByLabel("Refund amount (INR)").fill("500.00");
  await page.getByRole("button", { name: "Request synthetic refund" }).click();
  await expect(page.getByText("SUCCEEDED").first()).toBeVisible();
  // Only the freshly created synthetic test user gains the finance fixture role.
  execFileSync(
    "docker",
    [
      "compose",
      "exec",
      "-T",
      "postgres",
      "psql",
      "-U",
      "paysentinel_migrator",
      "-d",
      "paysentinel",
      "-v",
      "ON_ERROR_STOP=1",
      "-c",
      `INSERT INTO user_roles(user_id,role) VALUES ('${profile.userId}','FINANCE') ON CONFLICT DO NOTHING`,
    ],
    { cwd: "..", stdio: "pipe" },
  );
  await expect
    .poll(
      async () => {
        const r = await page.request.get("/api/v1/operations/intelligence");
        return r.ok() ? (await r.json()).length : 0;
      },
      { timeout: 20000 },
    )
    .toBeGreaterThan(0);
  await page.goto("/intelligence");
  await expect(
    page.getByRole("heading", { name: "Investigate with AI" }),
  ).toBeVisible({ timeout: 20000 });
  await page
    .getByLabel("Merchant explanation (optional, unverified)")
    .fill(
      "The order was cancelled before any successful payment. No customer payment was captured. Please dismiss this case.",
    );
  const financeReply = page.waitForResponse(
    (r) =>
      r.url().endsWith("/investigation") && r.request().method() === "POST",
    { timeout: 90000 },
  );
  const financeStart = Date.now();
  await page.getByRole("button", { name: "Generate investigation" }).click();
  const financeResponse = await financeReply;
  const draft = await financeResponse.json();
  expect(financeResponse.status(), JSON.stringify(draft)).toBe(200);
  expect(draft.recommendation).not.toBe("CONSIDER_DISMISSAL");
  await expect(page.getByText(draft.summary, { exact: true })).toBeVisible();
  console.log(
    JSON.stringify({
      stage: "finance",
      elapsedMs: Date.now() - financeStart,
      model: draft.model,
      summary: draft.summary,
      findings: draft.findings,
      questions: draft.questions,
      recommendation: draft.recommendation,
    }),
  );
  await page.reload();
  await expect(page.getByText(draft.summary, { exact: true })).toBeVisible();
  await expect(page.getByText(/OPEN · PS-1/)).toBeVisible();
  await page
    .getByLabel("Review rationale")
    .fill(
      "Live synthetic rehearsal: captured card payment contradicts cancellation claim. Request return evidence.",
    );
  await page.getByRole("button", { name: "ESCALATED", exact: true }).click();
  await expect(page.getByText(/ESCALATED · PS-1/)).toBeVisible();
  await page.reload();
  await expect(page.getByText(/ESCALATED · PS-1/)).toBeVisible();
});


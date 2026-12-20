import { test, expect } from "@playwright/test";
import { execFileSync } from "node:child_process";

// Opt-in full 3-statement live test using BharatCode (en, hi, kn) and synthetic local data.
test("live ecosystem: Statement 1 (yield + packet), Statement 2 (hi/kn + UPI Circle hook), Statement 3 (Weekly Shield + suppression + kn briefing)", async ({
  page,
}) => {
  test.skip(
    process.env.LIVE_LLM_TEST !== "1",
    "Requires configured provider and local Docker demo stack",
  );
  test.setTimeout(300000);
  const email = `live-eco-${crypto.randomUUID()}@synthetic.test`;
  await expect
    .poll(
      async () => {
        try {
          return (await page.request.get("/api/v1/auth/me")).status();
        } catch {
          return 0;
        }
      },
      { timeout: 60000 },
    )
    .toBe(401);

  // Signup fresh merchant
  await page.goto("/");
  await page.getByRole("button", { name: "Create an account" }).click();
  await page.getByLabel("Business name").fill("Ecosystem Live Test Store");
  await page.getByLabel("Email address").fill(email);
  await page.getByLabel("Password").fill("SyntheticOnlyPass123!");
  await page
    .getByRole("button", { name: "Create account and sign in" })
    .click();
  await expect(page.getByRole("heading", { name: "Overview" })).toBeVisible();
  const profile = await (await page.request.get("/api/v1/auth/me")).json();

  // --- STATEMENT 1: High-AOV order > ₹2,000 + Decline + Card recovery + Refund ---
  await page.getByRole("link", { name: "Orders" }).click();
  await page.getByRole("button", { name: "Create order" }).first().click();
  const ref1 = `ECO-${crypto.randomUUID().slice(0, 8)}`;
  await page.getByLabel("Merchant reference").fill(ref1);
  await page.getByLabel("Amount (INR)").fill("2800.00");
  await page.getByLabel("Description").fill("High-AOV D2C synthetic test");
  await page.getByRole("button", { name: "Create order" }).last().click();
  await page
    .getByRole("row")
    .filter({ hasText: ref1 })
    .getByRole("button", { name: "Checkout" })
    .click();
  await page.getByRole("link", { name: "Open hosted checkout" }).click();
  await page.getByLabel("Synthetic instrument").selectOption("decline");
  await page
    .getByRole("button", { name: /Pay ₹2,800.00 in simulation/ })
    .click();
  await expect(page.getByText(/RECOVERY AI/)).toBeVisible();

  // --- STATEMENT 2: Vernacular Hindi + Kannada live checkout LLM ---
  await page.getByRole("button", { name: "हिन्दी", exact: true }).click();
  await expect(page.getByText(/साफ तौर पर मना कर दिया/)).toBeVisible();
  await page
    .getByLabel("Your question")
    .fill("कार्ड क्यों सुझाया गया? क्या बैंक से पैसे कटे?");
  const hiWait = page.waitForResponse(
    (r) => r.url().endsWith("/assistant") && r.request().method() === "POST",
    { timeout: 90000 },
  );
  const hiStart = Date.now();
  await page.getByRole("button", { name: "AI से पूछें", exact: true }).click();
  const hiRes = await hiWait;
  const hiBody = await hiRes.json();
  expect(hiRes.status(), JSON.stringify(hiBody)).toBe(200);
  expect(hiBody.summary).toMatch(/[\u0900-\u097F]/); // Devanagari script
  expect(hiBody.findings.length).toBeGreaterThan(0);
  console.log(
    JSON.stringify({
      stage: "checkout-hi",
      elapsedMs: Date.now() - hiStart,
      summary: hiBody.summary,
    }),
  );

  await page.getByLabel("Summary language").selectOption("kn");
  await expect(page.getByText(/ಸ್ಪಷ್ಟವಾಗಿ ತಿರಸ್ಕರಿಸಿದ್ದಾರೆ/)).toBeVisible();
  await page
    .getByLabel("Your question")
    .fill("ಕಾರ್ಡ್ ಏಕೆ ಸೂಚಿಸಲಾಗಿದೆ? ಹಣ ಕಡಿತವಾಗಿದೆಯೇ?");
  const knWait = page.waitForResponse(
    (r) => r.url().endsWith("/assistant") && r.request().method() === "POST",
    { timeout: 90000 },
  );
  const knStart = Date.now();
  await page.getByRole("button", { name: "AI ಕೇಳಿ", exact: true }).click();
  const knRes = await knWait;
  const knBody = await knRes.json();
  expect(knRes.status(), JSON.stringify(knBody)).toBe(200);
  expect(knBody.summary).toMatch(/[\u0C80-\u0CFF]/); // Kannada script
  expect(knBody.findings.length).toBeGreaterThan(0);
  console.log(
    JSON.stringify({
      stage: "checkout-kn",
      elapsedMs: Date.now() - knStart,
      summary: knBody.summary,
    }),
  );

  // Switch back to English, complete card capture & refund ₹1,000 (35.7% > 30%)
  await page.getByRole("button", { name: "English", exact: true }).click();
  await page.getByRole("button", { name: /without paying/ }).click();
  await page.getByLabel("Synthetic instrument").selectOption("success");
  await page
    .getByRole("button", { name: /Pay ₹2,800.00 in simulation/ })
    .click();
  await expect(
    page.getByRole("heading", { name: "Simulated payment captured" }),
  ).toBeVisible();

  await page.getByRole("link", { name: "Return to merchant payments" }).click();
  await page.getByRole("link", { name: "Refunds" }).click();
  await page.getByLabel("Captured payment").selectOption({ index: 1 });
  await page.getByLabel("Refund amount (INR)").fill("1000.00");
  await page.getByRole("button", { name: "Request synthetic refund" }).click();
  await expect(page.getByText("SUCCEEDED").first()).toBeVisible();

  // Create a 2nd order to trigger UNKNOWN timeout -> emits UPI_CIRCLE_HOOK alert
  await page.getByRole("link", { name: "Orders" }).click();
  await page.getByRole("button", { name: "Create order" }).first().click();
  const ref2 = `UNK-${crypto.randomUUID().slice(0, 8)}`;
  await page.getByLabel("Merchant reference").fill(ref2);
  await page.getByLabel("Amount (INR)").fill("500.00");
  await page.getByLabel("Description").fill("Timeout safety test");
  await page.getByRole("button", { name: "Create order" }).last().click();
  await page
    .getByRole("row")
    .filter({ hasText: ref2 })
    .getByRole("button", { name: "Checkout" })
    .click();
  await page.getByRole("link", { name: "Open hosted checkout" }).click();
  await page.getByLabel("Synthetic instrument").selectOption("lost_response");
  await page
    .getByRole("button", { name: /Pay ₹500.00 in simulation/ })
    .click();
  await expect(
    page.getByRole("heading", { name: "Awaiting definitive confirmation" }),
  ).toBeVisible();
  await expect(page.getByText(/Paytm UPI Circle hook/)).toBeVisible();
  await page.getByLabel("Summary language").selectOption("kn");
  await expect(page.getByText(/ಮತ್ತೆ ಕಳುಹಿಸಬೇಡಿ/)).toBeVisible();

  // Grant FINANCE role only to this fresh synthetic test user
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

  // Verify Statement 1 Net Yield selector & Audit Packet export
  await expect
    .poll(
      async () => {
        const r = await page.request.get("/api/v1/operations/intelligence");
        return r.ok() ? (await r.json()).length : 0;
      },
      { timeout: 25000 },
    )
    .toBeGreaterThan(0);
  await page.goto("/intelligence");
  await expect(
    page.getByRole("heading", { name: "Merchant segment & MDR yield defense" }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Travel & Ticketing" }).click();
  await expect(page.getByText(/Avg ticket ₹6,400.00/)).toBeVisible();

  const cases = await (
    await page.request.get("/api/v1/operations/intelligence")
  ).json();
  const packetRes = await page.request.get(
    `/api/v1/operations/intelligence/${cases[0].id}/packet`,
  );
  expect(packetRes.status()).toBe(200);
  const packet = await packetRes.json();
  expect(packet.schemaVersion).toBe("paysentinel.audit-packet.v1");
  expect(packet.synthetic).toBe(true);
  console.log(
    JSON.stringify({
      stage: "audit-packet",
      schemaVersion: packet.schemaVersion,
      score: packet.case.score,
      refundRatio: packet.case.refunds,
    }),
  );

  // --- STATEMENT 3: Weekly Shield + Guardian Alert + Credit Suppression + Pause -> SIP + Kannada briefing ---
  await page.getByRole("link", { name: "Weekly updates" }).click();
  await expect(
    page.getByRole("heading", { name: "Weekly updates" }),
  ).toBeVisible();
  await expect(page.getByText("Simulation only.", { exact: false })).toBeVisible();

  await page.getByRole("button", { name: "Load demo week" }).click();
  await expect(page.getByText(/Mobile recharge|Service renewal/).first()).toBeVisible();
  await page.getByText("Simulation details", { exact: true }).click();
  // Credit pillar MUST be suppressed because refund ratio (1000/2800 = 35.7%) >= 30%
  await expect(page.getByText(/CREDIT.*SUPPRESSED/)).toBeVisible();

  // Pause the idle ₹299 mandate -> Saved via pauses updates to ₹299.00 & Gold SIP READY
  await page
    .getByRole("button", { name: "Pause demo" })
    .first()
    .click();
  await expect(page.getByText(/₹299.00/).first()).toBeVisible();
  await expect(page.getByText(/INVESTMENTS.*READY/)).toBeVisible();

  // Generate Kannada weekly briefing via live qwen4-35b-a3b
  await page.getByLabel("Summary language").selectOption("kn");
  const briefWait = page.waitForResponse(
    (r) =>
      r.url().endsWith("/shield/weekly/briefing") &&
      r.request().method() === "POST",
    { timeout: 90000 },
  );
  const briefStart = Date.now();
  await page.getByRole("button", { name: "Generate summary" }).click();
  const briefRes = await briefWait;
  const briefBody = await briefRes.json();
  expect(briefRes.status(), JSON.stringify(briefBody)).toBe(200);
  expect(briefBody.summary).toMatch(/[\u0C80-\u0CFF]/);
  expect(briefBody.findings.length).toBeGreaterThan(0);
  console.log(
    JSON.stringify({
      stage: "shield-briefing-kn",
      elapsedMs: Date.now() - briefStart,
      summary: briefBody.summary,
    }),
  );

  // Confirm cached briefing survives reload
  await page.reload();
  await expect(page.getByText(briefBody.summary, { exact: true })).toBeVisible();
  await expect(page.getByText(/₹299.00/).first()).toBeVisible();
});

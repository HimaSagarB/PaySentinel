import { test, expect } from "@playwright/test";
import { mkdirSync } from "node:fs";

const capture = process.env.CAPTURE_PORTFOLIO === "1";

async function checkout(page: import("@playwright/test").Page) {
  const email = `e2e-${crypto.randomUUID()}@synthetic.test`;
  const reference = `E2E-${crypto.randomUUID()}`;
  await page.goto("/");
  await page.getByRole("button", { name: "Create an account" }).click();
  await page.getByLabel("Business name").fill("Synthetic E2E Merchant");
  await page.getByLabel("Email address").fill(email);
  await page.getByLabel("Password").fill("SyntheticOnlyPass123!");
  await page
    .getByRole("button", { name: "Create account and sign in" })
    .click();
  await expect(page.getByRole("heading", { name: "Overview" })).toBeVisible();
  const restricted = await page.request.get("/api/v1/operations/intelligence");
  expect(restricted.status()).toBe(403);
  await page.getByRole("link", { name: "Orders" }).click();
  await page.getByRole("button", { name: "Create order" }).first().click();
  await page.getByLabel("Merchant reference").fill(reference);
  await page.getByLabel("Amount (INR)").fill("1200.00");
  await page.getByLabel("Description").fill("Synthetic browser test");
  await page.getByRole("button", { name: "Create order" }).last().click();
  const row = page.getByRole("row").filter({ hasText: reference });
  await expect(row).toBeVisible();
  await row.getByRole("button", { name: "Checkout" }).click();
  await page.getByRole("link", { name: "Open hosted checkout" }).click();
  await expect(page.getByText(reference)).toBeVisible();
  const pay = page.getByRole("button", { name: /Pay ₹1,200.00 in simulation/ });
  return { pay, reference };
}

test("uncertain debit rejects advice and resolves once", async ({ page }) => {
  const { pay } = await checkout(page);
  await page.getByLabel("Synthetic instrument").selectOption("lost_response");
  const response = page.waitForResponse(
    (r) =>
      r.url().endsWith("/checkout/payments") && r.request().method() === "POST",
  );
  await pay.click();
  const payment = await (await response).json();
  expect(payment.state).toBe("UNKNOWN");
  const token = new URLSearchParams(new URL(page.url()).hash.slice(1)).get(
    "token",
  )!;
  const headers = { "X-Checkout-Token": token };
  const path = "/api/v1/checkout/payments/" + payment.id;
  expect(
    (await page.request.post(path + "/advice", { headers })).status(),
  ).toBe(409);
  const confirm = await page.request.post(path + "/recheck", { headers });
  expect((await confirm.json()).state).toBe("CAPTURED");
  const status = await (
    await page.request.get("/api/v1/checkout", { headers })
  ).json();
  expect(status.payments).toHaveLength(1);
  expect(status.payments[0].journalId).toBeTruthy();
});

test("merchant order, hosted checkout and ledger journey", async ({ page }) => {
  const { pay, reference } = await checkout(page);
  await page.getByLabel("Synthetic instrument").selectOption("decline");
  await pay.click();
  await expect(page.getByText(/RECOVERY AI/)).toBeVisible();
  // UI contract test with a labeled stub; backend provider integration is tested separately.
  const checkoutUrl = page.url();
  await page.route("**/checkout/payments/*/assistant", (route) =>
    route.fulfill({
      json: {
        model: "ui-test-stub",
        generatedAt: new Date().toISOString(),
        summary:
          "Check the recorded failed payment before selecting another method.",
        findings: [
          { text: "This is a synthetic estimate.", evidenceIds: ["advice"] },
        ],
        questions: [],
        recommendation: "EXPLAIN",
        evidence: [
          {
            id: "advice",
            kind: "HISTORICAL_SYNTHETIC_MODEL_ESTIMATE",
            data: { alternative: 0.72 },
          },
        ],
      },
    }),
  );
  await page.getByLabel("Your question").fill("Why card?");
  await page.getByRole("button", { name: "Ask AI", exact: true }).click();
  await expect(page.getByText("This is a synthetic estimate.")).toBeVisible();
  await page.getByText("Sources & verification details").click();
  await page.getByRole("button", { name: "advice", exact: true }).click();
  await expect(
    page.getByText(/HISTORICAL_SYNTHETIC_MODEL_ESTIMATE/),
  ).toBeVisible();
  expect(page.url()).toBe(checkoutUrl); // Source navigation must preserve the checkout token hash.
  await page.getByRole("button", { name: /without paying/ }).click();
  await page.getByLabel("Synthetic instrument").selectOption("success");
  await pay.click();
  await expect(
    page.getByRole("heading", { name: "Simulated payment captured" }),
  ).toBeVisible();
  await page.getByRole("link", { name: "Return to merchant payments" }).click();
  await expect(
    page
      .getByRole("row")
      .filter({ hasText: reference })
      .filter({ hasText: /captured/i }),
  ).toBeVisible();
  await page
    .getByRole("row")
    .filter({ hasText: reference })
    .filter({ hasText: /captured/i })
    .getByRole("button", { name: reference })
    .click();
  await expect(
    page.getByRole("heading", { name: "Transaction inspector" }),
  ).toBeVisible();
  await expect(
    page.getByRole("heading", { name: "Posted journals" }),
  ).toBeVisible();
  if (capture) {
    mkdirSync("../docs/images", { recursive: true });
    await page.waitForTimeout(2000);
    await page.getByRole("button", { name: "Close" }).click();
    await page
      .getByRole("row")
      .filter({ hasText: reference })
      .filter({ hasText: /captured/i })
      .getByRole("button", { name: reference })
      .click();
    await expect(
      page.getByRole("heading", { name: "Transaction inspector" }),
    ).toBeVisible();
    await page.screenshot({
      path: "../docs/images/payment-inspector.png",
      fullPage: true,
    });
  }
  await page.getByRole("link", { name: "Refunds" }).click();
  await page.getByLabel("Captured payment").selectOption({ index: 1 });
  await page.getByLabel("Refund amount (INR)").fill("500.00");
  await page.getByRole("button", { name: "Request synthetic refund" }).click();
  await expect(page.getByText("SUCCEEDED").first()).toBeVisible();
  await page.getByRole("link", { name: "Ledger" }).click();
  await expect(
    page.getByRole("heading", { name: /Ledger/i }).first(),
  ).toBeVisible();
  await page.getByRole("link", { name: "Payment insights" }).click();
  await expect(page.getByText("₹1,200.00").first()).toBeVisible();
  if (capture) {
    await page.getByRole("link", { name: "Overview" }).click();
    await expect(page.getByText("Successful payments")).toBeVisible();
    await page.screenshot({
      path: "../docs/images/merchant-overview.png",
      fullPage: true,
    });
  }
});

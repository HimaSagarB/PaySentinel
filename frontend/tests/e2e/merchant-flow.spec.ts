import { test, expect } from "@playwright/test";
import { mkdirSync } from "node:fs";

const capture = process.env.CAPTURE_PORTFOLIO === "1";

test("merchant order, hosted checkout and ledger journey", async ({ page }) => {
  const email = `e2e-${crypto.randomUUID()}@synthetic.test`;
  const reference = `E2E-${crypto.randomUUID()}`;
  await page.goto("/");
  await page.getByRole("button", { name: "Create an account" }).click();
  await page.getByLabel("Business name").fill("Synthetic E2E Merchant");
  await page.getByLabel("Email address").fill(email);
  await page.getByLabel("Password").fill("SyntheticOnlyPass123!");
  await page.getByRole("button", { name: "Create account and sign in" }).click();
  await expect(page.getByRole("heading", { name: "Overview" })).toBeVisible();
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
  await page.getByRole("button", { name: /Pay ₹1,200.00 in simulation/ }).click();
  await expect(page.getByRole("heading", { name: "Simulated payment captured" })).toBeVisible();
  await page.getByRole("link", { name: "Return to merchant payments" }).click();
  await expect(page.getByRole("row").filter({ hasText: reference })).toBeVisible();
  await page.getByRole("row").filter({ hasText: reference }).getByRole("button", { name: reference }).click();
  await expect(page.getByRole("heading", { name: "Transaction inspector" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Posted journals" })).toBeVisible();
  if (capture) {
    mkdirSync("../docs/images", { recursive: true });
    await page.waitForTimeout(2000);
    await page.getByRole("button", { name: "Close" }).click();
    await page.getByRole("row").filter({ hasText: reference }).getByRole("button", { name: reference }).click();
    await expect(page.getByRole("heading", { name: "Transaction inspector" })).toBeVisible();
    await page.screenshot({ path: "../docs/images/payment-inspector.png", fullPage: true });
  }
  await page.getByRole("link", { name: "Refunds" }).click();
  await page.getByLabel("Captured payment").selectOption({ index: 1 });
  await page.getByLabel("Refund amount (INR)").fill("100.00");
  await page.getByRole("button", { name: "Request synthetic refund" }).click();
  await expect(page.getByText("SUCCEEDED").first()).toBeVisible();
  await page.getByRole("link", { name: "Ledger" }).click();
  await expect(page.getByRole("heading", { name: /Ledger/i }).first()).toBeVisible();
  if (capture) {
    await page.getByRole("link", { name: "Overview" }).click();
    await expect(page.getByText("Successful payments")).toBeVisible();
    await page.screenshot({ path: "../docs/images/merchant-overview.png", fullPage: true });
  }
});

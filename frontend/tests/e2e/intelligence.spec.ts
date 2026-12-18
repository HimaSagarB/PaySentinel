import { test, expect } from "@playwright/test";

test("ranking, outage, unknown guard and paired outcomes", async ({ page }) => {
  await page.goto(process.env.OFFLINE_URL || "/demo");
  const click = (name: string) =>
    page.getByRole("button", { name, exact: true }).click();
  await click("Decline");
  await expect(page.getByText("Switch to card")).toBeVisible();
  await page.getByLabel("Simulate model outage").check();
  await expect(page.getByText(/Manual fallback/)).toBeVisible();
  await click("Reset");
  await click("Timeout");
  await click("Capture");
  await expect(page.getByText("Retry blocked")).toBeVisible();
  await click("Verify");
  await click("Capture");
  await expect(page.getByText(/Attempts 1/)).toBeVisible();
  await click("Policy comparison");
  await click("Run comparison");
  await expect(page.getByText(/percentage points/)).toBeVisible();
  await click("Network review");
  await page.getByLabel("Analyst note").fill("Inspect beneficiary and device.");
  await click("Escalate");
  await expect(page.getByRole("status")).toContainText("Inspect beneficiary");
});

import { test, expect } from "@playwright/test";

test("money home explains sample spending and forecasts listed bills", async ({ page }) => {
  await page.goto("/money-demo");
  await expect(page.getByRole("heading", { name: "Your money home" })).toBeVisible();
  await expect(page.getByText("Estimated balance after these bills", { exact: false })).toContainText("₹6,200");
  await page.getByText("Changes worth reviewing", { exact: false }).click();
  await expect(page.getByText("Categories at least ₹500", { exact: false })).toBeVisible();
  await page.getByRole("button", { name: "Privacy settings" }).click();
  await page.getByLabel("Demo available balance in ₹").fill("10000");
  await page.getByRole("button", { name: "Save balance" }).click();
  await page.getByRole("button", { name: "Money home", exact: true }).click();
  await expect(page.getByText("Estimated balance after these bills", { exact: false })).toContainText("₹7,700");
});

test("goals, family permissions and privacy persist locally", async ({ page }) => {
  await page.goto("/money-demo");
  await page.getByRole("button", { name: "Goals", exact: true }).click();
  await page.getByLabel("Goal name").fill("Emergency fund");
  await page.getByLabel("Target in ₹").fill("20000");
  await page.getByRole("button", { name: "Create goal" }).click();
  await page.getByLabel("Contribution to Emergency fund").fill("500");
  await page.getByRole("button", { name: "Add demo savings" }).last().click();
  await expect(page.getByText("₹500 of ₹20,000", { exact: false })).toBeVisible();

  await page.getByRole("button", { name: "Family circle" }).click();
  await page.getByRole("button", { name: "Enable demo circle" }).click();
  await page.getByRole("button", { name: "Invite demo member" }).click();
  await page.getByRole("button", { name: "Simulate member accepting invitation" }).click();
  await page.getByRole("button", { name: "Share bill" }).first().click();
  await page.getByText("Preview member view").click();
  await expect(page.getByText("Home internet · ₹900 · Open")).toBeVisible();
  await page.getByRole("button", { name: "Disable circle and revoke sharing" }).click();
  await expect(page.getByText("Visible to demo member")).toHaveCount(0);

  await page.getByRole("button", { name: "Privacy settings" }).click();
  await page.getByLabel("Enable spending insights").uncheck();
  await page.reload();
  await page.getByRole("button", { name: "Privacy settings" }).click();
  await expect(page.getByLabel("Enable spending insights")).not.toBeChecked();
  await expect(page.getByLabel("Allow optional external AI summaries of category totals and budget")).toBeDisabled();
});

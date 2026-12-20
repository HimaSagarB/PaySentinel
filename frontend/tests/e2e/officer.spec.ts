import { test, expect } from "@playwright/test";
test("synthetic FINANCE reviewer records a disposition", async ({ page }) => {
  const email = process.env.TEST_FINANCE_EMAIL;
  test.skip(
    !email,
    "Requires an isolated synthetic reviewer with one open case",
  );
  await page.goto("/");
  await page.getByLabel("Email address").fill(email!);
  await page.getByLabel("Password").fill("SyntheticOnlyPass123!");
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page.getByRole("link", { name: "Payment insights" }).click();
  await page
    .getByLabel("Review rationale")
    .fill("Confirm elevated refunds with operations");
  await page.getByRole("button", { name: "ESCALATED" }).click();
  await expect(page.getByText(/ESCALATED · PS-1/)).toBeVisible();
  await page.reload();
  await expect(
    page.getByText("Confirm elevated refunds with operations"),
  ).toBeVisible();
});

import { test, expect } from "@playwright/test";

test("finance AI draft sources, persistence and provider error are visible", async ({
  page,
}) => {
  let result: Record<string, unknown> = {};
  let fail = false;
  let decisions = 0;
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("/auth/me"))
      return route.fulfill({
        json: {
          userId: "reviewer",
          merchantId: "merchant",
          businessName: "Synthetic finance",
          email: "test@synthetic.test",
          roles: ["FINANCE"],
        },
      });
    if (path.endsWith("/auth/csrf"))
      return route.fulfill({
        json: { token: "test", headerName: "X-CSRF-TOKEN" },
      });
    if (path.endsWith("/overview/intelligence"))
      return route.fulfill({
        json: {
          advised: 1,
          recovered: 1,
          recovered_paise: 120000,
          model: "PS-1",
        },
      });
    if (path.endsWith("/operations/intelligence"))
      return route.fulfill({
        json: [
          {
            id: "case-1",
            score: 0.635,
            volume: 1,
            refunds: 0.417,
            payouts: 0,
            state: "OPEN",
            model: "PS-1",
          },
        ],
      });
    if (path.endsWith("/case-1/investigation")) {
      if (route.request().method() === "GET")
        return route.fulfill({ json: { configured: true, result } });
      if (fail)
        return route.fulfill({
          status: 503,
          json: { detail: "AI provider unavailable. Review manually." },
        });
      expect(route.request().postDataJSON().explanation).toBe(
        "Customer returned an accessory.",
      );
      result = {
        model: "ui-test-stub",
        generatedAt: new Date().toISOString(),
        summary: "A receipt is still needed.",
        findings: [
          {
            text: "A refund threshold triggered review.",
            evidenceIds: ["case"],
          },
        ],
        questions: ["Can you provide the receipt?"],
        recommendation: "REQUEST_INFORMATION",
        evidence: [
          { id: "case", kind: "PEAK_CASE_SNAPSHOT", data: { refunds: 0.417 } },
        ],
      };
      return route.fulfill({ json: result });
    }
    if (path.endsWith("/case-1")) decisions++;
    return route.fulfill({ json: {} });
  });
  await page.goto("/intelligence");
  await page
    .getByLabel("Merchant explanation (optional, unverified)")
    .fill("Customer returned an accessory.");
  await page.getByRole("button", { name: "Generate investigation" }).click();
  await expect(page.getByText("A receipt is still needed.")).toBeVisible();
  await page.getByText("Sources, follow-up questions & evidence").click();
  await page.getByRole("button", { name: "case", exact: true }).click();
  await expect(page.getByText("case · PEAK_CASE_SNAPSHOT")).toBeVisible();
  await page.reload();
  await expect(page.getByText("A receipt is still needed.")).toBeVisible();
  fail = true;
  await page.getByRole("button", { name: "Generate investigation" }).click();
  await expect(
    page.getByText("AI provider unavailable. Review manually."),
  ).toBeVisible();
  expect(decisions).toBe(0);
});

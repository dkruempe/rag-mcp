import { expect, test } from "@playwright/test";

const WIDTHS = [320, 375, 414, 768, 1024, 1280];
const ROUTES = [
  ["/admin", "overview"],
  ["/admin/jobs", "jobs"],
  ["/admin/sources", "sources"],
  ["/admin/sources/new", "source-new"],
  ["/admin/documents", "documents"],
  ["/admin/backups", "backups"],
  ["/admin/import", "import"],
  ["/admin/evals", "evals"],
  ["/admin/ranking", "ranking"],
  ["/admin/optimizer", "optimizer"],
  ["/admin/settings", "settings"],
] as const;

test("admin masks reflow without horizontal overflow", async ({ page }) => {
  test.setTimeout(180_000);
  await page.goto("/admin/login", { waitUntil: "load" });
  await page.getByLabel("Username").fill("admin");
  await page.getByLabel("Password").fill(process.env.E2E_ADMIN_PASSWORD ?? "e2e-admin-password");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/admin$/);

  for (const width of WIDTHS) {
    await page.setViewportSize({ width, height: 900 });
    for (const [path, name] of ROUTES) {
      await page.goto(path, { waitUntil: "load" });
      await page.locator("#main").waitFor();
      await page.waitForTimeout(250);
      const metrics = await page.evaluate(() => ({
        scrollWidth: document.documentElement.scrollWidth,
        clientWidth: document.documentElement.clientWidth,
      }));
      expect(metrics.scrollWidth, `${name} at ${width}px`).toBeLessThanOrEqual(
        metrics.clientWidth,
      );
      if (width < 860) {
        await expect(page.locator(".nav-toggle"), `${name} at ${width}px`).toBeVisible();
      }
    }
  }
});

test("admin navigation is collapsed on phones and can be opened", async ({ browser }) => {
  const context = await browser.newContext({ viewport: { width: 375, height: 812 } });
  const page = await context.newPage();
  await page.goto("/admin/login", { waitUntil: "load" });
  await page.getByLabel("Username").fill("admin");
  await page.getByLabel("Password").fill(process.env.E2E_ADMIN_PASSWORD ?? "e2e-admin-password");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/admin$/);
  await page.goto("/admin/jobs", { waitUntil: "load" });
  const toggle = page.getByRole("button", { name: "Show admin menu" });
  await expect(toggle).toBeVisible();
  await expect(page.getByRole("heading", { name: "Jobs" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Evaluation Lab" })).toBeHidden();
  await toggle.click();
  await expect(page.getByRole("link", { name: "Evaluation Lab" })).toBeVisible();
  await context.close();
});

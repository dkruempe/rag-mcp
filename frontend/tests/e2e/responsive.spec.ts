import { expect, test } from "@playwright/test";
import { mockDocuments, mockSearch } from "./fixtures";

const WIDTHS = [320, 375, 390, 414, 768, 1024, 1280, 1440];
const ROUTES = [
  ["/", "dashboard"],
  ["/search?q=db2start", "search"],
  ["/documents", "documents"],
  ["/status", "status"],
  ["/help", "help"],
  ["/does-not-exist", "not-found"],
] as const;

test("every public mask reflows without horizontal overflow", async ({ page }) => {
  await mockSearch(page);
  await mockDocuments(page);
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
      expect(
        metrics.scrollWidth,
        `${name} at ${width}px must not overflow (scroll=${metrics.scrollWidth})`,
      ).toBeLessThanOrEqual(metrics.clientWidth);

      const toggle = page.locator(".nav-toggle");
      const theme = page.locator(".icon-button");
      if (width < 860) {
        await expect(toggle, `${name} at ${width}px needs a reachable menu button`).toBeVisible();
      } else {
        await expect(toggle).toBeHidden();
      }
      const themeBox = await theme.boundingBox();
      expect(
        themeBox?.x ?? 0,
        `${name} at ${width}px keeps the theme control visible`,
      ).toBeGreaterThanOrEqual(0);
      expect((themeBox?.x ?? 0) + (themeBox?.width ?? 0)).toBeLessThanOrEqual(width + 1);
    }
  }
});

test("mobile menu opens, navigates and closes with Escape", async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 });
  await page.goto("/", { waitUntil: "networkidle" });
  const toggle = page.locator(".nav-toggle");
  await toggle.click();
  const nav = page.locator("#site-nav");
  await expect(nav).toBeVisible();
  await expect(nav.getByRole("link", { name: "Documents" })).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(nav).toBeHidden();
  await expect(toggle).toBeFocused();

  await toggle.click();
  await nav.getByRole("link", { name: "Documents" }).click();
  await expect(page).toHaveURL(/\/documents$/);
  await expect(nav).toBeHidden();
});

test("the mobile menu responds to a touch tap", async ({ browser }) => {
  const context = await browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
  });
  const page = await context.newPage();
  await page.goto("/", { waitUntil: "load" });
  await page.locator(".nav-toggle").tap();
  await expect(page.locator("#site-nav")).toBeVisible();
  await page.locator("#site-nav").getByRole("link", { name: "Search" }).tap();
  await expect(page).toHaveURL(/\/search$/);
  await context.close();
});

test("theme cycles through system, dark and light", async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 });
  await page.goto("/", { waitUntil: "networkidle" });
  const button = page.locator(".icon-button");
  await expect(button).toHaveAttribute("aria-label", /current: system/);
  await button.click();
  await expect(button).toHaveAttribute("aria-label", /current: dark/);
  await button.click();
  await expect(button).toHaveAttribute("aria-label", /current: light/);
  await button.click();
  await expect(button).toHaveAttribute("aria-label", /current: system/);
});

test("the skip link is the first focus target and navigation moves focus", async ({ page }) => {
  await page.goto("/search", { waitUntil: "networkidle" });
  await page.keyboard.press("Tab");
  await expect(page.locator(".skip-link")).toBeFocused();
  await page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "Status" })
    .click();
  await expect(page).toHaveURL(/\/status$/);
  await expect.poll(() => page.evaluate(() => document.activeElement?.id)).toBe("main");
});

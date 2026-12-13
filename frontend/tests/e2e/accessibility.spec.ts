import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { expect, test } from "@playwright/test";

interface AxeViolation {
  id: string;
  impact: string | null;
  help: string;
  nodes: Array<{ target: string[] }>;
}

interface AxeResults {
  violations: AxeViolation[];
}

declare global {
  interface Window {
    axe: {
      run(
        context: Document,
        options: { runOnly: { type: "tag"; values: string[] } },
      ): Promise<AxeResults>;
    };
  }
}

const require = createRequire(import.meta.url);
const axePath = require.resolve("axe-core/axe.min.js");
const axeSource = readFileSync(axePath, "utf8");

for (const path of ["/", "/search", "/documents", "/status", "/help", "/admin/login"] as const) {
  test(`${path} has no WCAG 2.2 AA axe violations`, async ({ page }) => {
    await page.route("**/__axe.min.js", (route) =>
      route.fulfill({ status: 200, contentType: "application/javascript", body: axeSource }),
    );
    await page.goto(path);
    await page.addScriptTag({ url: "/__axe.min.js" });
    const results = await page.evaluate(() =>
      window.axe.run(document, {
        runOnly: { type: "tag", values: ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"] },
      }),
    );
    expect(
      results.violations,
      results.violations
        .map((violation) => `${violation.id} (${violation.impact}): ${violation.help}`)
        .join("\n"),
    ).toEqual([]);
  });
}

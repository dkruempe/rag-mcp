import { expect, test } from "@playwright/test";
import type { Page } from "@playwright/test";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const PHRASE = "orion-vector-42";

let fixtureDir = "";

test.beforeAll(() => {
  fixtureDir = mkdtempSync(join(tmpdir(), "kb-e2e-docs-"));
  writeFileSync(
    join(fixtureDir, "guide.md"),
    `# E2E Guide\n\n## Quick start\n\nThe unique phrase is "${PHRASE}". It proves that the React reader receives the ingested Markdown source.\n`,
    "utf8",
  );
});

test.afterAll(() => {
  if (fixtureDir) {
    rmSync(fixtureDir, { recursive: true, force: true });
  }
});

async function login(page: Page) {
  await page.goto("/admin/login");
  await page.getByLabel("Username").fill("admin");
  await page.getByLabel("Password").fill("e2e-admin-password");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/admin$/);
}

async function mutate<T>(page: Page, path: string, body: unknown): Promise<T> {
  return page.evaluate(
    async ({ path, body }) => {
      const csrf = (await (await fetch("/api/csrf")).json()) as {
        token: string;
        headerName: string;
      };
      const response = await fetch(path, {
        method: "POST",
        credentials: "same-origin",
        headers: {
          "Content-Type": "application/json",
          Accept: "application/json",
          [csrf.headerName]: csrf.token,
        },
        body: JSON.stringify(body),
      });
      if (!response.ok) {
        throw new Error(`${response.status}: ${await response.text()}`);
      }
      return (await response.json()) as T;
    },
    { path, body },
  );
}

test("admin can create a source, ingest it, search and read the document", async ({
  page,
}, testInfo) => {
  await login(page);

  const source = await mutate<{ id: number; name: string }>(page, "/api/admin/sources", {
    id: null,
    kind: "DOC_DIR",
    name: `e2e-source-${Date.now()}`,
    baseUri: fixtureDir,
    licenseTag: "TEST",
    product: "e2e",
    version: "1",
    lang: "en",
    recursive: true,
    configJson: "{}",
    enabled: true,
  });
  expect(source.id).toBeGreaterThan(0);

  const job = await mutate<{ id: string }>(page, `/api/admin/sources/${source.id}/ingest`, {
    fullRescan: false,
  });
  await expect
    .poll(
      async () =>
        page.evaluate(async (id) => {
          const response = await fetch(`/api/admin/jobs/${id}`);
          return ((await response.json()) as { status: string }).status;
        }, job.id),
      { timeout: 120_000, intervals: [1_000] },
    )
    .toBe("COMPLETED");

  await page.goto(`/search?q=${PHRASE}&mode=keyword`);
  await expect(page.getByRole("heading", { name: "Search the knowledge base" })).toBeVisible();
  await expect(page.getByText(PHRASE).first()).toBeVisible();
  await page.getByRole("link", { name: "Open document" }).first().click();
  await expect(page.getByRole("heading", { name: "E2E Guide", exact: true })).toBeVisible();
  await expect(page.getByText(PHRASE).first()).toBeVisible();

  await page.getByRole("link", { name: "Original source" }).click();
  await expect(page.getByRole("heading", { name: "E2E Guide", exact: true })).toBeVisible();
  await expect(page.getByText(PHRASE).first()).toBeVisible();
  await page.screenshot({ path: testInfo.outputPath("source-viewer.png"), fullPage: true });
});

test("admin pages render and CSRF blocks a mutation without a token", async ({ page }) => {
  await login(page);

  for (const [path, heading] of [
    ["/admin/backups", "Backups"],
    ["/admin/import", "Import"],
    ["/admin/evals", "Evaluation Lab"],
    ["/admin/settings", "Settings"],
  ] as const) {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1 })).toContainText(heading);
  }

  const status = await page.evaluate(async () => {
    const response = await fetch("/api/admin/sources", {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json", Accept: "application/json" },
      body: JSON.stringify({
        id: null,
        kind: "DOC_DIR",
        name: "csrf-should-fail",
        baseUri: "/tmp",
        licenseTag: "TEST",
        product: "",
        version: "",
        lang: "en",
        recursive: true,
        configJson: "{}",
        enabled: true,
      }),
    });
    return response.status;
  });
  expect(status).toBe(403);
});

test("admin creates a source through the React form", async ({ page }) => {
  await login(page);
  await page.goto("/admin/sources/new");
  const name = `ui-source-${Date.now()}`;
  await page.getByLabel("Kind").selectOption("DOC_DIR");
  await page.getByLabel("Name", { exact: true }).fill(name);
  await page.getByLabel("Base URI / path").fill(fixtureDir);
  await page.getByLabel("License tag").fill("TEST");
  await page.getByRole("button", { name: "Save source" }).click();
  await expect(page.getByRole("heading", { name: `Edit ${name}` })).toBeVisible();
});

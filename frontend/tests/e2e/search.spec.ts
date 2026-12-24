import { expect, test } from "@playwright/test";
import { mockDocuments, searchPayload } from "./fixtures";

test("URL filters populate the form and survive Apply", async ({ page }) => {
  await page.route("**/api/search*", (route) => {
    void route.fulfill({ json: searchPayload(0) });
  });
  await page.goto("/search?q=db2start&product=db2-luw", { waitUntil: "networkidle" });
  await expect(
    page.getByRole("heading", { name: "The knowledge base can answer this" }),
  ).toBeVisible();
  await expect(page.locator('select[name="product"]')).toHaveValue("db2-luw");
  await page.getByRole("button", { name: "Apply filters" }).click();
  await expect(page).toHaveURL(/product=db2-luw/);
  await expect(page.locator('select[name="product"]')).toHaveValue("db2-luw");
});

test("URL filters canonicalize default and empty parameters on load", async ({ page }) => {
  await page.route("**/api/search*", (route) => {
    void route.fulfill({ json: searchPayload(0) });
  });
  await page.goto("/search?q=%20db2start%20&mode=auto&product=&top_k=8&page=1&unexpected=1", {
    waitUntil: "networkidle",
  });
  await expect(page).toHaveURL(/\/search\?q=db2start$/);
  await expect(page.locator('select[name="mode"]')).toHaveValue("auto");
});

test("search results page through all matches", async ({ page }) => {
  await page.route("**/api/search*", (route) => {
    const url = new URL(route.request().url());
    const offset = Number(url.searchParams.get("offset") ?? 0);
    void route.fulfill({ json: searchPayload(offset, { total: 22 }) });
  });
  await page.goto("/search?q=db2start&top_k=2", { waitUntil: "networkidle" });
  await expect(page.locator(".rank-chip").first()).toHaveText("chunk 1000");
  await expect(page.getByText(/Page 1 of 11/)).toBeVisible();
  await page.getByRole("button", { name: "Next", exact: true }).click();
  await expect(page).toHaveURL(/page=2/);
  await expect(page.locator(".rank-chip").first()).toHaveText("chunk 1002");
  await page.goBack();
  await expect(page.locator(".rank-chip").first()).toHaveText("chunk 1000");
});

test("a refusal never shows a confidence percentage", async ({ page }) => {
  await page.route("**/api/search*", (route) => {
    const payload = searchPayload(0, { answerable: false });
    void route.fulfill({ json: payload });
  });
  await page.goto("/search?q=db2start", { waitUntil: "networkidle" });
  const banner = page.locator(".answerability");
  await expect(banner.getByRole("heading")).toHaveText(
    "Relevant passages found, but no reliable answer",
  );
  await expect(banner).not.toContainText("%");
  await expect(page.getByText("Weak matches below")).toBeVisible();
});

test("a generic SQL statement is reported as too general", async ({ page }) => {
  await page.route("**/api/search*", (route) => {
    const payload = searchPayload(0);
    payload.result = {
      ...payload.result!,
      query: "SELECT * FROM table",
      answerable: false,
      confidence: 0,
      coverageV1: 0,
      answerabilityReason: "query_too_generic",
      answerabilityStatus: "query_too_generic",
    };
    void route.fulfill({ json: payload });
  });
  await page.goto("/search?q=SELECT%20*%20FROM%20table", { waitUntil: "networkidle" });
  await expect(page.getByRole("heading", { name: "The question is too general" })).toBeVisible();
  await expect(page.locator(".answerability")).not.toContainText("%");
});

test("an invalid operator query is explained instead of reported as a server error", async ({
  page,
}) => {
  await page.route("**/api/search*", (route) => {
    void route.fulfill({
      status: 400,
      json: {
        error: "invalid_query",
        message:
          "The search query is not valid. Remove a lone AND/OR/NOT operator or an unbalanced quote and try again.",
      },
    });
  });
  await page.goto("/search?q=AND%20OR%20NOT", { waitUntil: "networkidle" });
  await expect(page.getByText("Invalid search query")).toBeVisible();
  await expect(page.getByText(/KB_HOME\/logs/)).toHaveCount(0);
});

test("partial evidence uses its own heading and callout", async ({ page }) => {
  await page.route("**/api/search*", (route) => {
    const payload = searchPayload(0, { answerable: false });
    if (!payload.result) {
      throw new Error("search fixture result is missing");
    }
    payload.result = {
      ...payload.result,
      answerabilityStatus: "partial_evidence",
      answerabilityReason: "multi_product_partial",
    };
    void route.fulfill({ json: payload });
  });
  await page.goto("/search?q=db2start%20and%20cics", { waitUntil: "networkidle" });
  await expect(page.locator(".answerability").getByRole("heading")).toHaveText("Partial evidence");
  await expect(page.getByText("Partial evidence below")).toBeVisible();
  await expect(page.getByText("Weak matches below")).toHaveCount(0);
});

test("search transparency shows deep fallback and scope reason", async ({ page }) => {
  await page.route("**/api/search*", (route) => {
    const payload = searchPayload(0);
    if (!payload.result) {
      throw new Error("search fixture result is missing");
    }
    payload.result = {
      ...payload.result,
      mode: "hybrid",
      passageReranked: false,
      effectiveProduct: "db2-luw",
      effectiveVersion: "11.5",
      scopeStrategy: "evidence_product",
      scopeReason: "product_evidence_clear_margin",
    };
    void route.fulfill({ json: payload });
  });
  await page.goto("/search?q=db2start&mode=deep", { waitUntil: "networkidle" });
  await expect(page.getByText(/Deep requested — fell back to hybrid/)).toBeVisible();
  await expect(page.locator(".tech-details").first()).toContainText(
    "Corpus term evidence clearly favored one product.",
  );
  await expect(page.locator(".tech-details").first()).toContainText(
    "product_evidence_clear_margin",
  );
});

test("documents are searchable by title with active and stored counts", async ({ page }) => {
  await mockDocuments(page);
  await page.goto("/documents?q=command", { waitUntil: "networkidle" });
  await expect(page.getByLabel("Search titles")).toHaveValue("command");
  await expect(page.getByText(/30 active documents of 35 stored/)).toBeVisible();
  await expect(page.locator("table.data-table tbody tr")).toHaveCount(25);
});

test("an out-of-range document page is diagnosed as such", async ({ page }) => {
  await mockDocuments(page);
  await page.goto("/documents?page=999", { waitUntil: "networkidle" });
  await expect(page.getByText(/Page 999 does not exist/)).toBeVisible();
  await expect(page.getByText("No active documents")).toHaveCount(0);
});

test("search defaults to automatic mode and shows the effective scope", async ({ page }) => {
  let requestedUrl = "";
  await page.route("**/api/search*", (route) => {
    requestedUrl = route.request().url();
    const payload = searchPayload(0);
    payload.result = {
      ...payload.result!,
      mode: "keyword",
      effectiveProduct: "db2-luw",
      effectiveVersion: "11.5",
      scopeStrategy: "named_product",
      scopeReason: "single_product_named",
    };
    void route.fulfill({ json: payload });
  });
  await page.goto("/search?q=db2start", { waitUntil: "networkidle" });
  expect(requestedUrl).toContain("mode=auto");
  await expect(page.locator('select[name="mode"]')).toHaveValue("auto");
  await expect(page.getByTestId("scope-context")).toContainText(
    "Automatically scoped to db2-luw 11.5",
  );
  await expect(page.getByTestId("scope-note")).toContainText("db2-luw");
});

test("an explicit product filter is shown as explicit scope", async ({ page }) => {
  await page.route("**/api/search*", (route) => {
    const payload = searchPayload(0);
    payload.result = {
      ...payload.result!,
      effectiveProduct: "cics",
      effectiveVersion: "6.1",
      scopeStrategy: "explicit",
      scopeReason: "explicit_product",
    };
    void route.fulfill({ json: payload });
  });
  await page.goto("/search?q=cics&product=cics", { waitUntil: "networkidle" });
  await expect(page.getByTestId("scope-context")).toContainText(
    "Explicit product filter: cics 6.1",
  );
});

import { expect, test } from "@playwright/test";
import { pdfOutlinePayload, statusPayload } from "./fixtures";

test("status renders nested objects and empty values without [object Object]", async ({ page }) => {
  await page.route("**/api/status", (route) => {
    void route.fulfill({ json: statusPayload() });
  });
  await page.goto("/status", { waitUntil: "networkidle" });
  const main = page.locator("main");
  await expect(main).not.toContainText("[object Object]");
  await expect(main).toContainText("chunks_by_kind");
  await expect(main).toContainText("prose");
  await expect(main).toContainText("900");
  await expect(main).toContainText("Yes");

  await page.getByLabel("Filter details").fill("lucene");
  await expect(main.locator(".key-value-row")).toHaveCount(1);
  await expect(main).toContainText("lucene_segments");
});

test("the PDF viewer uses the source bookmarks and the page slider", async ({ page }) => {
  await page.route("**/api/documents/1/pdf/outline", (route) => {
    void route.fulfill({ json: pdfOutlinePayload() });
  });
  await page.route("**/api/documents/1/pdf", (route) => {
    void route.fulfill({ json: { available: true, pageCount: 500 } });
  });
  await page.route("**/api/documents/1/pdf/page/**", (route) => {
    void route.fulfill({ status: 404, body: "" });
  });
  await page.goto("/document/1/pdf/view", { waitUntil: "networkidle" });
  const chapters = page.locator(".pdf-chapter-field select");
  await expect(chapters).toBeVisible();
  await expect(chapters.locator("option")).toHaveCount(4);
  await chapters.selectOption("24");
  await expect(page).toHaveURL(/page=24/);
  await expect(page.getByText(/Page 24 of 500/)).toBeVisible();
  await expect(page.locator("#pdf-page-slider")).toBeVisible();
});

test("the document reader shows PDF bookmarks and keeps figures collapsed", async ({ page }) => {
  await page.route("**/api/documents/1/pdf/outline", (route) => {
    void route.fulfill({ json: pdfOutlinePayload() });
  });
  await page.route("**/api/documents/1", (route) => {
    void route.fulfill({
      json: {
        document: {
          id: 1,
          sourceId: 1,
          externalId: "doc-1",
          uri: "file:///corpus/doc-1.pdf",
          title: "Fixture PDF",
          product: "db2-luw",
          productVersion: "11.5",
          lang: "en",
          mime: "application/pdf",
          licenseTag: "IBM_COPYRIGHT",
          contentHash: "abc",
          etag: null,
          lastModified: null,
          rawPath: "aa/abc",
          rev: 1,
          status: "ACTIVE",
          fetchedAt: null,
          updatedAt: null,
        },
        outline: [],
        sections: [
          {
            section: {
              id: 1,
              docId: 1,
              parentId: null,
              ordinal: 1,
              level: 1,
              headingPath: "Fixture PDF > Chapter",
              anchor: "outline-1",
              pageFrom: 1,
              pageTo: 2,
            },
            chunks: [
              {
                id: 11,
                docId: 1,
                sectionId: 1,
                ordinal: 1,
                text: "The db2start command starts the DB2 subsystem.",
                tokenCount: 12,
                chunkHash: "h",
                kind: "prose",
                lineStart: 1,
                lineEnd: 1,
                pageFrom: 1,
                pageTo: 1,
                sourceLineStart: null,
                sourceLineEnd: null,
                presentation: null,
              },
            ],
          },
        ],
        selectedSection: 1,
        maxTokens: 2000,
        selectedChunkId: null,
        standaloneChunk: null,
        assets: Array.from({ length: 30 }, (_, i) => ({
          docId: 1,
          logicalPath: `pdf/diagram/page-${i + 1}/1.png`,
          blobPath: `blob/${i}`,
          mime: "image/png",
          size: 100,
          description: `Diagram ${i + 1}`,
        })),
        pdf: { available: true, pageCount: 500 },
        source: { available: false, lineCount: null },
      },
    });
  });
  await page.goto("/document/1", { waitUntil: "networkidle" });
  await expect(page.getByRole("heading", { name: "PDF bookmarks" })).toBeVisible();
  await expect(page.locator(".bookmark-list li")).toHaveCount(3);
  const figures = page.locator("details.figures-card");
  expect(await figures.evaluate((element) => (element as HTMLDetailsElement).open)).toBe(false);
  await expect(figures.locator("figure").first()).toBeHidden();
  await figures.locator("summary").click();
  await expect(figures.locator("figure")).toHaveCount(24);
  await expect(figures.locator("figure").first()).toBeVisible();
  await page.getByRole("button", { name: /Show 6 more figures/ }).click();
  await expect(figures.locator("figure")).toHaveCount(30);
});

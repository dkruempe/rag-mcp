import { beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { LiveRegionProvider } from "../../src/app/LiveRegion";
import { DocumentPage } from "../../src/features/document-viewer/DocumentPage";
import { fetchDocument, fetchPdfOutline } from "../../src/api/public";
import type { DocumentData, DocumentRecord, SectionDetail } from "../../src/types/api";

vi.mock("../../src/api/public", () => ({
  fetchDocument: vi.fn(),
  fetchPdfOutline: vi.fn(),
}));

beforeAll(() => {
  Element.prototype.scrollIntoView = vi.fn();
});

function documentRecord(): DocumentRecord {
  return {
    id: 5,
    sourceId: 1,
    externalId: "doc-5",
    uri: "file:///corpus/doc5.pdf",
    title: "Db2 reference",
    product: "db2-luw",
    productVersion: "11.5",
    lang: "en",
    mime: "application/pdf",
    licenseTag: "IBM_COPYRIGHT",
    contentHash: "hash",
    etag: "",
    lastModified: "",
    rawPath: "raw/ab/hash",
    rev: 1,
    status: "ACTIVE",
    fetchedAt: null,
    updatedAt: null,
  };
}

function sectionsWithFocus(): SectionDetail[] {
  return [
    {
      section: {
        id: 10,
        docId: 5,
        parentId: null,
        ordinal: 1,
        level: 1,
        headingPath: "Chapter 1",
        anchor: "chapter-1",
        pageFrom: 7,
        pageTo: 8,
      },
      chunks: [
        {
          id: 77,
          docId: 5,
          sectionId: 10,
          ordinal: 1,
          text: "Cited chunk text",
          tokenCount: 12,
          chunkHash: "chunk-hash",
          kind: "prose",
          lineStart: 20,
          lineEnd: 29,
          pageFrom: 7,
          pageTo: null,
          sourceLineStart: 30,
          sourceLineEnd: 40,
          presentation: null,
        },
      ],
    },
  ];
}

function documentData(overrides: Partial<DocumentData> = {}): DocumentData {
  return {
    document: documentRecord(),
    outline: sectionsWithFocus(),
    sections: sectionsWithFocus(),
    selectedSection: 1,
    maxTokens: 2000,
    selectedChunkId: null,
    standaloneChunk: null,
    assets: [],
    pdf: { available: true, pageCount: 10 },
    source: { available: true, lineCount: 100 },
    focusFound: true,
    requestedFocus: null,
    ...overrides,
  };
}

function renderDocument(path: string, state?: unknown) {
  const [beforeHash, hashPart] = path.split("#");
  const [pathname, queryPart] = beforeHash.split("?");
  return render(
    <LiveRegionProvider>
      <MemoryRouter
        initialEntries={[
          {
            pathname,
            search: queryPart ? `?${queryPart}` : "",
            hash: hashPart ? `#${hashPart}` : "",
            state,
          },
        ]}
      >
        <Routes>
          <Route path="/document/:docId" element={<DocumentPage />} />
        </Routes>
      </MemoryRouter>
    </LiveRegionProvider>,
  );
}

describe("DocumentPage", () => {
  beforeEach(() => {
    vi.mocked(fetchDocument).mockReset();
    vi.mocked(fetchPdfOutline).mockReset();
    vi.mocked(fetchPdfOutline).mockResolvedValue({
      available: true,
      pageCount: 10,
      entries: [],
    });
  });

  it("maps a #Lx-Ly hash to lines focus and reports an unresolved citation", async () => {
    vi.mocked(fetchDocument).mockResolvedValue(
      documentData({
        selectedChunkId: null,
        focusFound: false,
        requestedFocus: "lines:10-20",
      }),
    );

    renderDocument("/document/5#L10-L20");

    expect(await screen.findByText("Cited passage not found")).toBeInTheDocument();
    expect(fetchDocument).toHaveBeenCalledWith(
      "5",
      expect.objectContaining({ lines: "10-20" }),
      expect.anything(),
    );
    expect(
      screen.getByText(/The requested lines:10-20 could not be located in this document/),
    ).toBeInTheDocument();
  });

  it("focuses a resolved chunk and carries page and source context into links", async () => {
    const focused = documentData({ selectedChunkId: 77, focusFound: true });
    focused.assets = [
      {
        docId: 5,
        logicalPath: "pdf/diagram/page-3/0.png",
        blobPath: "blob",
        mime: "image/png",
        size: 100,
        description: null,
      },
    ];
    vi.mocked(fetchDocument).mockResolvedValue(focused);

    renderDocument("/document/5?chunk=77");

    const pdfLink = await screen.findByRole("link", { name: "Open PDF viewer" });
    expect(pdfLink).toHaveAttribute("href", "/document/5/pdf/view?page=7");
    expect(screen.getByRole("link", { name: "Original source" })).toHaveAttribute(
      "href",
      "/document/5/source?highlight=L30-L40",
    );
    expect(screen.getByRole("link", { name: "Search" })).toHaveAttribute("href", "/search");
    expect(screen.getByRole("img", { name: "Figure on page 3" })).toBeInTheDocument();
    await waitFor(() => expect(document.activeElement?.id).toBe("chunk-77"));
  });

  it("labels the return link as Back to search when navigation state is present", async () => {
    vi.mocked(fetchDocument).mockResolvedValue(documentData());

    renderDocument("/document/5", { fromSearch: "/search?q=db2" });

    const back = await screen.findByRole("link", { name: "Back to search" });
    expect(back).toHaveAttribute("href", "/search?q=db2");
  });
});

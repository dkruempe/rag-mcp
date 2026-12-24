import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom";
import { LiveRegionProvider } from "../../src/app/LiveRegion";
import { SearchPage } from "../../src/features/search/SearchPage";
import { fetchSearch } from "../../src/api/public";
import { ApiError } from "../../src/api/client";
import type { SearchData, SearchHit, SearchResult } from "../../src/types/api";

vi.mock("../../src/api/public", () => ({
  fetchSearch: vi.fn(),
}));

function testHit(overrides: Partial<SearchHit> = {}): SearchHit {
  return {
    chunkId: 1000,
    docId: 1,
    title: "IBM Db2 V11.5: Command Reference",
    uri: "file:///corpus/db2-command-reference.pdf",
    product: "db2-luw",
    productVersion: "11.5",
    sourceKind: "PDF_DIR",
    licenseTag: "IBM_COPYRIGHT",
    lang: "en",
    headingPath: "Chapter 7. System commands > db2start - Start Db2",
    score: 2.1,
    snippet: "The db2start command starts the DB2 subsystem.",
    lineStart: 100,
    lineEnd: 110,
    pageFrom: 20,
    pageTo: null,
    keywordRank: 1,
    vectorRank: 1,
    chunkKind: "prose",
    sectionOrdinal: 1,
    rawScore: 2.1,
    scoreBoost: 1,
    sourceLineStart: null,
    sourceLineEnd: null,
    tableRank: null,
    ...overrides,
  };
}

function testResult(overrides: Partial<SearchResult> = {}): SearchResult {
  const hits = overrides.hits ?? [testHit()];
  const answerable = overrides.answerable ?? true;
  return {
    query: "db2start",
    expandedQuery: "db2start",
    hits,
    totalMatches: hits.length,
    returned: hits.length,
    truncated: false,
    offset: 0,
    mode: "hybrid",
    retrievedAt: "2026-12-17T00:00:00Z",
    candidateMatches: 3,
    confidence: answerable ? 0.62 : 0.21,
    answerable,
    answerabilityReason: answerable ? "confident" : "low_coverage",
    answerabilityMethod: "term_coverage_strict",
    passageReranked: false,
    coverageV1: answerable ? 0.62 : 0.21,
    confidenceBasis: "term_coverage_v1",
    answerabilityStatus: answerable ? "answerable" : "insufficient_evidence",
    effectiveProduct: null,
    effectiveVersion: null,
    scopeStrategy: "unscoped",
    scopeReason: null,
    calibrationDegraded: false,
    ...overrides,
  };
}

function searchData(result: SearchResult): SearchData {
  return {
    result,
    options: {
      products: [
        { value: "db2-luw", label: "DB2 LUW" },
        { value: "cics", label: "CICS" },
      ],
      languages: [{ value: "en", label: "English" }],
      licenseTags: [{ value: "IBM_COPYRIGHT", label: "IBM copyright" }],
    },
    presentations: {},
    diagrams: {},
  };
}

function renderSearchPage(entry = "/search?q=db2start") {
  return render(
    <LiveRegionProvider>
      <MemoryRouter initialEntries={[entry]}>
        <Routes>
          <Route path="/search" element={<SearchPage />} />
        </Routes>
      </MemoryRouter>
    </LiveRegionProvider>,
  );
}

function LocationProbe() {
  const location = useLocation();
  return <output data-testid="location-search">{location.search}</output>;
}

function renderSearchPageWithLocation(entry: string) {
  return render(
    <LiveRegionProvider>
      <MemoryRouter initialEntries={[entry]}>
        <Routes>
          <Route
            path="/search"
            element={
              <>
                <LocationProbe />
                <SearchPage />
              </>
            }
          />
        </Routes>
      </MemoryRouter>
    </LiveRegionProvider>,
  );
}

describe("SearchPage", () => {
  beforeEach(() => {
    vi.mocked(fetchSearch).mockReset();
  });

  it("renders coherent copy for a legacy no_match + low_coverage payload", async () => {
    vi.mocked(fetchSearch).mockResolvedValue(
      searchData(
        testResult({
          answerable: false,
          answerabilityStatus: "no_match",
          answerabilityReason: "low_coverage",
        }),
      ),
    );

    renderSearchPage();

    await screen.findByRole("heading", {
      name: "Relevant passages found, but no reliable answer",
    });
    expect(
      screen.getByText(/Passages were found, but they cover too little of the question/),
    ).toBeInTheDocument();
    expect(screen.queryByText(/No matching evidence found/)).not.toBeInTheDocument();
  });

  it("renders partial evidence with its own heading, reason and callout", async () => {
    vi.mocked(fetchSearch).mockResolvedValue(
      searchData(
        testResult({
          answerable: false,
          answerabilityStatus: "partial_evidence",
          answerabilityReason: "multi_product_partial",
        }),
      ),
    );

    renderSearchPage();

    const heading = await screen.findByRole("heading", { name: "Partial evidence" });
    // Scope to the visible answerability section: the live region repeats the
    // same reason text for screen readers.
    const answerability = heading.closest("section");
    expect(answerability).not.toBeNull();
    expect(
      within(answerability!).getByText(/Some products in the question have answerable evidence/),
    ).toBeInTheDocument();
    expect(screen.getByText("Partial evidence below")).toBeInTheDocument();
    expect(screen.queryByText("Weak matches below")).not.toBeInTheDocument();
  });

  it.each([
    [
      "calibrated_probability",
      "calibrated answerability probability",
      /Probability from the calibrated answerability model/,
    ],
    [
      "identifier_anchor",
      "exact identifier match",
      /exact identifier that the top passage contains/,
    ],
  ])("describes %s confidence truthfully", async (basis, label, explanation) => {
    vi.mocked(fetchSearch).mockResolvedValue(
      searchData(
        testResult({
          confidenceBasis: basis,
          confidence: 0.8,
          coverageV1: 0.5,
        }),
      ),
    );

    renderSearchPage();

    expect(await screen.findByText(label)).toBeInTheDocument();
    expect(screen.getByTitle(explanation)).toBeInTheDocument();
    expect(screen.queryByText(/evidence coverage, term coverage/i)).not.toBeInTheDocument();
  });

  it("shows scopeReason and the expanded query in Query transparency", async () => {
    vi.mocked(fetchSearch).mockResolvedValue(
      searchData(
        testResult({
          effectiveProduct: "db2-luw",
          effectiveVersion: "11.5",
          scopeStrategy: "evidence_product",
          scopeReason: "product_evidence_clear_margin",
        }),
      ),
    );

    renderSearchPage();

    expect(
      await screen.findByText("Corpus term evidence clearly favored one product."),
    ).toBeInTheDocument();
    expect(screen.getByText("product_evidence_clear_margin")).toBeInTheDocument();
    expect(screen.getByText("Expanded query")).toBeInTheDocument();
    expect(screen.queryByText("Search form")).not.toBeInTheDocument();
  });

  it("labels a deep request that fell back to hybrid without passage rerank", async () => {
    vi.mocked(fetchSearch).mockResolvedValue(
      searchData(testResult({ mode: "hybrid", passageReranked: false })),
    );

    renderSearchPage("/search?q=db2start&mode=deep");

    expect(
      await screen.findByText(
        /Deep requested — fell back to hybrid \(passage rerank unavailable\)/,
      ),
    ).toBeInTheDocument();
  });

  it("uses accurate unscoped wording", async () => {
    vi.mocked(fetchSearch).mockResolvedValue(searchData(testResult()));

    renderSearchPage();

    await screen.findAllByText("All products — no product filter applied");
    expect(screen.queryByText(/document type filter/i)).not.toBeInTheDocument();
  });

  it("shows an explicit note when calibrated answerability fell back", async () => {
    vi.mocked(fetchSearch).mockResolvedValue(searchData(testResult({ calibrationDegraded: true })));

    renderSearchPage();

    expect(await screen.findByText("Calibrated answerability fallback active")).toBeInTheDocument();
  });

  it("includes the effective scope in the live announcement", async () => {
    vi.mocked(fetchSearch).mockResolvedValue(
      searchData(
        testResult({
          effectiveProduct: "db2-luw",
          effectiveVersion: "11.5",
          scopeStrategy: "named_product",
          scopeReason: "single_product_named",
        }),
      ),
    );

    const { container } = renderSearchPage();
    const live = container.querySelector('[role="status"][aria-atomic="true"]');

    await waitFor(() =>
      expect(live?.textContent ?? "").toContain("Automatically scoped to db2-luw 11.5"),
    );
    expect(live?.textContent ?? "").toContain("Scope:");
  });

  it("announces a general search error once through the alert state", async () => {
    vi.mocked(fetchSearch).mockRejectedValue(
      new ApiError(500, "server_error", "Search service unavailable"),
    );

    const { container } = renderSearchPage();

    expect(await screen.findByRole("alert")).toHaveTextContent("Search service unavailable");
    expect(screen.getAllByText("Search service unavailable")).toHaveLength(1);
    const live = container.querySelector('[role="status"][aria-atomic="true"]');
    expect(live?.textContent ?? "").not.toContain("Search service unavailable");
  });

  it("canonicalizes default and empty query parameters on load", async () => {
    vi.mocked(fetchSearch).mockResolvedValue(searchData(testResult()));

    renderSearchPageWithLocation(
      "/search?q=%20db2start%20&mode=auto&product=&lang=&top_k=8&page=1&unexpected=1",
    );

    await waitFor(() =>
      expect(screen.getByTestId("location-search")).toHaveTextContent("?q=db2start"),
    );
    expect(fetchSearch).toHaveBeenCalledTimes(1);
    expect(fetchSearch).toHaveBeenCalledWith(
      expect.objectContaining({ q: "db2start", mode: "auto", topK: 8, offset: 0 }),
      expect.anything(),
    );
  });

  it("keeps explicit non-default parameters in canonical order", async () => {
    vi.mocked(fetchSearch).mockResolvedValue(searchData(testResult()));

    renderSearchPageWithLocation(
      "/search?top_k=12&product=db2-luw&q=lock%20table&mode=hybrid&lang=en&license_tag=MIT&page=2",
    );

    await waitFor(() =>
      expect(screen.getByTestId("location-search")).toHaveTextContent(
        "?q=lock+table&mode=hybrid&product=db2-luw&lang=en&license_tag=MIT&top_k=12&page=2",
      ),
    );
    expect(fetchSearch).toHaveBeenCalledWith(
      expect.objectContaining({
        q: "lock table",
        mode: "hybrid",
        product: "db2-luw",
        lang: "en",
        licenseTag: "MIT",
        topK: 12,
        offset: 12,
      }),
      expect.anything(),
    );
  });

  it("drops invalid mode, top_k and page values instead of sending them", async () => {
    vi.mocked(fetchSearch).mockResolvedValue(searchData(testResult()));

    renderSearchPageWithLocation("/search?q=db2start&mode=bogus&top_k=99&page=abc");

    await waitFor(() =>
      expect(screen.getByTestId("location-search")).toHaveTextContent("?q=db2start"),
    );
    expect(fetchSearch).toHaveBeenCalledWith(
      expect.objectContaining({ mode: "auto", topK: 8, offset: 0 }),
      expect.anything(),
    );
  });

  it("announces an invalid query once through the live region", async () => {
    vi.mocked(fetchSearch).mockRejectedValue(
      new ApiError(400, "invalid_query", "The search query is not valid."),
    );

    const { container } = renderSearchPage("/search?q=AND%20OR");

    expect(await screen.findByText("Invalid search query")).toBeInTheDocument();
    const live = container.querySelector('[role="status"][aria-atomic="true"]');
    await waitFor(() =>
      expect(live?.textContent ?? "").toContain("Search failed. The search query is not valid."),
    );
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });
});

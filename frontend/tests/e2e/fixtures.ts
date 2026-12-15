import type { Page } from "@playwright/test";
import type {
  DocumentsData,
  PdfOutlineData,
  SearchData,
  SearchHit,
  StatusData,
} from "../../src/types/api";

export function hit(index: number): SearchHit {
  return {
    chunkId: 1000 + index,
    docId: 1,
    title: "IBM Db2 V11.5: Command Reference",
    uri: "file:///corpus/db2-command-reference.pdf",
    product: "db2-luw",
    productVersion: "11.5",
    sourceKind: "PDF_DIR",
    licenseTag: "IBM_COPYRIGHT",
    lang: "en",
    headingPath: "Chapter 7. System commands > db2start - Start Db2",
    score: 2.1 - index / 100,
    snippet: `The db2start command starts the DB2 subsystem. Fixture passage ${index}.`,
    lineStart: 100 + index * 10,
    lineEnd: 109 + index * 10,
    pageFrom: 20 + index,
    pageTo: null,
    keywordRank: index + 1,
    vectorRank: index + 1,
    chunkKind: "prose",
    sectionOrdinal: 1,
    rawScore: 2.1,
    scoreBoost: 1,
    sourceLineStart: null,
    sourceLineEnd: null,
    tableRank: null,
  };
}

export function searchPayload(
  offset: number,
  options: { answerable?: boolean; total?: number; hits?: SearchHit[] } = {},
): SearchData {
  const total = options.total ?? 22;
  const hits =
    options.hits ?? Array.from({ length: Math.min(8, total) }, (_, i) => hit(offset + i));
  const answerable = options.answerable ?? true;
  return {
    result: {
      query: "db2start",
      expandedQuery: "db2start",
      hits,
      totalMatches: total,
      returned: hits.length,
      truncated: offset + hits.length < total,
      offset,
      mode: "hybrid",
      retrievedAt: "2026-12-13T20:00:00Z",
      candidateMatches: 98,
      confidence: answerable ? 0.62 : 0.21,
      answerable,
      answerabilityReason: answerable ? "confident" : "low_coverage",
      answerabilityMethod: "term_coverage_strict",
      passageReranked: false,
      coverageV1: answerable ? 0.62 : 0.21,
      confidenceBasis: "term_coverage_v1",
      answerabilityStatus: answerable ? "answerable" : "insufficient_evidence",
    },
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

export function documentsPayload(
  page: number,
  options: { query?: string; sort?: string; total?: number } = {},
): DocumentsData {
  const total = options.total ?? 30;
  const pageSize = 25;
  const pages = Math.max(1, Math.ceil(total / pageSize));
  const documents =
    page > pages
      ? []
      : Array.from({ length: Math.min(pageSize, total - (page - 1) * pageSize) }, (_, i) => {
          const id = (page - 1) * pageSize + i + 1;
          return {
            id,
            title: i === 0 ? "IBM Db2 V11.5: Command Reference" : `Fixture document ${id}`,
            uri: `file:///corpus/document-${id}.pdf`,
            product: "db2-luw",
            productVersion: "11.5",
            lang: "en",
            status: "ACTIVE",
            chunks: i === 1 ? 0 : 120,
            source: "ibm-db2",
          };
        });
  return {
    documents,
    total,
    storedTotal: total + 5,
    page,
    pageSize,
    options: {
      products: [{ value: "db2-luw", label: "DB2 LUW" }],
      languages: [{ value: "en", label: "English" }],
      licenseTags: [{ value: "IBM_COPYRIGHT", label: "IBM copyright" }],
    },
    sources: [],
    product: null,
    lang: null,
    source: null,
    query: options.query ?? null,
    sort: options.sort ?? null,
  };
}

export function pdfOutlinePayload(): PdfOutlineData {
  return {
    available: true,
    pageCount: 500,
    entries: [
      { level: 1, title: "Contents", page: 7 },
      { level: 1, title: "Chapter 1. Command line processor", page: 19 },
      { level: 2, title: "db2 - CLP invocation", page: 24 },
    ],
  };
}

export function statusPayload(): StatusData {
  return {
    status: {
      status: "READY",
      reasons: [],
      nextStep: "No action required; Derby and Lucene are consistent.",
      details: {
        build_dirty: false,
        chunks_by_kind: { prose: 900, code: 100 },
        empty_value: "",
        scheduler_last_started_at: "2026-12-13T18:59:42.804125742Z",
        lucene_segments: 10,
        nested: { list: [1, 2], flag: true },
      },
    },
    stats: null,
    statsError: null,
    capturedAt: "2026-12-13T20:00:00Z",
    stale: false,
  };
}

export async function mockSearch(page: Page): Promise<void> {
  await page.route("**/api/search*", (route) => {
    const url = new URL(route.request().url());
    const offset = Number(url.searchParams.get("offset") ?? 0);
    void route.fulfill({ json: searchPayload(offset) });
  });
}

export async function mockDocuments(page: Page): Promise<void> {
  await page.route("**/api/documents?*", (route) => {
    const url = new URL(route.request().url());
    const pageNumber = Number(url.searchParams.get("page") ?? 1);
    void route.fulfill({
      json: documentsPayload(pageNumber, {
        query: url.searchParams.get("q") ?? undefined,
        sort: url.searchParams.get("sort") ?? undefined,
      }),
    });
  });
}

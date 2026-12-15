import { useEffect, useMemo, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { fetchSearch } from "../../api/public";
import type { SearchHit, SearchResult } from "../../types/api";
import { useApi } from "../../hooks/useApi";
import { useAnnounce } from "../../app/LiveRegion";
import { citation, documentReaderUrl, formatNumber, formatPercent } from "../../utils/format";
import { Callout, Card, EmptyState, ErrorState, LoadingState } from "../../components/ui";
import { ChunkBody } from "../../components/tables/ChunkBody";
import { CopyButton } from "../../components/feedback/CopyButton";
import { PageHeader } from "../../components/layout/PageHeader";
import { Pagination } from "../../components/navigation/Pagination";

const MODES = ["hybrid", "keyword", "vector", "deep"] as const;

const MODE_LABELS: Record<string, string> = {
  hybrid: "Hybrid (BM25 + vector)",
  keyword: "Keyword (BM25)",
  vector: "Vector (kNN)",
  deep: "Deep (hybrid + passage rerank)",
};

const REASON_TEXT: Record<string, string> = {
  no_match: "No passage in the corpus matched the question.",
  low_coverage:
    "Passages were found, but they cover too little of the question to support a reliable answer.",
  identifier_absent:
    "The retrieved passages do not contain the identifier, command or code your question names.",
  entity_absent:
    "The retrieved passages do not contain the specific technical entity your question names.",
  product_mismatch:
    "The best match belongs to a different product than the one your question names.",
  query_too_generic:
    "The question consists only of generic syntax words. Add the product, command or error code you mean.",
  offset_exhausted: "This page is past the last reachable match. Lower the page number.",
};

interface SearchForm {
  q: string;
  mode: string;
  product: string;
  lang: string;
  license: string;
  topK: string;
}

function formFrom(params: URLSearchParams): SearchForm {
  const mode = params.get("mode") ?? "hybrid";
  return {
    q: params.get("q") ?? "",
    mode: (MODES as readonly string[]).includes(mode) ? mode : "hybrid",
    product: params.get("product") ?? "",
    lang: params.get("lang") ?? "",
    license: params.get("license_tag") ?? "",
    topK: params.get("top_k") ?? "8",
  };
}

function topKFrom(raw: string): number | null {
  const value = Number(raw);
  return Number.isInteger(value) && value >= 1 && value <= 20 ? value : null;
}

function statusOf(result: SearchResult): string {
  if (result.answerabilityStatus) {
    return result.answerabilityStatus;
  }
  if (result.hits.length === 0) {
    return result.totalMatches === 0 ? "no_match" : "offset_exhausted";
  }
  return result.answerable ? "answerable" : "insufficient_evidence";
}

function reasonText(result: SearchResult): string {
  return (
    REASON_TEXT[result.answerabilityReason] ??
    "The retrieved passages do not support a reliable answer."
  );
}

function confidenceBasisLabel(result: SearchResult): string {
  switch (result.confidenceBasis) {
    case "idf_coverage":
      return "IDF-weighted evidence coverage";
    case "identifier_anchor":
      return "exact identifier match";
    case "calibrated_probability":
      return "calibrated probability";
    default:
      return "term coverage";
  }
}

function modeLabel(requested: string, result: SearchResult): string {
  return MODE_LABELS[requested] ?? MODE_LABELS[result.mode] ?? requested;
}

export function SearchPage() {
  const [params, setParams] = useSearchParams();
  const values = useMemo(() => formFrom(params), [params]);
  const requestedTopK = topKFrom(values.topK);
  const pageSize = requestedTopK ?? 8;
  const requestedPage = Math.max(1, Number(params.get("page") ?? 1) || 1);
  const offset = (requestedPage - 1) * pageSize;
  const key = `search:${params.toString()}`;
  const search = useApi(key, (signal) =>
    fetchSearch(
      {
        q: values.q,
        mode: values.mode,
        product: values.product,
        lang: values.lang,
        licenseTag: values.license,
        topK: pageSize,
        offset,
      },
      signal,
    ),
  );
  const [form, setForm] = useState<SearchForm>(values);
  const [formError, setFormError] = useState<string | null>(null);
  const announce = useAnnounce();

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- URL is the source of truth
    setForm(values);
    setFormError(null);
  }, [values]);

  const data = search.data;
  const result = data?.result ?? null;
  const status = result ? statusOf(result) : null;

  useEffect(() => {
    if (search.error) {
      announce(`Search failed. ${search.error}`);
      return;
    }
    if (!result) {
      return;
    }
    if (result.answerable) {
      announce(
        `${formatNumber(result.totalMatches)} matches. The knowledge base can answer this question.`,
      );
    } else if (result.hits.length === 0) {
      announce(`No matches. ${reasonText(result)}`);
    } else {
      announce(
        `${formatNumber(result.totalMatches)} matches, but no reliable answer. ${reasonText(result)}`,
      );
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- announce only on a new result
  }, [result, search.error]);

  function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const q = form.q.trim();
    if (!q) {
      setFormError("Enter a question before searching.");
      return;
    }
    const topK = topKFrom(form.topK);
    if (topK == null) {
      setFormError("Results must be a whole number between 1 and 20.");
      return;
    }
    setFormError(null);
    const next = new URLSearchParams();
    next.set("q", q);
    if (form.mode !== "hybrid") {
      next.set("mode", form.mode);
    }
    if (form.product) {
      next.set("product", form.product);
    }
    if (form.lang) {
      next.set("lang", form.lang);
    }
    if (form.license) {
      next.set("license_tag", form.license);
    }
    if (topK !== 8) {
      next.set("top_k", String(topK));
    }
    setParams(next);
  }

  function goToPage(page: number) {
    const next = new URLSearchParams(params);
    if (page > 1) {
      next.set("page", String(page));
    } else {
      next.delete("page");
    }
    setParams(next);
  }

  function resetFilters() {
    const next = new URLSearchParams();
    if (form.q.trim()) {
      next.set("q", form.q.trim());
    }
    setParams(next);
  }

  const optionList = (kind: "products" | "languages" | "licenseTags") => data?.options[kind] ?? [];

  const unknownProduct =
    values.product &&
    data &&
    !data.options.products.some((option) => option.value === values.product);

  const grouped = useMemo(() => {
    const map = new Map<number, { title: string; hits: SearchHit[] }>();
    for (const hit of result?.hits ?? []) {
      const entry = map.get(hit.docId) ?? { title: hit.title, hits: [] };
      entry.hits.push(hit);
      map.set(hit.docId, entry);
    }
    return Array.from(map.entries());
  }, [result]);

  const pagedTotal = result ? Math.min(result.totalMatches, 200) : 0;
  const pages = Math.max(1, Math.ceil(pagedTotal / pageSize));
  const currentPage = Math.min(requestedPage, pages);

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Search"
        title="Search the knowledge base"
        lead="Find cited passages across every indexed document. English questions rank best; filters are optional."
      />

      <form className="search-form" role="search" onSubmit={submit}>
        <div className="search-bar">
          <label className="visually-hidden" htmlFor="search-q">
            Query
          </label>
          <input
            id="search-q"
            className="search-input"
            type="search"
            name="q"
            value={form.q}
            onChange={(event) => setForm((current) => ({ ...current, q: event.target.value }))}
            placeholder="e.g. How do I start a DB2 subsystem?"
            required
          />
          <button className="button primary" type="submit">
            Search
          </button>
        </div>
        <p className="field-hint">
          English questions rank best. German questions are expanded with a technical glossary; the
          expansion is shown under Query transparency after the search.
        </p>
        <div className="filter-toolbar">
          <label className="field">
            <span className="field-label">Product</span>
            <select
              className="control"
              name="product"
              value={form.product}
              onChange={(event) =>
                setForm((current) => ({ ...current, product: event.target.value }))
              }
            >
              <option value="">Any product</option>
              {optionList("products").map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
              {unknownProduct && (
                <option value={values.product}>Unknown product: {values.product}</option>
              )}
            </select>
          </label>
          <label className="field">
            <span className="field-label">Language</span>
            <select
              className="control"
              name="lang"
              value={form.lang}
              onChange={(event) => setForm((current) => ({ ...current, lang: event.target.value }))}
            >
              <option value="">Any language</option>
              {optionList("languages").map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span className="field-label">License</span>
            <select
              className="control"
              name="license_tag"
              value={form.license}
              onChange={(event) =>
                setForm((current) => ({ ...current, license: event.target.value }))
              }
            >
              <option value="">Any license</option>
              {optionList("licenseTags").map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span className="field-label">Mode</span>
            <select
              className="control"
              name="mode"
              value={form.mode}
              onChange={(event) => setForm((current) => ({ ...current, mode: event.target.value }))}
            >
              <option value="hybrid">Hybrid (recommended)</option>
              <option value="keyword">Keyword</option>
              <option value="vector">Vector</option>
              <option value="deep">Deep</option>
            </select>
          </label>
          <label className="field">
            <span className="field-label">Results</span>
            <input
              className={`control${formError && topKFrom(form.topK) == null ? " control-invalid" : ""}`}
              type="number"
              name="top_k"
              min={1}
              max={20}
              value={form.topK}
              aria-invalid={formError != null && topKFrom(form.topK) == null}
              aria-describedby="search-form-error"
              onChange={(event) => setForm((current) => ({ ...current, topK: event.target.value }))}
            />
          </label>
          <div className="filter-toolbar-actions">
            <button className="button secondary" type="submit">
              Apply filters
            </button>
            <button className="button-link" type="button" onClick={resetFilters}>
              Reset filters
            </button>
          </div>
        </div>
        {formError && (
          <p className="field-error" id="search-form-error" role="alert">
            {formError}
          </p>
        )}
        {unknownProduct && (
          <p className="filter-warning" role="status">
            The URL names product <code>{values.product}</code>, which is not in the filter list.
            The filter is kept so the request matches the address; clear it to search all products.
          </p>
        )}
      </form>

      {search.loading && <LoadingState label="Searching the index…" />}

      {search.error && !search.loading && search.errorCode === "invalid_query" ? (
        <Callout tone="warning" title="Invalid search query">
          <p>{search.error}</p>
          <p className="field-hint">
            Use ordinary words instead of Boolean operators such as <code>AND</code>,{" "}
            <code>OR</code> or <code>NOT</code>. Operators are not needed for natural-language
            questions.
          </p>
          <Link className="button secondary" to="/search">
            Start a new search
          </Link>
        </Callout>
      ) : (
        search.error &&
        !search.loading && (
          <ErrorState
            title="Search failed"
            action={
              <button className="button secondary" type="button" onClick={search.reload}>
                Retry
              </button>
            }
          >
            {search.error}
          </ErrorState>
        )
      )}

      {!search.loading && !search.error && result && (
        <>
          <section
            className={`answerability ${result.answerable ? "answerability-yes" : "answerability-no"}`}
            aria-label="Answerability"
            data-status={status}
          >
            <span className="answerability-icon" aria-hidden="true">
              {result.answerable ? "✓" : status === "query_too_generic" ? "i" : "?"}
            </span>
            <div className="answerability-body">
              <p className="eyebrow">Answerability</p>
              <h2>
                {result.answerable
                  ? "The knowledge base can answer this"
                  : status === "no_match"
                    ? "No matching evidence found"
                    : status === "query_too_generic"
                      ? "The question is too general"
                      : status === "offset_exhausted"
                        ? "No more matches on this page"
                        : "Relevant passages found, but no reliable answer"}
              </h2>
              <p className="answerability-meta">
                {result.answerable ? (
                  <>
                    Confidence {formatPercent(result.confidence)} ·{" "}
                    <span title="Share of your question's content terms that the retrieved evidence contains. This is evidence coverage, not a probability that a generated answer would be correct.">
                      evidence coverage, {confidenceBasisLabel(result)}
                    </span>{" "}
                    · {formatNumber(result.candidateMatches)} candidate passages
                  </>
                ) : (
                  <>Why: {reasonText(result)}</>
                )}
              </p>
              {result.answerable && (
                <p className="answerability-note">
                  Confidence describes the evidence, not a generated answer. Read the cited passages
                  before relying on them.
                </p>
              )}
            </div>
          </section>

          <Card
            title="Query transparency"
            description={`${modeLabel(values.mode, result)} · ${formatNumber(result.returned)} returned of ${formatNumber(result.totalMatches)} matches`}
          >
            <div className="form-grid">
              <p>
                <strong>Original question</strong>
                <br />
                <code>{result.query}</code>
              </p>
              <p>
                <strong>Search form</strong>
                <br />
                <code>{result.expandedQuery}</code>
              </p>
              <p>
                <strong>Evidence coverage</strong>
                <br />
                {formatPercent(result.coverageV1)} ({confidenceBasisLabel(result)})
              </p>
              <p>
                <strong>Passage rerank</strong>
                <br />
                {result.passageReranked ? "reordered" : "not reordered"}
              </p>
            </div>
            <details className="tech-details">
              <summary>Technical details</summary>
              <dl className="tech-list">
                <div>
                  <dt>Candidates before the per-document cap</dt>
                  <dd>{formatNumber(result.candidateMatches)}</dd>
                </div>
                <div>
                  <dt>Answerability method</dt>
                  <dd>
                    <code>{result.answerabilityMethod}</code>
                  </dd>
                </div>
                <div>
                  <dt>Answerability status</dt>
                  <dd>
                    <code>{status}</code>
                  </dd>
                </div>
                <div>
                  <dt>Truncated</dt>
                  <dd>{result.truncated ? "yes" : "no"}</dd>
                </div>
              </dl>
            </details>
          </Card>

          {status === "offset_exhausted" && result.hits.length === 0 && (
            <Callout tone="info" title="You are past the last match">
              The query has {formatNumber(result.totalMatches)} matches, but page {requestedPage} is
              empty. Use the paging controls to go back.
            </Callout>
          )}

          {!result.answerable && result.hits.length > 0 && (
            <Callout tone="warning" title="Weak matches below">
              These passages were retrieved, but the answerability check does not consider them
              reliable evidence for the question. Check them against the original source before
              using them.
            </Callout>
          )}

          {grouped.length === 0
            ? status !== "offset_exhausted" && (
                <EmptyState title={`No matches for “${result.query}”`}>
                  Try broader wording, another product, or keyword mode.{" "}
                  <Link to="/documents">Browse all documents</Link>.
                </EmptyState>
              )
            : grouped.map(([docId, group]) => (
                <article className="result-doc" key={docId}>
                  <div className="result-doc-header">
                    <div>
                      <p className="eyebrow">Document {docId}</p>
                      <h2>{group.title}</h2>
                    </div>
                    <div className="result-doc-actions">
                      <Link className="button secondary" to={documentReaderUrl(docId)}>
                        Open document
                      </Link>
                    </div>
                  </div>
                  {group.hits.map((hit) => (
                    <article
                      className={`result-hit${result.answerable ? "" : " is-weak"}`}
                      key={hit.chunkId}
                    >
                      <div className="hit-meta">
                        <span className="rank-chip">chunk {hit.chunkId}</span>
                        {hit.headingPath && <span>{hit.headingPath}</span>}
                        <span className="mono">
                          L{hit.lineStart}–L{hit.lineEnd}
                        </span>
                        {hit.pageFrom && (
                          <span>
                            page {hit.pageFrom}
                            {hit.pageTo && hit.pageTo !== hit.pageFrom ? `–${hit.pageTo}` : ""}
                          </span>
                        )}
                        <span>{hit.chunkKind}</span>
                      </div>
                      <ChunkBody
                        html={data?.presentations[String(hit.chunkId)] ?? null}
                        text={hit.snippet}
                      />
                      <div className="cluster">
                        <Link
                          className="button ghost"
                          to={documentReaderUrl(docId, {
                            chunk: hit.chunkId,
                            lines: `L${hit.lineStart}-L${hit.lineEnd}`,
                          })}
                        >
                          Open cited passage
                        </Link>
                        <CopyButton text={citation(hit)} />
                        {hit.pageFrom != null && (
                          <a
                            className="button ghost"
                            href={`/document/${docId}/pdf/view?page=${hit.pageFrom}`}
                            target="_blank"
                            rel="noopener"
                          >
                            Open PDF page {hit.pageFrom}
                          </a>
                        )}
                        {hit.sourceLineStart != null && (
                          <a
                            className="button ghost"
                            href={`/document/${docId}/source?line=${hit.sourceLineStart}#L${hit.sourceLineStart}`}
                            target="_blank"
                            rel="noopener"
                          >
                            Open source at line {hit.sourceLineStart}
                          </a>
                        )}
                      </div>
                      <details className="tech-details">
                        <summary>Ranking details</summary>
                        <dl className="tech-list">
                          <div>
                            <dt>BM25 rank</dt>
                            <dd>{hit.keywordRank ?? "–"}</dd>
                          </div>
                          <div>
                            <dt>Vector rank</dt>
                            <dd>{hit.vectorRank ?? "–"}</dd>
                          </div>
                          <div>
                            <dt>Fusion score</dt>
                            <dd>{hit.score.toFixed(3)}</dd>
                          </div>
                          <div>
                            <dt>Section ordinal</dt>
                            <dd>{hit.sectionOrdinal ?? "–"}</dd>
                          </div>
                        </dl>
                      </details>
                    </article>
                  ))}
                </article>
              ))}

          {pagedTotal > pageSize && (
            <Pagination
              page={currentPage}
              pageSize={pageSize}
              total={pagedTotal}
              unit="matches"
              onPage={goToPage}
            />
          )}
          {result.totalMatches > 200 && (
            <p className="field-hint">
              Paging is limited to the first 200 of {formatNumber(result.totalMatches)} matches.
              Narrow the filters or add terms to reach the rest.
            </p>
          )}
        </>
      )}

      {!search.loading && !search.error && !values.q && (
        <Callout tone="info" title="Start with a question">
          Enter a normal question. Use <code>keyword</code> mode when the embedding model is
          unavailable, or <code>deep</code> when precision matters more than latency.
        </Callout>
      )}
    </div>
  );
}

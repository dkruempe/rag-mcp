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

const MODES = ["auto", "hybrid", "keyword", "vector", "deep"] as const;

const MODE_LABELS: Record<string, string> = {
  auto: "Automatic",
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
  conflicting_evidence:
    "The retrieved passages disagree about the value for the same product and version scope. Compare the cited passages before choosing an answer.",
  multi_product_partial:
    "Some products in the question have answerable evidence, but at least one product is missing or incomplete. Check each product separately before relying on the result.",
  multi_product_insufficient:
    "The question names several products, but none of them has reliable evidence yet. Narrow the question or search one product explicitly.",
};

const SCOPE_REASON_TEXT: Record<string, string> = {
  explicit_product: "An explicit product filter was applied.",
  single_product_named: "The question names exactly one product.",
  multiple_products_named: "The question names several products.",
  no_product_named: "The question names no single product, so no automatic scope was applied.",
  auto_scope_disabled: "Automatic product scoping is disabled in the configuration.",
  product_evidence_disabled:
    "Statistical product-evidence scoping is disabled in the configuration.",
  product_evidence_clear_margin: "Corpus term evidence clearly favored one product.",
  auto_scoped_no_hits_fallback:
    "The automatically scoped product had no hits, so retrieval fell back to all products.",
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
  const mode = params.get("mode") ?? "auto";
  return {
    q: params.get("q") ?? "",
    mode: (MODES as readonly string[]).includes(mode) ? mode : "auto",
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

function pageFrom(raw: string | null): number {
  const value = Number(raw ?? "1");
  return Number.isInteger(value) && value >= 1 ? value : 1;
}

/**
 * Canonical query string: default values (auto mode, top_k 8, page 1) and
 * empty filters are omitted, q is trimmed, and invalid values are dropped so
 * the page falls back to defaults without rewriting the URL on every render.
 */
function canonicalSearchParams(params: URLSearchParams): URLSearchParams {
  const next = new URLSearchParams();
  const q = (params.get("q") ?? "").trim();
  if (q) {
    next.set("q", q);
  }
  const mode = params.get("mode") ?? "auto";
  if (mode !== "auto" && (MODES as readonly string[]).includes(mode)) {
    next.set("mode", mode);
  }
  for (const key of ["product", "lang", "license_tag"]) {
    const value = (params.get(key) ?? "").trim();
    if (value) {
      next.set(key, value);
    }
  }
  const topK = topKFrom(params.get("top_k") ?? "8");
  if (topK != null && topK !== 8) {
    next.set("top_k", String(topK));
  }
  const page = pageFrom(params.get("page"));
  if (page > 1) {
    next.set("page", String(page));
  }
  return next;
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

function reasonTextFor(reason: string): string {
  return REASON_TEXT[reason] ?? "The retrieved passages do not support a reliable answer.";
}

/**
 * Keeps legacy payloads coherent: an older backend paired status `no_match`
 * with reason `low_coverage`. Mirrors the backend mapping (low_coverage is
 * insufficient_evidence) and only falls back to no_match for an empty result.
 */
function resolveAnswerability(
  result: SearchResult,
  status: string,
): { status: string; reason: string } {
  if (status === "no_match" && result.answerabilityReason === "low_coverage") {
    if (result.hits.length > 0) {
      return { status: "insufficient_evidence", reason: result.answerabilityReason };
    }
    return { status: "no_match", reason: "no_match" };
  }
  return { status, reason: result.answerabilityReason };
}

function answerabilityHeading(canAnswer: boolean, status: string | null): string {
  if (canAnswer) {
    return "The knowledge base can answer this";
  }
  switch (status) {
    case "no_match":
      return "No matching evidence found";
    case "partial_evidence":
      return "Partial evidence";
    case "conflicting_evidence":
      return "Conflicting evidence found";
    case "query_too_generic":
      return "The question is too general";
    case "offset_exhausted":
      return "No more matches on this page";
    default:
      return "Relevant passages found, but no reliable answer";
  }
}

function confidenceBasisLabel(result: SearchResult): string {
  switch (result.confidenceBasis) {
    case "idf_coverage":
      return "IDF-weighted evidence coverage";
    case "identifier_anchor":
      return "exact identifier match";
    case "calibrated_probability":
      return "calibrated answerability probability";
    default:
      return "question-term coverage";
  }
}

function confidenceExplanation(result: SearchResult): string {
  switch (result.confidenceBasis) {
    case "idf_coverage":
      return "Share of the question's content terms in the retrieved evidence, weighted so rarer terms count more. It describes the evidence, not the probability that a generated answer would be correct.";
    case "identifier_anchor":
      return "The question names an exact identifier that the top passage contains, which anchors the verdict. It describes the evidence, not the probability that a generated answer would be correct.";
    case "calibrated_probability":
      return "Probability from the calibrated answerability model that the evidence supports an answer. It estimates evidence support, not the correctness of a generated answer.";
    default:
      return "Share of the question's content terms that the retrieved evidence contains. It describes the evidence, not the probability that a generated answer would be correct.";
  }
}

function modeLabel(requested: string, result: SearchResult): string {
  if (requested === "auto") {
    return `Automatic (resolved: ${MODE_LABELS[result.mode] ?? result.mode})`;
  }
  if (requested === "deep" && result.mode === "hybrid" && !result.passageReranked) {
    return "Deep requested — fell back to hybrid (passage rerank unavailable)";
  }
  return MODE_LABELS[requested] ?? MODE_LABELS[result.mode] ?? requested;
}

function scopeReasonText(result: SearchResult): string {
  const raw = result.scopeReason;
  if (!raw) {
    return "Not reported";
  }
  return SCOPE_REASON_TEXT[raw] ?? raw;
}

function scopeSummary(result: SearchResult): string {
  const product = result.effectiveProduct;
  const version = result.effectiveVersion ? ` ${result.effectiveVersion}` : "";
  if (product) {
    switch (result.scopeStrategy) {
      case "explicit":
        return `Explicit product filter: ${product}${version}`;
      case "named_product":
        return `Automatically scoped to ${product}${version}, because the question names it`;
      case "evidence_product":
        return `Automatically scoped to ${product}${version} from corpus term evidence`;
      case "multi_scope":
        return `Multi-product evidence across the products named in the question (effective: ${product}${version})`;
      default:
        return `Applied product scope: ${product}${version}`;
    }
  }
  if (result.scopeStrategy === "multi_scope") {
    return "Multi-product evidence across the products named in the question";
  }
  if (result.scopeStrategy === "fallback_unscoped") {
    return "The automatically selected product had no matches; searched all products";
  }
  return "All products — no product filter applied";
}

function evidenceCallout(status: string | null): { title: string; body: string } {
  switch (status) {
    case "partial_evidence":
      return {
        title: "Partial evidence below",
        body: "Some of these passages support part of the question, but the evidence is incomplete. Treat the result as partial and check the missing product or sub-question against the original source.",
      };
    case "conflicting_evidence":
      return {
        title: "Conflicting evidence below",
        body: "The retrieved passages disagree about a value in the same product and version scope. Compare them against the original source before choosing an answer.",
      };
    default:
      return {
        title: "Weak matches below",
        body: "These passages were retrieved, but the answerability check does not consider them reliable evidence for the question. Check them against the original source before using them.",
      };
  }
}

export function SearchPage() {
  const [params, setParams] = useSearchParams();
  const canonical = useMemo(() => canonicalSearchParams(params), [params]);
  const values = useMemo(() => formFrom(canonical), [canonical]);
  const requestedTopK = topKFrom(values.topK);
  const pageSize = requestedTopK ?? 8;
  const requestedPage = pageFrom(canonical.get("page"));
  const offset = (requestedPage - 1) * pageSize;
  const key = `search:${canonical.toString()}`;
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

  useEffect(() => {
    // Rewrite default/empty query parameters away; replace keeps this out of
    // browser history and the canonical values are idempotent.
    if (canonical.toString() !== params.toString()) {
      setParams(canonical, { replace: true });
    }
  }, [canonical, params, setParams]);

  const data = search.data;
  const result = data?.result ?? null;
  const rawStatus = result ? statusOf(result) : null;
  const resolved = result && rawStatus ? resolveAnswerability(result, rawStatus) : null;
  const status = resolved?.status ?? null;
  const reasonCode = resolved?.reason ?? null;
  const canAnswer = result != null && result.answerable && status === "answerable";
  const displayReason = result ? (reasonCode ?? result.answerabilityReason) : "";

  useEffect(() => {
    if (search.error) {
      // General failures are rendered in ErrorState (role="alert"), so only
      // the inline invalid-query warning needs the live region announcement.
      if (search.errorCode === "invalid_query") {
        announce(`Search failed. ${search.error}`);
      }
      return;
    }
    if (!result) {
      return;
    }
    const resolvedResult = resolveAnswerability(result, statusOf(result));
    const answerable = result.answerable && resolvedResult.status === "answerable";
    const scope = `Scope: ${scopeSummary(result)}.`;
    if (resolvedResult.status === "partial_evidence") {
      announce(
        `${formatNumber(result.totalMatches)} matches with partial evidence. ${reasonTextFor(
          resolvedResult.reason,
        )} ${scope}`,
      );
    } else if (answerable) {
      announce(
        `${formatNumber(result.totalMatches)} matches. The knowledge base can answer this question. ${scope}`,
      );
    } else if (result.hits.length === 0) {
      announce(`No matches. ${reasonTextFor(resolvedResult.reason)} ${scope}`);
    } else {
      announce(
        `${formatNumber(result.totalMatches)} matches, but no reliable answer. ${reasonTextFor(
          resolvedResult.reason,
        )} ${scope}`,
      );
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- announce only on a new result
  }, [result, search.error, search.errorCode]);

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
    if (form.mode !== "auto") {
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
    const next = new URLSearchParams(canonical);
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
    const map = new Map<
      number,
      { title: string; product: string; version: string; hits: SearchHit[] }
    >();
    for (const hit of result?.hits ?? []) {
      const entry = map.get(hit.docId) ?? {
        title: hit.title,
        product: hit.product,
        version: hit.productVersion,
        hits: [],
      };
      entry.hits.push(hit);
      map.set(hit.docId, entry);
    }
    return Array.from(map.entries());
  }, [result]);

  const pagedTotal = result ? Math.min(result.totalMatches, 200) : 0;
  const pages = Math.max(1, Math.ceil(pagedTotal / pageSize));
  const currentPage = Math.min(requestedPage, pages);
  const evidenceCaveat =
    result &&
    result.hits.length > 0 &&
    (status === "partial_evidence" || status === "conflicting_evidence" || !canAnswer)
      ? evidenceCallout(status)
      : null;

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Search"
        title="Search the knowledge base"
        lead="Find cited passages across every indexed document. English questions rank best; filters are optional."
      />

      <form className="search-form" role="search" onSubmit={submit} noValidate>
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
              <option value="auto">Automatic (recommended)</option>
              <option value="hybrid">Hybrid (BM25 + vector)</option>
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
            className={`answerability ${canAnswer ? "answerability-yes" : "answerability-no"}`}
            aria-label="Answerability"
            data-status={status}
          >
            <span className="answerability-icon" aria-hidden="true">
              {canAnswer ? "✓" : status === "query_too_generic" ? "i" : "?"}
            </span>
            <div className="answerability-body">
              <p className="eyebrow">Answerability</p>
              <h2>{answerabilityHeading(canAnswer, status)}</h2>
              <p className="answerability-meta">
                {canAnswer ? (
                  <>
                    Confidence {formatPercent(result.confidence)} ·{" "}
                    <span title={confidenceExplanation(result)}>
                      {confidenceBasisLabel(result)}
                    </span>{" "}
                    · {formatNumber(result.candidateMatches)} candidate passages
                  </>
                ) : (
                  <>Why: {reasonTextFor(displayReason)}</>
                )}
              </p>
              <p className="answerability-note" data-testid="scope-note">
                {scopeSummary(result)}.
              </p>
              {canAnswer && (
                <p className="answerability-note">
                  Confidence describes evidence support, not the probability that a generated answer
                  is correct. Read the cited passages before relying on them.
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
                <strong>Automatic context</strong>
                <br />
                <span data-testid="scope-context">{scopeSummary(result)}</span>
              </p>
              <p>
                <strong>Expanded query</strong>
                <br />
                <code>{result.expandedQuery}</code>
              </p>
              <p>
                <strong>Evidence coverage (v1)</strong>
                <br />
                {formatPercent(result.coverageV1)}
              </p>
              <p>
                <strong>Passage rerank</strong>
                <br />
                {result.passageReranked ? "reordered" : "not reordered"}
              </p>
            </div>
            {result.calibrationDegraded && (
              <Callout tone="warning" title="Calibrated answerability fallback active">
                The configured calibrated rule could not use the calibrated model for this request,
                so the verdict fell back to term coverage.
              </Callout>
            )}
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
                  <dt>Confidence basis</dt>
                  <dd>
                    <code>{result.confidenceBasis}</code>
                  </dd>
                </div>
                <div>
                  <dt>Scope reason</dt>
                  <dd>
                    {result.scopeReason ? (
                      <>
                        <span>{scopeReasonText(result)}</span> (<code>{result.scopeReason}</code>)
                      </>
                    ) : (
                      "Not reported"
                    )}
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

          {evidenceCaveat && (
            <Callout tone="warning" title={evidenceCaveat.title}>
              {evidenceCaveat.body}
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
                      <p className="eyebrow">
                        Document {docId}
                        {group.product
                          ? ` · ${group.product}${group.version ? ` ${group.version}` : ""}`
                          : ""}
                      </p>
                      <h2>{group.title}</h2>
                    </div>
                    <div className="result-doc-actions">
                      <Link
                        className="button secondary"
                        to={documentReaderUrl(docId)}
                        state={{ fromSearch: `/search?${params.toString()}` }}
                      >
                        Open document
                      </Link>
                    </div>
                  </div>
                  {group.hits.map((hit) => (
                    <article
                      className={`result-hit${canAnswer ? "" : " is-weak"}`}
                      key={hit.chunkId}
                    >
                      <div className="hit-meta">
                        <span className="rank-chip">chunk {hit.chunkId}</span>
                        {hit.product && (
                          <span>
                            {hit.product}
                            {hit.productVersion ? ` ${hit.productVersion}` : ""}
                          </span>
                        )}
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
                          state={{ fromSearch: `/search?${params.toString()}` }}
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

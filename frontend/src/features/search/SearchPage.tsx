import { useMemo } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { fetchSearch } from "../../api/public";
import type { SearchHit } from "../../types/api";
import { useApi } from "../../hooks/useApi";
import { citation, documentReaderUrl, formatPercent } from "../../utils/format";
import {
  Callout,
  Card,
  EmptyState,
  ErrorState,
  LoadingState,
  StatusBadge,
} from "../../components/ui";
import { ChunkBody } from "../../components/tables/ChunkBody";
import { CopyButton } from "../../components/feedback/CopyButton";
import { PageHeader } from "../../components/layout/PageHeader";

interface SearchFormValues {
  q: string;
  mode: string;
  product: string;
  lang: string;
  license: string;
  topK: number;
}

function valuesFrom(params: URLSearchParams): SearchFormValues {
  return {
    q: params.get("q") ?? "",
    mode: params.get("mode") ?? "hybrid",
    product: params.get("product") ?? "",
    lang: params.get("lang") ?? "",
    license: params.get("license_tag") ?? "",
    topK: Math.max(1, Math.min(20, Number(params.get("top_k") ?? 8) || 8)),
  };
}

export function SearchPage() {
  const [params, setParams] = useSearchParams();
  const values = useMemo(() => valuesFrom(params), [params]);
  const search = useApi(`search:${params.toString()}`, (signal) =>
    fetchSearch(
      {
        q: values.q,
        mode: values.mode,
        product: values.product,
        lang: values.lang,
        licenseTag: values.license,
        topK: values.topK,
      },
      signal,
    ),
  );

  function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const next = new URLSearchParams();
    for (const key of ["q", "mode", "product", "lang", "license_tag", "top_k"]) {
      const raw = form.get(key);
      const value = typeof raw === "string" ? raw.trim() : "";
      if (value && !(key === "mode" && value === "hybrid") && !(key === "top_k" && value === "8")) {
        next.set(key, value);
      }
    }
    setParams(next);
  }

  const data = search.data;
  const result = data?.result ?? null;
  const grouped = useMemo(() => {
    const map = new Map<number, { title: string; hits: SearchHit[] }>();
    for (const hit of result?.hits ?? []) {
      const entry = map.get(hit.docId) ?? { title: hit.title, hits: [] };
      entry.hits.push(hit);
      map.set(hit.docId, entry);
    }
    return Array.from(map.entries());
  }, [result]);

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
            defaultValue={values.q}
            placeholder="e.g. How do I start a DB2 subsystem?"
            required
          />
          <button className="button primary" type="submit">
            Search
          </button>
        </div>
        <div className="filter-toolbar">
          <label className="field">
            <span className="field-label">Product</span>
            <select className="control" name="product" defaultValue={values.product}>
              <option value="">Any product</option>
              {data?.options.products.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span className="field-label">Language</span>
            <select className="control" name="lang" defaultValue={values.lang}>
              <option value="">Any language</option>
              {data?.options.languages.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span className="field-label">License</span>
            <select className="control" name="license_tag" defaultValue={values.license}>
              <option value="">Any license</option>
              {data?.options.licenseTags.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span className="field-label">Mode</span>
            <select className="control" name="mode" defaultValue={values.mode}>
              <option value="hybrid">Hybrid (recommended)</option>
              <option value="keyword">Keyword</option>
              <option value="vector">Vector</option>
              <option value="deep">Deep</option>
            </select>
          </label>
          <label className="field">
            <span className="field-label">Results</span>
            <input
              className="control"
              type="number"
              name="top_k"
              min={1}
              max={20}
              defaultValue={values.topK}
            />
          </label>
          <div className="filter-toolbar-actions">
            <button className="button secondary" type="submit">
              Apply filters
            </button>
            <Link
              className="filter-reset"
              to={values.q ? `/search?q=${encodeURIComponent(values.q)}` : "/search"}
            >
              Reset filters
            </Link>
          </div>
        </div>
      </form>

      {search.loading && <LoadingState label="Searching the index…" />}
      {search.error && (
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
      )}

      {!search.loading && !search.error && result && (
        <>
          <section
            className={`answerability ${result.answerable ? "answerability-yes" : "answerability-no"}`}
            aria-label="Answerability"
          >
            <span className="answerability-icon" aria-hidden="true">
              {result.answerable ? "✓" : "?"}
            </span>
            <div className="answerability-body">
              <p className="eyebrow">Answerability</p>
              <h2>
                {result.answerable
                  ? "The knowledge base can answer this"
                  : "No reliable answer found in the knowledge base"}
              </h2>
              <p className="answerability-meta">
                Confidence {formatPercent(result.confidence)} · candidates {result.candidateMatches}
                {result.answerabilityReason && ` · ${result.answerabilityReason}`}
              </p>
            </div>
          </section>

          <Card
            title="Query transparency"
            description={`${result.mode} mode · ${result.returned} returned of ${result.totalMatches} matches`}
          >
            <div className="form-grid">
              <p>
                <strong>Original</strong>
                <br />
                <code>{result.query}</code>
              </p>
              <p>
                <strong>Expanded</strong>
                <br />
                <code>{result.expandedQuery}</code>
              </p>
              <p>
                <strong>Passage rerank</strong>
                <br />
                {result.passageReranked ? "reordered" : "not reordered"}
              </p>
              <p>
                <strong>Truncated</strong>
                <br />
                {result.truncated ? "yes" : "no"}
              </p>
            </div>
          </Card>

          {grouped.length === 0 ? (
            <EmptyState title={`No matches for “${result.query}”`}>
              Try broader wording, another product, or keyword mode.{" "}
              <Link to="/documents">Browse all documents</Link>.
            </EmptyState>
          ) : (
            grouped.map(([docId, group]) => (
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
                  <article className="result-hit" key={hit.chunkId}>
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
                      {hit.keywordRank && <span>BM25 #{hit.keywordRank}</span>}
                      {hit.vectorRank && <span>vector #{hit.vectorRank}</span>}
                      <StatusBadge status={`score ${hit.score.toFixed(3)}`} tone="neutral" />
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
                  </article>
                ))}
              </article>
            ))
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

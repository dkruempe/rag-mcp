import { useEffect, useRef, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { fetchDocuments } from "../../api/public";
import { useApi } from "../../hooks/useApi";
import { useAnnounce } from "../../app/LiveRegion";
import { useDebouncedValue } from "../../hooks/useDebouncedValue";
import { documentReaderUrl, formatNumber } from "../../utils/format";
import {
  Callout,
  EmptyState,
  ErrorState,
  LoadingState,
  StatusBadge,
} from "../../components/ui";
import { PageHeader } from "../../components/layout/PageHeader";
import { Pagination } from "../../components/navigation/Pagination";

const SORTS = [
  { value: "title_asc", label: "Title A–Z" },
  { value: "title_desc", label: "Title Z–A" },
  { value: "chunks_desc", label: "Most chunks first" },
] as const;

export function DocumentsPage() {
  const [params, setParams] = useSearchParams();
  const page = Math.max(1, Number(params.get("page") ?? 1) || 1);
  const product = params.get("product") ?? "";
  const lang = params.get("lang") ?? "";
  const source = params.get("source") ?? "";
  const requestedSort = params.get("sort") ?? "title_asc";
  const sort = SORTS.some((option) => option.value === requestedSort) ? requestedSort : "title_asc";
  const query = params.get("q") ?? "";
  const [term, setTerm] = useState(query);
  const debouncedTerm = useDebouncedValue(term, 300);
  const ownQuery = useRef(query);
  const announce = useAnnounce();
  const key = params.toString();
  const documents = useApi(`documents:${key}`, (signal) =>
    fetchDocuments({ product, lang, source, q: query, sort, page }, signal),
  );

  // Browser back/forward changes the URL; reflect it in the free-text field.
  useEffect(() => {
    const urlQuery = params.get("q") ?? "";
    if (urlQuery !== ownQuery.current) {
      ownQuery.current = urlQuery;
      setTerm(urlQuery);
    }
  }, [params]);

  // Search-as-you-type without a request per keystroke: the URL is the source
  // of truth and is updated with replace so history does not fill up.
  useEffect(() => {
    const nextQuery = debouncedTerm.trim();
    if (nextQuery === (params.get("q") ?? "")) {
      return;
    }
    const next = new URLSearchParams(params);
    if (nextQuery) {
      next.set("q", nextQuery);
    } else {
      next.delete("q");
    }
    next.delete("page");
    ownQuery.current = nextQuery;
    setParams(next, { replace: true });
    // eslint-disable-next-line react-hooks/exhaustive-deps -- URL is read, not re-triggered
  }, [debouncedTerm]);

  useEffect(() => {
    if (documents.data) {
      const { total, query: applied, storedTotal } = documents.data;
      announce(
        applied
          ? `${formatNumber(total)} active documents match “${applied}” of ${formatNumber(storedTotal)} stored.`
          : `${formatNumber(total)} active documents of ${formatNumber(storedTotal)} stored.`,
      );
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- announce on new data only
  }, [documents.data]);

  function update(key: string, value: string) {
    const next = new URLSearchParams(params);
    if (value) {
      next.set(key, value);
    } else {
      next.delete(key);
    }
    next.delete("page");
    setParams(next);
  }

  function updatePage(nextPage: number) {
    const next = new URLSearchParams(params);
    if (nextPage > 1) {
      next.set("page", String(nextPage));
    } else {
      next.delete("page");
    }
    setParams(next);
  }

  const pages = documents.data
    ? Math.max(1, Math.ceil(documents.data.total / documents.data.pageSize))
    : 1;
  const outOfRange =
    documents.data != null && documents.data.documents.length === 0 && documents.data.total > 0;

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Documents"
        title="Documents"
        lead="Browse the active corpus by title, source, product and language. Disabled and failed rows stay in the admin console."
      />

      <form className="filter-toolbar" aria-label="Document filters" role="search">
        <label className="field document-search-field">
          <span className="field-label">Search titles</span>
          <input
            className="control"
            type="search"
            name="q"
            value={term}
            placeholder="e.g. command reference"
            onChange={(event) => setTerm(event.target.value)}
          />
        </label>
        <label className="field">
          <span className="field-label">Product</span>
          <select
            className="control"
            value={product}
            onChange={(event) => update("product", event.target.value)}
          >
            <option value="">Any product</option>
            {documents.data?.options.products.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
        <label className="field">
          <span className="field-label">Language</span>
          <select
            className="control"
            value={lang}
            onChange={(event) => update("lang", event.target.value)}
          >
            <option value="">Any language</option>
            {documents.data?.options.languages.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
        <label className="field">
          <span className="field-label">Source</span>
          <select
            className="control"
            value={source}
            onChange={(event) => update("source", event.target.value)}
          >
            <option value="">Any source</option>
            {documents.data?.sources.map((option) => (
              <option key={option.id} value={option.name}>
                {option.name}
              </option>
            ))}
          </select>
        </label>
        <label className="field">
          <span className="field-label">Sort</span>
          <select className="control" value={sort} onChange={(event) => update("sort", event.target.value)}>
            {SORTS.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
        <div className="filter-toolbar-actions">
          <Link className="filter-reset" to="/documents">
            Clear filters
          </Link>
        </div>
      </form>

      {documents.loading && <LoadingState label="Loading documents…" />}
      {documents.error && (
        <ErrorState
          title="Document list unavailable"
          action={
            <button className="button secondary" type="button" onClick={documents.reload}>
              Retry
            </button>
          }
        >
          {documents.error}
        </ErrorState>
      )}

      {documents.data && outOfRange && (
        <Callout tone="warning" title={`Page ${documents.data.page} does not exist`}>
          The current filters match {formatNumber(documents.data.total)} active documents, which is
          {pages === 1 ? " one page" : ` ${pages} pages`}. The requested page is beyond the end.
          <div className="cluster">
            <button
              className="button secondary"
              type="button"
              onClick={() => updatePage(pages)}
            >
              Go to the last page
            </button>
            <button className="button ghost" type="button" onClick={() => updatePage(1)}>
              Go to the first page
            </button>
          </div>
        </Callout>
      )}

      {documents.data &&
        documents.data.documents.length === 0 &&
        documents.data.total === 0 &&
        !outOfRange && (
          <EmptyState title={query ? `No document titles match “${query}”` : "No active documents"}>
            {query
              ? "Try a shorter title fragment, or clear the title filter to see the whole corpus."
              : "Adjust the filters or run an ingest from the admin console."}
            {query && (
              <>
                {" "}
                <Link to="/documents">Clear the title filter</Link>.
              </>
            )}
          </EmptyState>
        )}

      {documents.data && documents.data.documents.length > 0 && (
        <>
          <p className="result-summary">
            {formatNumber(documents.data.total)} active documents of{" "}
            {formatNumber(documents.data.storedTotal)} stored
            {documents.data.query ? (
              <>
                {" "}
                · title filter <code>{documents.data.query}</code>
              </>
            ) : null}
          </p>
          <div className="table-wrap">
            <table className="data-table responsive-table">
              <caption className="visually-hidden">Active documents</caption>
              <thead>
                <tr>
                  <th scope="col">Title</th>
                  <th scope="col">Product</th>
                  <th scope="col">Language</th>
                  <th scope="col">Chunks</th>
                  <th scope="col">Source</th>
                  <th scope="col">Status</th>
                </tr>
              </thead>
              <tbody>
                {documents.data.documents.map((document) => (
                  <tr key={document.id}>
                    <td data-label="Title">
                      <Link to={documentReaderUrl(document.id)}>
                        {document.title || `Document ${document.id}`}
                      </Link>
                      <span className="cell-sub mono">{document.uri}</span>
                    </td>
                    <td data-label="Product">
                      {document.product || "–"}
                      {document.productVersion ? ` ${document.productVersion}` : ""}
                    </td>
                    <td data-label="Language">{document.lang || "–"}</td>
                    <td data-label="Chunks">
                      {formatNumber(document.chunks)}
                      {document.chunks === 0 && (
                        <StatusBadge status="NO TEXT" tone="warning" />
                      )}
                    </td>
                    <td data-label="Source">{document.source || "–"}</td>
                    <td data-label="Status">
                      <StatusBadge status={document.status} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination
            page={documents.data.page}
            pageSize={documents.data.pageSize}
            total={documents.data.total}
            unit="documents"
            onPage={updatePage}
          />
        </>
      )}
    </div>
  );
}

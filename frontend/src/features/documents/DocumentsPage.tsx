import { Link, useSearchParams } from "react-router-dom";
import { fetchDocuments } from "../../api/public";
import { useApi } from "../../hooks/useApi";
import { documentReaderUrl, formatNumber } from "../../utils/format";
import { EmptyState, ErrorState, LoadingState, StatusBadge } from "../../components/ui";
import { PageHeader } from "../../components/layout/PageHeader";
import { Pagination } from "../../components/navigation/Pagination";

export function DocumentsPage() {
  const [params, setParams] = useSearchParams();
  const page = Math.max(1, Number(params.get("page") ?? 1) || 1);
  const product = params.get("product") ?? "";
  const lang = params.get("lang") ?? "";
  const source = params.get("source") ?? "";
  const key = params.toString();
  const documents = useApi(`documents:${key}`, (signal) =>
    fetchDocuments({ product, lang, source, page }, signal),
  );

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

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Documents"
        title="Documents"
        lead="Browse the active corpus by source, product and language. Disabled and failed rows stay in the admin console."
      />

      <form className="filter-toolbar" aria-label="Document filters">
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
      {documents.data && documents.data.documents.length === 0 && (
        <EmptyState title="No active documents">
          Adjust the filters or run an ingest from the admin console.
        </EmptyState>
      )}
      {documents.data && documents.data.documents.length > 0 && (
        <>
          <div className="table-wrap">
            <table className="data-table">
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
                    <td>
                      <Link to={documentReaderUrl(document.id)}>
                        {document.title || `Document ${document.id}`}
                      </Link>
                      <span className="cell-sub mono">{document.uri}</span>
                    </td>
                    <td>
                      {document.product || "–"}
                      {document.productVersion ? ` ${document.productVersion}` : ""}
                    </td>
                    <td>{document.lang || "–"}</td>
                    <td>{formatNumber(document.chunks)}</td>
                    <td>{document.source || "–"}</td>
                    <td>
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
            onPage={(nextPage) => {
              const next = new URLSearchParams(params);
              next.set("page", String(nextPage));
              setParams(next);
            }}
          />
        </>
      )}
    </div>
  );
}

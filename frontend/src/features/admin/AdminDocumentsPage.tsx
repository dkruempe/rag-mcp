import { useState } from "react";
import type { FormEvent } from "react";
import { Link } from "react-router-dom";
import { fetchAdminDocuments, setDocumentEnabled } from "../../api/admin";
import { useApi } from "../../hooks/useApi";
import { formatDate, formatNumber } from "../../utils/format";
import {
  Button,
  EmptyState,
  ErrorState,
  LoadingState,
  StatusBadge,
  useToast,
} from "../../components/ui";
import { PageHeader } from "../../components/layout/PageHeader";

export function AdminDocumentsPage() {
  const [query, setQuery] = useState("");
  const [status, setStatus] = useState("");
  const [submitted, setSubmitted] = useState({ q: "", status: "" });
  const documents = useApi(`admin:documents:${submitted.q}:${submitted.status}`, (signal) =>
    fetchAdminDocuments(submitted, signal),
  );
  const { showToast } = useToast();

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSubmitted({ q: query, status });
  }

  async function toggle(id: number, enabled: boolean) {
    try {
      const job = await setDocumentEnabled(id, enabled);
      showToast(`Document status job started (${job.id}).`, "success");
      documents.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Update failed.", "danger");
    }
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin"
        title="Documents"
        lead="Enable or disable documents and inspect ingest status. Active documents are the public corpus."
      />
      <form className="filter-toolbar" onSubmit={submit}>
        <label className="field">
          <span className="field-label">Search</span>
          <input
            className="control"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Title or external id"
          />
        </label>
        <label className="field">
          <span className="field-label">Status</span>
          <select
            className="control"
            value={status}
            onChange={(event) => setStatus(event.target.value)}
          >
            <option value="">All statuses</option>
            <option value="ACTIVE">ACTIVE</option>
            <option value="DISABLED">DISABLED</option>
            <option value="FAILED">FAILED</option>
            <option value="PENDING">PENDING</option>
            <option value="DELETED">DELETED</option>
          </select>
        </label>
        <div className="filter-toolbar-actions">
          <Button type="submit">Apply</Button>
        </div>
      </form>
      {documents.loading && !documents.data && <LoadingState label="Loading documents…" />}
      {documents.error && (
        <ErrorState
          title="Documents unavailable"
          action={<Button onClick={documents.reload}>Retry</Button>}
        >
          {documents.error}
        </ErrorState>
      )}
      {documents.data && documents.data.documents.length === 0 && (
        <EmptyState title="No documents match the filter" />
      )}
      {documents.data && documents.data.documents.length > 0 && (
        <div className="table-wrap">
          <table className="data-table">
            <caption className="visually-hidden">Admin documents</caption>
            <thead>
              <tr>
                <th scope="col">Document</th>
                <th scope="col">Product</th>
                <th scope="col">Status</th>
                <th scope="col">Source</th>
                <th scope="col">Updated</th>
                <th scope="col">Action</th>
              </tr>
            </thead>
            <tbody>
              {documents.data.documents.map((document) => (
                <tr key={document.id}>
                  <td>
                    <Link to={`/document/${document.id}`}>
                      {document.title || `Document ${document.id}`}
                    </Link>
                    <span className="cell-sub mono">{document.externalId}</span>
                  </td>
                  <td>
                    {document.product || "–"} {document.productVersion || ""}
                  </td>
                  <td>
                    <StatusBadge status={document.status} />
                  </td>
                  <td>{documents.data?.sources[String(document.sourceId)] ?? "–"}</td>
                  <td>{formatDate(document.updatedAt ?? document.fetchedAt)}</td>
                  <td>
                    {document.status === "ACTIVE" && (
                      <button
                        className="button-link"
                        type="button"
                        onClick={() => void toggle(document.id, false)}
                      >
                        Disable
                      </button>
                    )}
                    {document.status === "DISABLED" && (
                      <button
                        className="button-link"
                        type="button"
                        onClick={() => void toggle(document.id, true)}
                      >
                        Enable
                      </button>
                    )}
                    {document.status !== "ACTIVE" && document.status !== "DISABLED" && (
                      <span className="field-hint">Use retry-failed</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {documents.data && (
        <p className="field-hint">
          {formatNumber(documents.data.documents.length)} documents shown (limit 100).
        </p>
      )}
    </div>
  );
}

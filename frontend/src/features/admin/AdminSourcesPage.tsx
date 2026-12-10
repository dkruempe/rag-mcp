import { useState } from "react";
import { Link } from "react-router-dom";
import { fetchSources, setSourceEnabled } from "../../api/admin";
import type { SourceSummary } from "../../types/api";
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
import { IngestWizard } from "./IngestWizard";

export function AdminSourcesPage() {
  const sources = useApi("admin:sources", fetchSources);
  const [wizard, setWizard] = useState<SourceSummary | null>(null);
  const { showToast } = useToast();

  async function toggle(source: SourceSummary) {
    try {
      await setSourceEnabled(source.id, !source.enabled);
      showToast(`Source ${source.enabled ? "disabled" : "enabled"}.`, "success");
      sources.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Update failed.", "danger");
    }
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin"
        title="Sources"
        lead="Configured ingest sources. Test and preview before starting a targeted ingest."
        actions={
          <Link className="button primary" to="/admin/sources/new">
            Add source
          </Link>
        }
      />
      {sources.loading && !sources.data && <LoadingState label="Loading sources…" />}
      {sources.error && (
        <ErrorState
          title="Sources unavailable"
          action={<Button onClick={sources.reload}>Retry</Button>}
        >
          {sources.error}
        </ErrorState>
      )}
      {sources.data && sources.data.length === 0 && (
        <EmptyState
          title="No sources configured"
          action={
            <Link className="button primary" to="/admin/sources/new">
              Add the first source
            </Link>
          }
        >
          Connect a directory, a Git repository, Confluence or a web source.
        </EmptyState>
      )}
      {sources.data && sources.data.length > 0 && (
        <div className="table-wrap">
          <table className="data-table">
            <caption className="visually-hidden">Configured sources</caption>
            <thead>
              <tr>
                <th scope="col">Name</th>
                <th scope="col">Kind</th>
                <th scope="col">License</th>
                <th scope="col">Status</th>
                <th scope="col">Docs</th>
                <th scope="col">Last sync</th>
                <th scope="col">Actions</th>
              </tr>
            </thead>
            <tbody>
              {sources.data.map((source) => (
                <tr key={source.id}>
                  <td>
                    <Link to={`/admin/sources/${source.id}`}>{source.name}</Link>
                    <span className="cell-sub mono">{source.baseUri}</span>
                  </td>
                  <td>{source.kind}</td>
                  <td>{source.licenseTag}</td>
                  <td>
                    <StatusBadge status={source.enabled ? "ENABLED" : "DISABLED"} />
                  </td>
                  <td>{formatNumber(source.documentCount)}</td>
                  <td>{formatDate(source.lastSyncAt)}</td>
                  <td>
                    <div className="cluster">
                      <Link className="button-link" to={`/admin/sources/${source.id}`}>
                        Edit
                      </Link>
                      <button
                        className="button-link"
                        type="button"
                        onClick={() => setWizard(source)}
                      >
                        Ingest
                      </button>
                      <button
                        className="button-link"
                        type="button"
                        onClick={() => void toggle(source)}
                      >
                        {source.enabled ? "Disable" : "Enable"}
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <IngestWizard
        source={wizard ? { ...wizard, documentCount: 0, versions: [] } : null}
        open={Boolean(wizard)}
        onClose={() => setWizard(null)}
      />
    </div>
  );
}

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
import { ConfirmDialog } from "../../components/feedback/ConfirmDialog";
import { IngestWizard } from "./IngestWizard";

export function AdminSourcesPage() {
  const sources = useApi("admin:sources", fetchSources);
  const [wizard, setWizard] = useState<SourceSummary | null>(null);
  const [pendingToggle, setPendingToggle] = useState<SourceSummary | null>(null);
  const [busy, setBusy] = useState(false);
  const [filter, setFilter] = useState("");
  const { showToast } = useToast();

  const visible =
    sources.data?.filter((source) =>
      filter.trim()
        ? `${source.name} ${source.kind} ${source.baseUri}`
            .toLowerCase()
            .includes(filter.trim().toLowerCase())
        : true,
    ) ?? [];

  async function toggle(source: SourceSummary) {
    setBusy(true);
    try {
      await setSourceEnabled(source.id, !source.enabled);
      showToast(`Source ${source.enabled ? "disabled" : "enabled"}.`, "success");
      setPendingToggle(null);
      sources.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Update failed.", "danger");
    } finally {
      setBusy(false);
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
        <div className="cluster">
          <label className="field source-filter">
            <span className="field-label">Filter sources</span>
            <input
              className="control"
              type="search"
              value={filter}
              placeholder="Name, kind or URI"
              onChange={(event) => setFilter(event.target.value)}
            />
          </label>
          <p className="field-hint">
            {visible.length} of {sources.data.length} sources
          </p>
        </div>
      )}
      {sources.data && sources.data.length > 0 && visible.length === 0 && (
        <EmptyState title={`No source matches “${filter}”`}>
          Clear the filter to see all sources.
        </EmptyState>
      )}
      {sources.data && visible.length > 0 && (
        <div className="table-wrap">
          <table className="data-table responsive-table">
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
              {visible.map((source) => (
                <tr key={source.id}>
                  <td data-label="Name">
                    <Link to={`/admin/sources/${source.id}`}>{source.name}</Link>
                    <span className="cell-sub mono">{source.baseUri}</span>
                  </td>
                  <td data-label="Kind">{source.kind}</td>
                  <td data-label="License">{source.licenseTag}</td>
                  <td data-label="Status">
                    <StatusBadge status={source.enabled ? "ENABLED" : "DISABLED"} />
                  </td>
                  <td data-label="Documents">{formatNumber(source.documentCount)}</td>
                  <td data-label="Last sync">{formatDate(source.lastSyncAt)}</td>
                  <td data-label="Actions">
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
                        onClick={() => setPendingToggle(source)}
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
      <ConfirmDialog
        open={pendingToggle != null}
        title={pendingToggle?.enabled ? "Disable this source?" : "Enable this source?"}
        description={
          pendingToggle?.enabled
            ? `Future ingests skip “${pendingToggle?.name}”. Documents that are already indexed stay in the corpus until a later discovery removes them; you can enable the source again here.`
            : `Future ingests include “${pendingToggle?.name}” again. Nothing is ingested until you start a job.`
        }
        confirmLabel={pendingToggle?.enabled ? "Disable source" : "Enable source"}
        danger={Boolean(pendingToggle?.enabled)}
        busy={busy}
        onConfirm={() => {
          if (pendingToggle) {
            void toggle(pendingToggle);
          }
        }}
        onDismiss={() => setPendingToggle(null)}
      />
    </div>
  );
}

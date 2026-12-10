import { useState } from "react";
import { createBackup, fetchBackups, verifyBackup } from "../../api/admin";
import { useApi } from "../../hooks/useApi";
import { formatBytes, formatDate } from "../../utils/format";
import {
  Button,
  EmptyState,
  ErrorState,
  LoadingState,
  StatusBadge,
  useToast,
} from "../../components/ui";
import { PageHeader } from "../../components/layout/PageHeader";

export function AdminBackupsPage() {
  const backups = useApi("admin:backups", fetchBackups);
  const { showToast } = useToast();
  const [busy, setBusy] = useState(false);

  async function create() {
    setBusy(true);
    try {
      const job = await createBackup();
      showToast(`Backup job started (${job.id}).`, "success");
      backups.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Backup failed.", "danger");
    } finally {
      setBusy(false);
    }
  }

  async function verify(name: string) {
    try {
      const result = await verifyBackup(name);
      showToast(result.message, "success");
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Verification failed.", "danger");
    }
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin"
        title="Backups"
        lead="Consistent online database copies under KB_HOME/backup. Restore is a CLI/container action."
        actions={
          <Button variant="primary" loading={busy} onClick={() => void create()}>
            Create backup
          </Button>
        }
      />
      {backups.loading && !backups.data && <LoadingState label="Loading backups…" />}
      {backups.error && (
        <ErrorState
          title="Backups unavailable"
          action={<Button onClick={backups.reload}>Retry</Button>}
        >
          {backups.error}
        </ErrorState>
      )}
      {backups.data && backups.data.length === 0 && (
        <EmptyState title="No backups yet">
          Create one before an update or destructive maintenance.
        </EmptyState>
      )}
      {backups.data && backups.data.length > 0 && (
        <div className="table-wrap">
          <table className="data-table">
            <caption className="visually-hidden">Backups</caption>
            <thead>
              <tr>
                <th scope="col">Name</th>
                <th scope="col">Modified</th>
                <th scope="col">Size</th>
                <th scope="col">State</th>
                <th scope="col">Action</th>
              </tr>
            </thead>
            <tbody>
              {backups.data.map((backup) => (
                <tr key={backup.name}>
                  <td className="mono">{backup.name}</td>
                  <td>{formatDate(backup.modified)}</td>
                  <td>{formatBytes(backup.bytes)}</td>
                  <td>
                    <StatusBadge
                      status={backup.valid ? "VALID" : "INCOMPLETE"}
                      tone={backup.valid ? "success" : "danger"}
                    />
                  </td>
                  <td>
                    <button
                      className="button-link"
                      type="button"
                      onClick={() => void verify(backup.name)}
                    >
                      Verify
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

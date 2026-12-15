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
      <section className="card" aria-labelledby="restore-title">
        <h2 id="restore-title">Restore and retention</h2>
        <p>
          Restore is deliberately not a browser action: stop the server, then run the restore CLI
          against this bundle. A pre-restore copy of the current database and raw files is written
          first; rebuild the Lucene index afterwards.
        </p>
        <pre className="admin-detail">
          java -jar kb.jar --kb.mode=restore --kb.restore-from=backup/&lt;name&gt;
        </pre>
        <p className="field-hint">
          No automatic deletion is configured. Backups stay under <code>KB_HOME/backup</code> until
          an operator removes them, so monitor free disk space.
        </p>
      </section>
      {backups.data && backups.data.length > 0 && (
        <div className="table-wrap">
          <table className="data-table responsive-table">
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
                  <td className="mono" data-label="Name">
                    {backup.name}
                  </td>
                  <td data-label="Modified">{formatDate(backup.modified)}</td>
                  <td data-label="Size">{formatBytes(backup.bytes)}</td>
                  <td data-label="State">
                    <StatusBadge
                      status={backup.valid ? "VALID" : "INCOMPLETE"}
                      tone={backup.valid ? "success" : "danger"}
                    />
                  </td>
                  <td data-label="Action">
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

import { useRef, useState } from "react";
import type { FormEvent } from "react";
import { deleteImport, fetchImports, markImportPending, uploadImport } from "../../api/admin";
import { useApi } from "../../hooks/useApi";
import { Link } from "react-router-dom";
import { formatBytes, formatDate } from "../../utils/format";
import {
  Button,
  Callout,
  EmptyState,
  ErrorState,
  LoadingState,
  StatusBadge,
  useToast,
} from "../../components/ui";
import { PageHeader } from "../../components/layout/PageHeader";

export function AdminImportPage() {
  const imports = useApi("admin:import", fetchImports);
  const [file, setFile] = useState<File | null>(null);
  const [busy, setBusy] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);
  const { showToast } = useToast();

  async function upload(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!file) {
      showToast("Choose a backup ZIP first.", "warning");
      return;
    }
    setBusy(true);
    try {
      const bundle = await uploadImport(file);
      showToast(`Uploaded ${bundle.originalName}.`, "success");
      setFile(null);
      if (inputRef.current) {
        inputRef.current.value = "";
      }
      imports.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Upload failed.", "danger");
    } finally {
      setBusy(false);
    }
  }

  async function pending(id: string) {
    try {
      await markImportPending(id);
      showToast("Import marked pending. Restart to apply it.", "success");
      imports.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Update failed.", "danger");
    }
  }

  async function remove(id: string) {
    try {
      await deleteImport(id);
      showToast("Import deleted.", "success");
      imports.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Delete failed.", "danger");
    }
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin"
        title="Import"
        lead="Upload a backup bundle, review the manifest, then mark it pending for the next restart."
      />
      <Callout tone="warning" title="Import replaces the current database">
        A bundle contains a Derby database, raw originals and a manifest with checksums. Marking a
        bundle pending does nothing until the process restarts; the current database is copied to
        a pre-restore folder first. Create a fresh backup before importing:
        <Link to="/admin/backups"> open Backups</Link>. Only <code>.zip</code> bundles produced by
        this application are accepted.
      </Callout>
      <Callout tone="info" title="What is checked">
        Upload verifies the ZIP, the manifest and the schema version. A bundle from a different
        schema version is refused instead of being partially applied.
      </Callout>
      {imports.data && !imports.data.targetSupportsDerbyImport && (
        <Callout tone="warning" title="Derby target required">
          This instance uses H2 or an unknown database. The import pipeline only swaps Derby
          bundles.
        </Callout>
      )}
      <form
        className="card stack"
        onSubmit={(event) => {
          void upload(event);
        }}
      >
        <div>
          <h2>Upload a backup bundle</h2>
          <p className="card-subtitle">
            ZIP only. Maximum size {imports.data ? formatBytes(imports.data.maxBytes) : "–"}. The
            manifest is shown before you mark the bundle pending.
          </p>
        </div>
        <input
          ref={inputRef}
          className="control"
          type="file"
          accept=".zip,application/zip"
          onChange={(event) => setFile(event.target.files?.[0] ?? null)}
        />
        <div className="form-actions">
          <Button type="submit" variant="primary" loading={busy}>
            Upload
          </Button>
        </div>
      </form>
      {imports.data?.lastResult && (
        <Callout tone="success" title="Last applied import">
          {imports.data.lastResult.message} ({formatDate(imports.data.lastResult.appliedAt)})
        </Callout>
      )}
      {imports.loading && !imports.data && <LoadingState label="Loading imports…" />}
      {imports.error && (
        <ErrorState
          title="Imports unavailable"
          action={<Button onClick={imports.reload}>Retry</Button>}
        >
          {imports.error}
        </ErrorState>
      )}
      {imports.data && imports.data.bundles.length === 0 && (
        <EmptyState title="No uploaded imports" />
      )}
      {imports.data && imports.data.bundles.length > 0 && (
        <div className="table-wrap">
          <table className="data-table responsive-table">
            <caption className="visually-hidden">Uploaded imports</caption>
            <thead>
              <tr>
                <th scope="col">Bundle</th>
                <th scope="col">Size</th>
                <th scope="col">Uploaded</th>
                <th scope="col">State</th>
                <th scope="col">Manifest</th>
                <th scope="col">Action</th>
              </tr>
            </thead>
            <tbody>
              {imports.data.bundles.map((bundle) => (
                <tr key={bundle.id}>
                  <td data-label="Bundle">
                    {bundle.originalName}
                    <span className="cell-sub mono">{bundle.id}</span>
                  </td>
                  <td data-label="Size">{formatBytes(bundle.bytes)}</td>
                  <td data-label="Uploaded">{formatDate(bundle.uploadedAt)}</td>
                  <td data-label="State">
                    <StatusBadge
                      status={bundle.status}
                      tone={bundle.status === "PENDING" ? "warning" : "neutral"}
                    />
                  </td>
                  <td data-label="Manifest">
                    {bundle.manifest ? (
                      <span className="field-hint">
                        {bundle.manifest.dbProduct ?? "unknown"} · schema{" "}
                        {bundle.manifest.schemaVersion ?? "?"}
                      </span>
                    ) : (
                      "–"
                    )}
                  </td>
                  <td data-label="Action">
                    <div className="cluster">
                      <button
                        className="button-link"
                        type="button"
                        onClick={() => void pending(bundle.id)}
                      >
                        Mark pending
                      </button>
                      <button
                        className="button-link"
                        type="button"
                        onClick={() => void remove(bundle.id)}
                      >
                        Delete
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {imports.data?.pendingId && (
        <p className="field-hint">
          Pending import: <code>{imports.data.pendingId}</code>
        </p>
      )}
    </div>
  );
}

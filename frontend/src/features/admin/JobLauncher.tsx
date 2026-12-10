import { useState } from "react";
import type { FormEvent } from "react";
import { useNavigate } from "react-router-dom";
import { startJob } from "../../api/admin";
import { clearApiCache } from "../../api/client";
import type { SourceSummary } from "../../types/api";
import { Button, Card, useToast } from "../../components/ui";
import { CheckboxField, SelectField } from "../../components/forms/Controls";

const TYPES = [
  ["INGEST", "Ingest a source"],
  ["REBUILD_INDEX", "Rebuild the search index"],
  ["RETRY_FAILED", "Retry failed items"],
  ["BACKUP", "Create a backup"],
  ["PREFLIGHT", "Preflight a source"],
  ["PREVIEW", "Preview chunks"],
  ["SOURCE_TEST", "Test a source"],
  ["EVAL", "Run an evaluation"],
] as const;

export function JobLauncher({
  sources,
  evalFiles,
  initialType = "INGEST",
  compact = false,
}: {
  sources: SourceSummary[];
  evalFiles?: string[];
  initialType?: string;
  compact?: boolean;
}) {
  const [type, setType] = useState(initialType);
  const [source, setSource] = useState("");
  const [fullRescan, setFullRescan] = useState(false);
  const [limit, setLimit] = useState("5");
  const [previewChunks, setPreviewChunks] = useState("2");
  const [file, setFile] = useState(evalFiles?.[0] ?? "");
  const [mode, setMode] = useState("hybrid");
  const [topK, setTopK] = useState("10");
  const [diagnostics, setDiagnostics] = useState(false);
  const [busy, setBusy] = useState(false);
  const navigate = useNavigate();
  const { showToast } = useToast();

  const needsSource = ["INGEST", "PREFLIGHT", "PREVIEW", "SOURCE_TEST", "RETRY_FAILED"].includes(
    type,
  );
  const needsPreview = ["PREFLIGHT", "PREVIEW", "SOURCE_TEST"].includes(type);
  const isEval = type === "EVAL";

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    try {
      const params: Record<string, string> = {};
      if (needSource()) {
        params.source = source;
      }
      if (type === "INGEST") {
        params.fullRescan = String(fullRescan);
      }
      if (needsPreview) {
        params.limit = limit;
        params.previewChunks = previewChunks;
      }
      if (isEval) {
        params.file = file;
        params.mode = mode;
        params.topK = topK;
        params.diagnostics = String(diagnostics);
      }
      const job = await startJob(type, params);
      clearApiCache();
      showToast(`${type} started.`, "success");
      void navigate(`/admin/jobs/${job.id}`);
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Job could not be started.", "danger");
    } finally {
      setBusy(false);
    }
  }

  function needSource() {
    return needsSource;
  }

  return (
    <Card title="Start a job" description="Jobs run one at a time and are audited.">
      <form
        className="form-grid"
        onSubmit={(event) => {
          void submit(event);
        }}
      >
        <SelectField
          label="Operation"
          value={type}
          onChange={(event) => setType(event.target.value)}
          options={TYPES.map(([value, label]) => ({ value, label }))}
        />
        {needsSource && (
          <SelectField
            label="Source"
            value={source}
            onChange={(event) => setSource(event.target.value)}
            options={[
              { value: "", label: "All enabled sources" },
              ...sources.map((item) => ({ value: item.name, label: item.name })),
            ]}
          />
        )}
        {type === "INGEST" && (
          <CheckboxField
            label="Full rescan"
            hint="Re-parse and re-chunk instead of reusing stored bytes."
            checked={fullRescan}
            onChange={setFullRescan}
          />
        )}
        {needsPreview && (
          <>
            <label className="field">
              <span className="field-label">Preflight limit</span>
              <input
                className="control"
                type="number"
                min={1}
                max={100}
                value={limit}
                onChange={(event) => setLimit(event.target.value)}
              />
            </label>
            <label className="field">
              <span className="field-label">Preview chunks</span>
              <input
                className="control"
                type="number"
                min={0}
                max={20}
                value={previewChunks}
                onChange={(event) => setPreviewChunks(event.target.value)}
              />
            </label>
          </>
        )}
        {isEval && (
          <>
            <label className="field">
              <span className="field-label">Eval set</span>
              <input
                className="control"
                value={file}
                onChange={(event) => setFile(event.target.value)}
                list="eval-files"
              />
              <datalist id="eval-files">
                {evalFiles?.map((name) => (
                  <option key={name} value={name} />
                ))}
              </datalist>
            </label>
            <SelectField
              label="Mode"
              value={mode}
              onChange={(event) => setMode(event.target.value)}
              options={[
                { value: "hybrid", label: "Hybrid" },
                { value: "keyword", label: "Keyword" },
                { value: "vector", label: "Vector" },
              ]}
            />
            <label className="field">
              <span className="field-label">Top K</span>
              <input
                className="control"
                type="number"
                min={1}
                max={20}
                value={topK}
                onChange={(event) => setTopK(event.target.value)}
              />
            </label>
            <CheckboxField label="Diagnostics" checked={diagnostics} onChange={setDiagnostics} />
          </>
        )}
        <div className="form-actions">
          <Button type="submit" variant="primary" loading={busy}>
            {compact ? "Start" : "Start job"}
          </Button>
        </div>
      </form>
    </Card>
  );
}

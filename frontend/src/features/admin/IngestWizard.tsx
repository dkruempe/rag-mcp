import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { ingestSource, testSource } from "../../api/admin";
import type { SourceSummary } from "../../types/api";
import { Button, Dialog, useToast } from "../../components/ui";
import { CheckboxField } from "../../components/forms/Controls";
import { JobMonitor } from "./JobMonitor";

export function IngestWizard({
  source,
  open,
  onClose,
}: {
  source: SourceSummary | null;
  open: boolean;
  onClose: () => void;
}) {
  const [step, setStep] = useState(0);
  const [fullRescan, setFullRescan] = useState(false);
  const [limit, setLimit] = useState(5);
  const [previewChunks, setPreviewChunks] = useState(2);
  const [testJobId, setTestJobId] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const navigate = useNavigate();
  const { showToast } = useToast();

  function reset() {
    setStep(0);
    setTestJobId(null);
    setFullRescan(false);
  }

  async function test() {
    if (!source) {
      return;
    }
    setBusy(true);
    try {
      const job = await testSource(source.id, { limit, previewChunks });
      setTestJobId(job.id);
      setStep(1);
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Source test failed.", "danger");
    } finally {
      setBusy(false);
    }
  }

  async function ingest() {
    if (!source) {
      return;
    }
    setBusy(true);
    try {
      const job = await ingestSource(source.id, fullRescan);
      showToast("Ingest started.", "success");
      onClose();
      reset();
      void navigate(`/admin/jobs/${job.id}`);
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Ingest could not be started.", "danger");
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog
      open={open}
      onDismiss={() => {
        onClose();
        reset();
      }}
      title={`Ingest source${source ? `: ${source.name}` : ""}`}
      description="Test the source first, inspect the result, then start the ingest."
      size="lg"
      footer={
        <>
          <Button
            variant="ghost"
            onClick={() => {
              onClose();
              reset();
            }}
          >
            Close
          </Button>
          {step === 0 && (
            <Button variant="primary" loading={busy} onClick={() => void test()} disabled={!source}>
              Test source
            </Button>
          )}
          {step === 1 && (
            <>
              <Button onClick={() => setStep(0)}>Back</Button>
              <Button variant="primary" loading={busy} onClick={() => void ingest()}>
                Start ingest
              </Button>
            </>
          )}
        </>
      }
    >
      <ol className="wizard-steps">
        <li className={`wizard-step${step === 0 ? " is-active" : ""}`}>1. Configure</li>
        <li className={`wizard-step${step === 1 ? " is-active" : ""}`}>2. Test and preview</li>
        <li className="wizard-step">3. Start ingest</li>
      </ol>
      {step === 0 && (
        <div className="stack">
          <div className="form-grid">
            <label className="field">
              <span className="field-label">Preflight limit</span>
              <input
                className="control"
                type="number"
                min={1}
                max={100}
                value={limit}
                onChange={(event) => setLimit(Number(event.target.value))}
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
                onChange={(event) => setPreviewChunks(Number(event.target.value))}
              />
            </label>
          </div>
          <CheckboxField
            label="Full rescan"
            hint="Re-parse and re-chunk. Use after parser or chunker changes; it is slower."
            checked={fullRescan}
            onChange={setFullRescan}
          />
        </div>
      )}
      {step === 1 && testJobId && (
        <div className="stack">
          <JobMonitor jobId={testJobId} />
          <p className="field-hint">
            Review the job detail above. If the source is reachable and the preview looks sane,
            start the ingest. The ingest uses the same source configuration.
          </p>
        </div>
      )}
    </Dialog>
  );
}

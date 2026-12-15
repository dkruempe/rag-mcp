import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { ingestSource, startJob, testSource } from "../../api/admin";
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
  const [previewJobId, setPreviewJobId] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const navigate = useNavigate();
  const { showToast } = useToast();

  function reset() {
    setStep(0);
    setTestJobId(null);
    setPreviewJobId(null);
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

  async function preview() {
    if (!source) {
      return;
    }
    setBusy(true);
    try {
      const job = await startJob("PREVIEW", {
        source: source.name,
        limit: String(limit),
        previewChunks: String(previewChunks),
      });
      setPreviewJobId(job.id);
      setStep(2);
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Preview failed.", "danger");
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
      description="Configure, test, preview, then start the ingest. Every step uses the existing admin jobs."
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
              <Button variant="primary" loading={busy} onClick={() => void preview()}>
                Run preview
              </Button>
            </>
          )}
          {step === 2 && (
            <>
              <Button onClick={() => setStep(1)}>Back</Button>
              <Button variant="primary" onClick={() => setStep(3)}>
                Continue
              </Button>
            </>
          )}
          {step === 3 && (
            <>
              <Button onClick={() => setStep(2)}>Back</Button>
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
        <li className={`wizard-step${step === 1 ? " is-active" : ""}`}>2. Test</li>
        <li className={`wizard-step${step === 2 ? " is-active" : ""}`}>3. Preview</li>
        <li className={`wizard-step${step === 3 ? " is-active" : ""}`}>4. Start ingest</li>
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
            The test checks reachability and parses sample documents. Review the detail, then run a
            chunk preview.
          </p>
        </div>
      )}
      {step === 2 && previewJobId && (
        <div className="stack">
          <JobMonitor jobId={previewJobId} />
          <p className="field-hint">
            The preview reads and parses without writing to Derby or Lucene. If it looks sane,
            continue to the ingest confirmation.
          </p>
        </div>
      )}
      {step === 3 && (
        <div className="stack">
          <p>
            Start ingesting <strong>{source?.name}</strong>
            {fullRescan ? " with a full rescan." : " incrementally."}
          </p>
          <p className="field-hint">
            The job runs in this JVM and can be observed on the job page. Do not restart serve while
            an index or embedding step is active.
          </p>
        </div>
      )}
    </Dialog>
  );
}

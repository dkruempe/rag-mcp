import { useState } from "react";
import type { FormEvent } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { fetchSource, saveSource, testSource, ingestSource } from "../../api/admin";
import type { SourceView } from "../../types/api";
import { useApi } from "../../hooks/useApi";
import { clearApiCache } from "../../api/client";
import { Button, Card, ErrorState, LoadingState, useToast } from "../../components/ui";
import { CheckboxField, SelectField, TextAreaField } from "../../components/forms/Controls";
import { PageHeader } from "../../components/layout/PageHeader";

const KINDS = [
  "PDF_DIR",
  "HTML_DIR",
  "DOC_DIR",
  "GIT_REPO",
  "CONFLUENCE",
  "PUBLIC_WEB",
  "SITE_CRAWL",
  "IBM_DOCS",
];

function defaults(): SourceView {
  return {
    source: {
      id: 0,
      kind: "PDF_DIR",
      name: "",
      baseUri: "",
      licenseTag: "",
      configJson: "{}",
      enabled: true,
      lastSyncAt: null,
    },
    config: { lang: "en", recursive: true },
  };
}

export function AdminSourceFormPage() {
  const { sourceId = "new" } = useParams();
  const view = useApi(`admin:source:${sourceId}`, (signal) =>
    sourceId === "new" ? Promise.resolve(defaults()) : fetchSource(sourceId, signal),
  );

  if (view.loading && !view.data) {
    return <LoadingState label="Loading source…" />;
  }
  if (view.error || !view.data) {
    return <ErrorState title="Source unavailable">{view.error}</ErrorState>;
  }
  return <SourceEditor view={view.data} isNew={sourceId === "new"} />;
}

function SourceEditor({ view, isNew }: { view: SourceView; isNew: boolean }) {
  const [kind, setKind] = useState(view.source.kind);
  const [name, setName] = useState(view.source.name);
  const [baseUri, setBaseUri] = useState(view.source.baseUri);
  const [licenseTag, setLicenseTag] = useState(view.source.licenseTag);
  const [product, setProduct] = useState(view.config.product ?? "");
  const [version, setVersion] = useState(view.config.version ?? "");
  const [lang, setLang] = useState(view.config.lang ?? "en");
  const [recursive, setRecursive] = useState(Boolean(view.config.recursive));
  const [configJson, setConfigJson] = useState(view.source.configJson || "{}");
  const [enabled, setEnabled] = useState(view.source.enabled);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const navigate = useNavigate();
  const { showToast } = useToast();

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const saved = await saveSource({
        id: isNew ? null : view.source.id,
        kind,
        name,
        baseUri,
        licenseTag,
        product,
        version,
        lang,
        recursive,
        configJson,
        enabled,
      });
      clearApiCache();
      showToast("Source saved.", "success");
      void navigate(`/admin/sources/${saved.id}`, { replace: true });
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Save failed.");
    } finally {
      setBusy(false);
    }
  }

  async function runTest() {
    if (isNew) {
      return;
    }
    setBusy(true);
    try {
      const job = await testSource(view.source.id, { limit: 5, previewChunks: 2 });
      showToast("Source test started.", "success");
      void navigate(`/admin/jobs/${job.id}`);
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Test failed.", "danger");
    } finally {
      setBusy(false);
    }
  }

  async function runIngest(fullRescan: boolean) {
    if (isNew) {
      return;
    }
    setBusy(true);
    try {
      const job = await ingestSource(view.source.id, fullRescan);
      showToast("Ingest started.", "success");
      void navigate(`/admin/jobs/${job.id}`);
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Ingest failed.", "danger");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin · Sources"
        title={isNew ? "Add a source" : `Edit ${view.source.name}`}
        lead="Name and kind are immutable after creation. Structured fields are merged into the JSON configuration."
        actions={
          <Button
            onClick={() => {
              void navigate("/admin/sources");
            }}
          >
            Back to sources
          </Button>
        }
      />
      <Card title="Source configuration">
        <form
          className="stack"
          onSubmit={(event) => {
            void save(event);
          }}
        >
          <div className="form-grid">
            <SelectField
              label="Kind"
              value={kind}
              onChange={(event) => setKind(event.target.value)}
              disabled={!isNew}
              options={KINDS.map((value) => ({ value, label: value }))}
            />
            <label className="field">
              <span className="field-label">Name</span>
              <input
                className="control"
                value={name}
                onChange={(event) => setName(event.target.value)}
                required
                disabled={!isNew}
              />
            </label>
            <label className="field">
              <span className="field-label">Base URI / path</span>
              <input
                className="control"
                value={baseUri}
                onChange={(event) => setBaseUri(event.target.value)}
              />
            </label>
            <label className="field">
              <span className="field-label">License tag</span>
              <input
                className="control"
                value={licenseTag}
                onChange={(event) => setLicenseTag(event.target.value)}
                required
              />
            </label>
            <label className="field">
              <span className="field-label">Product</span>
              <input
                className="control"
                value={product}
                onChange={(event) => setProduct(event.target.value)}
              />
            </label>
            <label className="field">
              <span className="field-label">Version</span>
              <input
                className="control"
                value={version}
                onChange={(event) => setVersion(event.target.value)}
              />
            </label>
            <label className="field">
              <span className="field-label">Language</span>
              <input
                className="control"
                value={lang}
                onChange={(event) => setLang(event.target.value)}
              />
            </label>
            <CheckboxField label="Recursive" checked={recursive} onChange={setRecursive} />
            <CheckboxField label="Enabled" checked={enabled} onChange={setEnabled} />
          </div>
          <TextAreaField
            label="Advanced configuration (JSON)"
            hint="Unknown keys are preserved by the backend. product, version, lang and recursive are merged from the fields above."
            value={configJson}
            onChange={(event) => setConfigJson(event.target.value)}
            rows={12}
          />
          {error && (
            <p className="field-error" role="alert">
              {error}
            </p>
          )}
          <div className="form-actions">
            <Button type="submit" variant="primary" loading={busy}>
              Save source
            </Button>
            {!isNew && (
              <>
                <Button type="button" onClick={() => void runTest()} loading={busy}>
                  Test source
                </Button>
                <Button type="button" onClick={() => void runIngest(false)} loading={busy}>
                  Start ingest
                </Button>
                <Button
                  type="button"
                  variant="danger"
                  onClick={() => void runIngest(true)}
                  loading={busy}
                >
                  Full rescan
                </Button>
              </>
            )}
          </div>
        </form>
      </Card>
      <Card
        title="How this source is used"
        description="The wizard on the sources page tests, previews and starts an ingest in one flow."
      >
        <p className="field-hint">
          A full rescan bypasses the SHA-256 skip and re-parses/re-chunks every document. Use it
          after parser or chunker changes; it is slower and more expensive.
        </p>
      </Card>
    </div>
  );
}

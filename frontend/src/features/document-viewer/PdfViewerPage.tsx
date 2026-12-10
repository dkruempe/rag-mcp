import { useState } from "react";
import { Link, useParams, useSearchParams } from "react-router-dom";
import { fetchPdfInfo } from "../../api/public";
import { useApi } from "../../hooks/useApi";
import { ErrorState, LoadingState, StatusBadge } from "../../components/ui";

export function PdfViewerPage({ full = false }: { full?: boolean }) {
  const { docId = "" } = useParams();
  const [params, setParams] = useSearchParams();
  const page = Math.max(1, Number(params.get("page") ?? 1) || 1);
  const mode = params.get("mode") === "pdf" ? "pdf" : "image";
  const fullMode = full || params.get("full") === "1";
  const [zoom, setZoom] = useState(2);
  const [failed, setFailed] = useState(false);
  const pdf = useApi(`pdf:${docId}`, (signal) => fetchPdfInfo(docId, signal));

  if (pdf.loading && !pdf.data) {
    return <LoadingState label="Checking the PDF…" />;
  }
  if (pdf.error || !pdf.data) {
    return (
      <ErrorState
        title="PDF unavailable"
        action={
          <Link className="button secondary" to={`/document/${docId}`}>
            Back to document
          </Link>
        }
      >
        {pdf.error ?? "This document has no stored PDF original."}
      </ErrorState>
    );
  }
  if (!pdf.data.available) {
    return (
      <ErrorState
        title="No PDF original"
        action={
          <Link className="button secondary" to={`/document/${docId}`}>
            Back to document
          </Link>
        }
      >
        This document was not ingested from a PDF file.
      </ErrorState>
    );
  }

  const pages = pdf.data.pageCount;
  const previous = Math.max(1, page - 1);
  const next = pages ? Math.min(pages, page + 1) : page + 1;

  function go(nextPage: number) {
    const target = new URLSearchParams(params);
    target.set("page", String(Math.max(1, pages ? Math.min(pages, nextPage) : nextPage)));
    setParams(target);
    setFailed(false);
  }

  function setMode(nextMode: "image" | "pdf") {
    const target = new URLSearchParams(params);
    if (nextMode === "pdf") {
      target.set("mode", "pdf");
    } else {
      target.delete("mode");
    }
    setParams(target);
    setFailed(false);
  }

  return (
    <div className={`pdf-viewer${fullMode ? " is-full" : ""}`}>
      <header className="card">
        <div className="result-doc-header">
          <div>
            <p className="eyebrow">PDF viewer · Document {docId}</p>
            <h1>Page-wise original</h1>
            <div className="hit-meta">
              <StatusBadge status="PDF" tone="info" />
              <span>
                Page {page}
                {pages ? ` of ${pages}` : ""}
              </span>
              <span>Page-wise rendering avoids loading a huge PDF at once.</span>
            </div>
          </div>
          <div className="result-doc-actions">
            <Link className="button secondary" to={`/document/${docId}`}>
              Back to document
            </Link>
            <a
              className="button ghost"
              href={`/document/${docId}/pdf`}
              target="_blank"
              rel="noopener"
            >
              Full PDF
            </a>
          </div>
        </div>
      </header>

      <div className="pdf-toolbar">
        <div className="cluster">
          <button
            className="button secondary"
            type="button"
            onClick={() => go(previous)}
            disabled={page <= 1}
          >
            Previous
          </button>
          <button
            className="button secondary"
            type="button"
            onClick={() => go(next)}
            disabled={Boolean(pages && page >= pages)}
          >
            Next
          </button>
          <form
            className="pdf-toolbar"
            onSubmit={(event) => {
              event.preventDefault();
              const value = Number(new FormData(event.currentTarget).get("page") ?? page);
              go(value);
            }}
          >
            <label className="field">
              <span className="field-label">Page</span>
              <input
                className="control pdf-page-input"
                type="number"
                name="page"
                min={1}
                max={pages ?? undefined}
                defaultValue={page}
              />
            </label>
            <button className="button secondary" type="submit">
              Go
            </button>
          </form>
        </div>
        <div className="cluster" role="group" aria-label="Viewer options">
          <button
            className="button ghost"
            type="button"
            onClick={() => setMode("image")}
            aria-pressed={mode === "image"}
          >
            Image
          </button>
          <button
            className="button ghost"
            type="button"
            onClick={() => setMode("pdf")}
            aria-pressed={mode === "pdf"}
          >
            PDF page
          </button>
          {mode === "image" && (
            <>
              <button
                className="button ghost"
                type="button"
                onClick={() => setZoom(1)}
                aria-pressed={zoom === 1}
              >
                Small
              </button>
              <button
                className="button ghost"
                type="button"
                onClick={() => setZoom(2)}
                aria-pressed={zoom === 2}
              >
                Fit
              </button>
              <button
                className="button ghost"
                type="button"
                onClick={() => setZoom(3)}
                aria-pressed={zoom === 3}
              >
                Large
              </button>
            </>
          )}
        </div>
      </div>

      <div className={`pdf-stage pdf-zoom-${zoom}`}>
        {mode === "pdf" ? (
          <iframe
            className="pdf-page-frame"
            src={`/document/${docId}/pdf/page/${page}`}
            title={`Document ${docId}, page ${page}`}
          />
        ) : failed ? (
          <ErrorState title="Page could not be rendered">
            The page image endpoint returned an error. Try the full PDF or another page.
          </ErrorState>
        ) : (
          <img
            className="pdf-page-image"
            src={`/document/${docId}/pdf/page/${page}/image`}
            alt={`Document ${docId}, page ${page}`}
            onError={() => setFailed(true)}
          />
        )}
      </div>
    </div>
  );
}

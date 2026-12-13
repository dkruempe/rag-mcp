import { useEffect, useState } from "react";
import { Link, useParams, useSearchParams } from "react-router-dom";
import { fetchPdfInfo, fetchPdfOutline } from "../../api/public";
import { useApi } from "../../hooks/useApi";
import { useAnnounce } from "../../app/LiveRegion";
import { formatNumber } from "../../utils/format";
import { Callout, ErrorState, LoadingState, StatusBadge } from "../../components/ui";

export function PdfViewerPage({ full = false }: { full?: boolean }) {
  const { docId = "" } = useParams();
  const [params, setParams] = useSearchParams();
  const requestedPage = Math.max(1, Number(params.get("page") ?? 1) || 1);
  const mode = params.get("mode") === "pdf" ? "pdf" : "image";
  const fullMode = full || params.get("full") === "1";
  const [zoom, setZoom] = useState(2);
  const [failed, setFailed] = useState(false);
  const [imageLoading, setImageLoading] = useState(mode === "image");
  const pdf = useApi(`pdf:${docId}`, (signal) => fetchPdfInfo(docId, signal));
  const outline = useApi(`pdf-outline:${docId}`, (signal) => fetchPdfOutline(docId, signal));
  const announce = useAnnounce();

  const pages = pdf.data?.pageCount ?? null;
  const page = pages ? Math.min(requestedPage, pages) : requestedPage;

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- reset the stage for a new page
    setFailed(false);
    setImageLoading(mode === "image");
  }, [page, mode]);

  useEffect(() => {
    if (pdf.data?.available) {
      announce(`PDF page ${page}${pages ? ` of ${pages}` : ""}.`);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- announce on page changes
  }, [page]);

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

  const previous = Math.max(1, page - 1);
  const next = pages ? Math.min(pages, page + 1) : page + 1;
  const bookmarks = outline.data?.entries ?? [];
  const outOfRange = pages != null && requestedPage > pages;

  function go(targetPage: number, replace = false) {
    const target = new URLSearchParams(params);
    target.set("page", String(Math.max(1, pages ? Math.min(pages, targetPage) : targetPage)));
    setParams(target, { replace });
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
                {pages ? ` of ${formatNumber(pages)}` : ""}
              </span>
              <span>
                Page-wise rendering avoids loading a huge PDF at once; each page is fetched on
                demand.
              </span>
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
              title="Opens the entire PDF file in a new tab (large documents may be slow)."
            >
              Full PDF (entire file)
            </a>
          </div>
        </div>
      </header>

      {outOfRange && (
        <Callout tone="warning" title={`Page ${requestedPage} does not exist`}>
          This PDF has {formatNumber(pages ?? 0)} pages. The viewer opened the last page instead.
          <div className="cluster">
            <button className="button secondary" type="button" onClick={() => go(1)}>
              Go to page 1
            </button>
            <button className="button ghost" type="button" onClick={() => go(pages ?? 1)}>
              Go to the last page
            </button>
          </div>
        </Callout>
      )}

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
            className="pdf-page-form"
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
                value={page}
                onChange={(event) => {
                  const value = Number(event.target.value);
                  if (Number.isFinite(value)) {
                    go(value, true);
                  }
                }}
              />
            </label>
            <button className="button secondary" type="submit">
              Go
            </button>
          </form>
          {bookmarks.length > 0 && (
            <label className="field pdf-chapter-field">
              <span className="field-label">Chapter</span>
              <select
                className="control"
                value=""
                onChange={(event) => {
                  const value = Number(event.target.value);
                  if (value > 0) {
                    go(value);
                  }
                }}
              >
                <option value="">Jump to a bookmark…</option>
                {bookmarks.map((entry, index) => (
                  <option key={`${entry.page}-${index}-${entry.title}`} value={entry.page}>
                    {"\u00A0".repeat(Math.min(6, entry.level - 1) * 2)}
                    {entry.title} (p. {entry.page})
                  </option>
                ))}
              </select>
            </label>
          )}
        </div>
        <div className="cluster" role="group" aria-label="Viewer options">
          <button
            className="button ghost"
            type="button"
            onClick={() => setMode("image")}
            aria-pressed={mode === "image"}
            title="Rendered page image (fast, no text selection)"
          >
            Image
          </button>
          <button
            className="button ghost"
            type="button"
            onClick={() => setMode("pdf")}
            aria-pressed={mode === "pdf"}
            title="Original PDF page with text selection"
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
                title="Small: fits narrow screens without horizontal scrolling"
              >
                Small
              </button>
              <button
                className="button ghost"
                type="button"
                onClick={() => setZoom(2)}
                aria-pressed={zoom === 2}
                title="Fit: readable default width"
              >
                Fit
              </button>
              <button
                className="button ghost"
                type="button"
                onClick={() => setZoom(3)}
                aria-pressed={zoom === 3}
                title="Large: maximum detail"
              >
                Large
              </button>
            </>
          )}
        </div>
      </div>

      {pages != null && pages > 1 && (
        <div className="pdf-slider">
          <label htmlFor="pdf-page-slider">Page position</label>
          <input
            id="pdf-page-slider"
            type="range"
            min={1}
            max={pages}
            value={page}
            onChange={(event) => go(Number(event.target.value), true)}
          />
          <span className="field-hint">
            {formatNumber(page)} / {formatNumber(pages)}
          </span>
        </div>
      )}

      {outline.data && outline.data.available && bookmarks.length === 0 && (
        <Callout tone="info" title="No bookmarks in the source PDF">
          This file does not contain an outline. Use the page control or the position slider; no
          chapter structure is invented.
        </Callout>
      )}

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
          <>
            {imageLoading && <LoadingState label={`Rendering page ${page}…`} />}
            <img
              className="pdf-page-image"
              src={`/document/${docId}/pdf/page/${page}/image`}
              alt={`Document ${docId}, page ${page}`}
              onLoad={() => setImageLoading(false)}
              onError={() => {
                setImageLoading(false);
                setFailed(true);
              }}
              hidden={imageLoading}
            />
          </>
        )}
      </div>
    </div>
  );
}

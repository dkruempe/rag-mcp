import { useEffect, useState } from "react";
import { Link, useLocation, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { fetchDocument, fetchPdfOutline } from "../../api/public";
import { useApi } from "../../hooks/useApi";
import { useAnnounce } from "../../app/LiveRegion";
import { documentReaderUrl, formatNumber } from "../../utils/format";
import { Callout, ErrorState, LoadingState, StatusBadge } from "../../components/ui";
import { ChunkBody } from "../../components/tables/ChunkBody";
import { CopyButton } from "../../components/feedback/CopyButton";

const INITIAL_FIGURES = 24;
const INITIAL_BOOKMARKS = 60;
const HASH_LINES = /^#L(\d+)(?:-L?(\d+))?$/;
const HASH_CHUNK = /^#chunk-(\d+)$/;

function pageFromPath(path: string): number | null {
  const match = /\/page-(\d+)(?:\/|$)/.exec(path);
  return match ? Number(match[1]) : null;
}

/** Maps a legacy {@code #L10-L20} / {@code #chunk-123} hash to reader params. */
function focusFromHash(hash: string): { chunk: string; lines: string } {
  const chunkMatch = HASH_CHUNK.exec(hash);
  if (chunkMatch) {
    return { chunk: chunkMatch[1], lines: "" };
  }
  const lineMatch = HASH_LINES.exec(hash);
  if (lineMatch) {
    const start = lineMatch[1];
    const end = lineMatch[2] ?? start;
    return { chunk: "", lines: `${start}-${end}` };
  }
  return { chunk: "", lines: "" };
}

export function DocumentPage() {
  const { docId = "" } = useParams();
  const navigate = useNavigate();
  const location = useLocation();
  const fromSearchState =
    typeof (location.state as { fromSearch?: unknown } | null)?.fromSearch === "string"
      ? (location.state as { fromSearch: string }).fromSearch
      : null;
  const fromSearch = fromSearchState ?? "/search";
  const [params, setParams] = useSearchParams();
  const section = params.get("section") ?? "";
  const hashFocus = focusFromHash(location.hash);
  const chunk = params.get("chunk") ?? hashFocus.chunk;
  const lines = params.get("lines") ?? hashFocus.lines;
  const focusRequested = chunk !== "" || lines !== "";
  const key = `document:${docId}:${section}:${chunk}:${lines}`;
  const documentState = useApi(key, (signal) =>
    fetchDocument(docId, { section, chunk, lines }, signal),
  );
  const pdfOutline = useApi(`pdf-outline:${docId}`, (signal) => fetchPdfOutline(docId, signal));
  const [assetLimit, setAssetLimit] = useState(INITIAL_FIGURES);
  const [bookmarkExpanded, setBookmarkExpanded] = useState(false);
  const announce = useAnnounce();

  const data = documentState.data;
  const selected = data?.selectedChunkId ?? null;

  useEffect(() => {
    if (selected == null || data?.focusFound === false) {
      return;
    }
    const element = document.getElementById(`chunk-${selected}`);
    if (!element) {
      return;
    }
    element.setAttribute("tabindex", "-1");
    const reduceMotion = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
    element.scrollIntoView({ block: "center", behavior: reduceMotion ? "auto" : "smooth" });
    element.focus({ preventScroll: true });
    const chunkMeta =
      data?.standaloneChunk?.id === selected
        ? data.standaloneChunk
        : data?.sections.flatMap((detail) => detail.chunks).find((item) => item.id === selected);
    const heading = data?.sections.find((detail) =>
      detail.chunks.some((item) => item.id === selected),
    )?.section.headingPath;
    const parts = [`Cited passage ${selected}`];
    if (heading) {
      parts.push(`in ${heading}`);
    }
    if (chunkMeta) {
      parts.push(`lines L${chunkMeta.lineStart}–L${chunkMeta.lineEnd}`);
      if (chunkMeta.pageFrom) {
        parts.push(`page ${chunkMeta.pageFrom}`);
      }
    }
    announce(`${parts.join(", ")}.`);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- focus once per loaded document page
  }, [selected, data?.document.id, data?.focusFound]);

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- reset view state for a new section
    setAssetLimit(INITIAL_FIGURES);
    setBookmarkExpanded(false);
  }, [docId, section]);

  if (documentState.loading && !documentState.data) {
    return <LoadingState label="Loading document…" />;
  }
  if (documentState.error || !documentState.data) {
    return (
      <ErrorState
        title="Document unavailable"
        action={
          <Link className="button secondary" to="/documents">
            Back to documents
          </Link>
        }
      >
        {documentState.error ?? "The document was not found."}
      </ErrorState>
    );
  }

  const view = documentState.data;
  const assets = [...view.assets].sort((left, right) => {
    const leftPage = pageFromPath(left.logicalPath) ?? 0;
    const rightPage = pageFromPath(right.logicalPath) ?? 0;
    return leftPage - rightPage;
  });
  const visibleAssets = assets.slice(0, assetLimit);
  const bookmarks = pdfOutline.data?.entries ?? [];
  const visibleBookmarks = bookmarkExpanded ? bookmarks : bookmarks.slice(0, INITIAL_BOOKMARKS);
  const historyIndex = (window.history.state as { idx?: number } | null)?.idx ?? 0;
  const canGoBack = typeof window !== "undefined" && historyIndex > 0;
  const focusChunk =
    selected == null
      ? null
      : view.standaloneChunk?.id === selected
        ? view.standaloneChunk
        : (view.sections.flatMap((detail) => detail.chunks).find((item) => item.id === selected) ??
          null);
  const pdfPage = focusChunk?.pageFrom ?? 1;
  const sourceStart = focusChunk?.sourceLineStart ?? focusChunk?.lineStart ?? null;
  const sourceEnd = focusChunk?.sourceLineEnd ?? focusChunk?.lineEnd ?? null;
  const sourceHref =
    sourceStart != null && sourceEnd != null
      ? `/document/${docId}/source?highlight=L${sourceStart}-L${sourceEnd}`
      : `/document/${docId}/source`;
  const focusMissing = focusRequested && view.focusFound === false;

  function selectSection(ordinal: number) {
    const next = new URLSearchParams(params);
    next.set("section", String(ordinal));
    next.delete("chunk");
    next.delete("lines");
    setParams(next);
  }

  return (
    <div className="stack">
      <header className="card">
        <div className="result-doc-header">
          <div>
            <p className="eyebrow">
              Document <code>{view.document.id}</code> ·{" "}
              {view.document.product || "unknown product"}
            </p>
            <h1>{view.document.title || `Document ${view.document.id}`}</h1>
            <p className="doc-byline">{view.document.uri || "no URI recorded"}</p>
            <div className="hit-meta">
              <StatusBadge status={view.document.status} />
              {view.document.lang && <span>{view.document.lang}</span>}
              {view.document.licenseTag && <span>{view.document.licenseTag}</span>}
              <span>{formatNumber(view.sections.length)} loaded sections</span>
              {view.pdf.available && view.pdf.pageCount && (
                <span>{formatNumber(view.pdf.pageCount)} PDF pages</span>
              )}
            </div>
          </div>
          <div className="result-doc-actions">
            {canGoBack && (
              <button
                className="button ghost"
                type="button"
                onClick={() => void navigate(-1)}
                aria-label="Back to the previous page"
              >
                Back
              </button>
            )}
            <Link className="button secondary" to={fromSearch}>
              {fromSearchState ? "Back to search" : "Search"}
            </Link>
            {view.pdf.available && (
              <Link className="button secondary" to={`/document/${docId}/pdf/view?page=${pdfPage}`}>
                Open PDF viewer
              </Link>
            )}
            {view.pdf.available && (
              <a
                className="button ghost"
                href={`/document/${docId}/pdf`}
                target="_blank"
                rel="noopener"
              >
                Full PDF
              </a>
            )}
            {view.source.available && (
              <Link className="button secondary" to={sourceHref}>
                Original source
              </Link>
            )}
            <Link className="button ghost" to="/documents">
              All documents
            </Link>
          </div>
        </div>
        <details className="tech-details">
          <summary>Document details</summary>
          <dl className="tech-list">
            <div>
              <dt>Document ID</dt>
              <dd>{view.document.id}</dd>
            </div>
            <div>
              <dt>Product version</dt>
              <dd>{view.document.productVersion || "–"}</dd>
            </div>
            <div>
              <dt>MIME type</dt>
              <dd>{view.document.mime || "–"}</dd>
            </div>
            <div>
              <dt>Token budget per section</dt>
              <dd>{formatNumber(view.maxTokens)}</dd>
            </div>
            <div>
              <dt>URI</dt>
              <dd>{view.document.uri || "–"}</dd>
            </div>
          </dl>
        </details>
      </header>

      {focusMissing && (
        <Callout tone="warning" title="Cited passage not found">
          <p role="status">
            {view.requestedFocus
              ? `The requested ${view.requestedFocus} could not be located in this document.`
              : "The requested passage could not be located in this document."}{" "}
            Showing the document from the beginning.
          </p>
        </Callout>
      )}

      <div className="doc-layout">
        <aside className="outline-card" aria-label="Document outline">
          {view.pdf.available && (
            <section className="pdf-bookmarks" aria-labelledby="pdf-bookmarks-title">
              <h2 id="pdf-bookmarks-title">PDF bookmarks</h2>
              {pdfOutline.loading && !pdfOutline.data ? (
                <p className="field-hint" role="status" aria-busy="true">
                  Loading bookmarks…
                </p>
              ) : bookmarks.length === 0 ? (
                <p className="field-hint">
                  {pdfOutline.error
                    ? "Bookmarks could not be loaded. Open the page viewer to jump by page."
                    : pdfOutline.data?.available
                      ? "The source PDF has no bookmarks. Use the page viewer to jump by page."
                      : "Bookmarks are unavailable for this PDF."}
                </p>
              ) : (
                <>
                  <p className="field-hint">
                    From the original PDF, in document order. Opens the page-wise viewer.
                  </p>
                  <ul className="outline-list bookmark-list">
                    {visibleBookmarks.map((entry, index) => (
                      <li key={`${entry.page}-${index}-${entry.title}`}>
                        <Link
                          className={`outline-link bookmark-level-${Math.min(6, Math.max(1, entry.level))}`}
                          to={`/document/${docId}/pdf/view?page=${entry.page}`}
                        >
                          <span className="bookmark-title">{entry.title}</span>{" "}
                          <span className="bookmark-page">p. {entry.page}</span>
                        </Link>
                      </li>
                    ))}
                  </ul>
                  {bookmarks.length > INITIAL_BOOKMARKS && (
                    <button
                      className="button-link"
                      type="button"
                      onClick={() => setBookmarkExpanded((value) => !value)}
                    >
                      {bookmarkExpanded
                        ? "Show fewer bookmarks"
                        : `Show all ${formatNumber(bookmarks.length)} bookmarks`}
                    </button>
                  )}
                </>
              )}
            </section>
          )}

          <h2>Loaded sections</h2>
          {view.outline.length === 0 ? (
            <p className="field-hint">This document has no sections.</p>
          ) : (
            <ul className="outline-list">
              {view.outline.map((detail) => (
                <li key={detail.section.id}>
                  <button
                    type="button"
                    className={`outline-link${view.selectedSection === detail.section.ordinal ? " is-active" : ""}`}
                    onClick={() => selectSection(detail.section.ordinal)}
                  >
                    {detail.section.headingPath || `Section ${detail.section.ordinal}`}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </aside>

        <div className="stack">
          {view.sections.length === 0 && view.standaloneChunk && (
            <article
              className="section-card"
              id={`chunk-${view.standaloneChunk.id}`}
              tabIndex={selected === view.standaloneChunk.id ? -1 : undefined}
            >
              <div className="chunk-meta">
                <span className="rank-chip">chunk {view.standaloneChunk.id}</span>
                <span className="mono">
                  L{view.standaloneChunk.lineStart}–L{view.standaloneChunk.lineEnd}
                </span>
              </div>
              <ChunkBody
                html={view.standaloneChunk.presentation}
                text={view.standaloneChunk.text}
              />
            </article>
          )}
          {view.sections.map((detail) => (
            <section className="section-card" key={detail.section.id}>
              <div className="section-head">
                <div>
                  <p className="eyebrow">Section {detail.section.ordinal}</p>
                  <h2>{detail.section.headingPath || "Document body"}</h2>
                </div>
                <a
                  className="chunk-anchor"
                  href={`#section-${detail.section.ordinal}`}
                  id={`section-${detail.section.ordinal}`}
                >
                  §{detail.section.ordinal}
                </a>
              </div>
              {detail.chunks.length === 0 ? (
                <p className="field-hint">No chunks in this section.</p>
              ) : (
                detail.chunks.map((chunk) => (
                  <article
                    className={`chunk${selected === chunk.id ? " is-cited" : ""}`}
                    id={`chunk-${chunk.id}`}
                    key={chunk.id}
                    tabIndex={selected === chunk.id ? -1 : undefined}
                  >
                    <div className="chunk-meta">
                      <a className="chunk-anchor" href={`#chunk-${chunk.id}`}>
                        #{chunk.id}
                      </a>
                      <span className="mono">
                        L{chunk.lineStart}–L{chunk.lineEnd}
                      </span>
                      {chunk.pageFrom && (
                        <span>
                          page {chunk.pageFrom}
                          {chunk.pageTo && chunk.pageTo !== chunk.pageFrom
                            ? `–${chunk.pageTo}`
                            : ""}
                        </span>
                      )}
                      <span>{chunk.kind}</span>
                      <span>{formatNumber(chunk.tokenCount)} tokens</span>
                      <CopyButton
                        text={`[${view.document.id}:L${chunk.lineStart}-L${chunk.lineEnd}]`}
                      />
                    </div>
                    <ChunkBody html={chunk.presentation} text={chunk.text} />
                  </article>
                ))
              )}
            </section>
          ))}

          {assets.length > 0 && (
            <details className="section-card figures-card">
              <summary>
                <h2>Figures ({formatNumber(assets.length)})</h2>
                <p className="field-hint">
                  Extracted from the PDF. Images load lazily; expand to inspect them.
                </p>
              </summary>
              <div className="asset-grid">
                {visibleAssets.map((asset, index) => {
                  const page = pageFromPath(asset.logicalPath);
                  const description =
                    asset.description || (page ? `Figure on page ${page}` : `Figure ${index + 1}`);
                  return (
                    <figure className="asset-figure" key={asset.logicalPath}>
                      <img
                        src={`/document/${view.document.id}/asset?path=${encodeURIComponent(asset.logicalPath)}`}
                        alt={description}
                        loading="lazy"
                      />
                      <figcaption>
                        {page ? (
                          <Link to={`/document/${view.document.id}/pdf/view?page=${page}`}>
                            Page {page}
                          </Link>
                        ) : (
                          asset.logicalPath
                        )}
                        {asset.description ? ` · ${asset.description}` : ""}
                      </figcaption>
                    </figure>
                  );
                })}
              </div>
              {assetLimit < assets.length && (
                <button
                  className="button secondary"
                  type="button"
                  onClick={() => setAssetLimit((value) => value + INITIAL_FIGURES)}
                >
                  Show {Math.min(INITIAL_FIGURES, assets.length - assetLimit)} more figures (
                  {formatNumber(assets.length - assetLimit)} remaining)
                </button>
              )}
            </details>
          )}

          {view.sections.length === 0 && !view.standaloneChunk && (
            <Callout tone="info" title="Nothing loaded">
              This document has no readable sections.
              {view.pdf.available && (
                <>
                  {" "}
                  <Link to={`/document/${docId}/pdf/view`}>Open the PDF viewer</Link> to read the
                  original pages.
                </>
              )}
              {view.source.available && (
                <>
                  {" "}
                  <Link to={`/document/${docId}/source`}>Open the original source</Link>.
                </>
              )}
            </Callout>
          )}

          <p className="field-hint">
            Citation links use <code>[doc:lines]</code>. Use{" "}
            <Link to={documentReaderUrl(view.document.id, { chunk: selected ?? undefined })}>
              this document
            </Link>{" "}
            as the canonical location.
          </p>
        </div>
      </div>
    </div>
  );
}

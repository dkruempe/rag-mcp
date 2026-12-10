import { Link, useParams, useSearchParams } from "react-router-dom";
import { fetchDocument } from "../../api/public";
import { useApi } from "../../hooks/useApi";
import { documentReaderUrl } from "../../utils/format";
import { Callout, ErrorState, LoadingState, StatusBadge } from "../../components/ui";
import { ChunkBody } from "../../components/tables/ChunkBody";
import { CopyButton } from "../../components/feedback/CopyButton";

export function DocumentPage() {
  const { docId = "" } = useParams();
  const [params, setParams] = useSearchParams();
  const section = params.get("section") ?? "";
  const chunk = params.get("chunk") ?? "";
  const lines = params.get("lines") ?? "";
  const key = `document:${docId}:${section}:${chunk}:${lines}`;
  const document = useApi(key, (signal) => fetchDocument(docId, { section, chunk, lines }, signal));

  if (document.loading && !document.data) {
    return <LoadingState label="Loading document…" />;
  }
  if (document.error || !document.data) {
    return (
      <ErrorState
        title="Document unavailable"
        action={
          <Link className="button secondary" to="/documents">
            Back to documents
          </Link>
        }
      >
        {document.error ?? "The document was not found."}
      </ErrorState>
    );
  }

  const data = document.data;
  const selected = data.selectedChunkId;
  const assets = data.assets;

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
              Document <code>{data.document.id}</code> ·{" "}
              {data.document.product || "unknown product"}
            </p>
            <h1>{data.document.title || `Document ${data.document.id}`}</h1>
            <p className="doc-byline">{data.document.uri || "no URI recorded"}</p>
            <div className="hit-meta">
              <StatusBadge status={data.document.status} />
              {data.document.lang && <span>{data.document.lang}</span>}
              {data.document.licenseTag && <span>{data.document.licenseTag}</span>}
              <span>{data.sections.length} loaded sections</span>
              <span>{data.maxTokens} token budget</span>
            </div>
          </div>
          <div className="result-doc-actions">
            {data.pdf.available && (
              <Link className="button secondary" to={`/document/${docId}/pdf/view`}>
                Open PDF viewer
              </Link>
            )}
            {data.pdf.available && (
              <a
                className="button ghost"
                href={`/document/${docId}/pdf`}
                target="_blank"
                rel="noopener"
              >
                Full PDF
              </a>
            )}
            {data.source.available && (
              <Link className="button secondary" to={`/document/${docId}/source`}>
                Original source
              </Link>
            )}
            <Link className="button ghost" to="/documents">
              All documents
            </Link>
          </div>
        </div>
      </header>

      <div className="doc-layout">
        <aside className="outline-card" aria-label="Document outline">
          <h2>Outline</h2>
          {data.outline.length === 0 ? (
            <p className="field-hint">This document has no sections.</p>
          ) : (
            <ul className="outline-list">
              {data.outline.map((detail) => (
                <li key={detail.section.id}>
                  <button
                    type="button"
                    className={`outline-link${data.selectedSection === detail.section.ordinal ? " is-active" : ""}`}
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
          {data.sections.length === 0 && data.standaloneChunk && (
            <article className="section-card">
              <div className="chunk-meta">
                <span className="rank-chip">chunk {data.standaloneChunk.id}</span>
                <span className="mono">
                  L{data.standaloneChunk.lineStart}–L{data.standaloneChunk.lineEnd}
                </span>
              </div>
              <ChunkBody
                html={data.standaloneChunk.presentation}
                text={data.standaloneChunk.text}
              />
            </article>
          )}
          {data.sections.map((detail) => (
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
                      <span>{chunk.tokenCount} tokens</span>
                      <CopyButton
                        text={`[${data.document.id}:L${chunk.lineStart}-L${chunk.lineEnd}]`}
                      />
                    </div>
                    <ChunkBody html={chunk.presentation} text={chunk.text} />
                  </article>
                ))
              )}
            </section>
          ))}

          {assets.length > 0 && (
            <section className="section-card">
              <h2>Figures</h2>
              <div className="asset-grid">
                {assets.map((asset) => (
                  <figure className="asset-figure" key={asset.logicalPath}>
                    <img
                      src={`/document/${data.document.id}/asset?path=${encodeURIComponent(asset.logicalPath)}`}
                      alt={asset.description || asset.logicalPath}
                      loading="lazy"
                    />
                    <figcaption>{asset.description || asset.logicalPath}</figcaption>
                  </figure>
                ))}
              </div>
            </section>
          )}

          {data.sections.length === 0 && !data.standaloneChunk && (
            <Callout tone="info" title="Nothing loaded">
              This document has no readable sections. Try opening the original PDF or source.
            </Callout>
          )}

          <p className="field-hint">
            Citation links use <code>[doc:lines]</code>. Use{" "}
            <Link to={documentReaderUrl(data.document.id, { chunk: selected ?? undefined })}>
              this document
            </Link>{" "}
            as the canonical location.
          </p>
        </div>
      </div>
    </div>
  );
}

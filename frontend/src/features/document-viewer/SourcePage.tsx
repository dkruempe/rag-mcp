import { useEffect } from "react";
import { Link, useParams, useSearchParams } from "react-router-dom";
import { fetchSource } from "../../api/public";
import { useApi } from "../../hooks/useApi";
import { Callout, ErrorState, LoadingState } from "../../components/ui";

function parseRange(raw: string): { start: number; end: number } | null {
  const match = /L?(\d+)-L?(\d+)/.exec(raw);
  if (!match) {
    return null;
  }
  const start = Number(match[1]);
  const end = Number(match[2]);
  return start > 0 && end >= start ? { start, end } : null;
}

export function SourcePage() {
  const { docId = "" } = useParams();
  const [params, setParams] = useSearchParams();
  const line = params.get("line") ?? "1";
  const highlight = parseRange(params.get("highlight") ?? "");
  const focusLine = highlight?.start ?? Math.max(1, Number(line) || 1);
  const start = highlight?.start ?? Math.max(1, focusLine - 100);
  const end = highlight?.end ?? start + 199;
  const source = useApi(`source:${docId}:${start}:${end}`, (signal) =>
    fetchSource(docId, { start, end }, signal),
  );

  useEffect(() => {
    const hash = window.location.hash;
    if (hash.startsWith("#L")) {
      const element = document.getElementById(hash.slice(1));
      element?.scrollIntoView({ block: "center" });
    }
  }, [source.data]);

  if (source.loading && !source.data) {
    return <LoadingState label="Loading original source…" />;
  }
  if (source.error || !source.data) {
    return (
      <ErrorState
        title="Source unavailable"
        action={
          <Link className="button secondary" to={`/document/${docId}`}>
            Back to document
          </Link>
        }
      >
        {source.error ?? "No text source is stored for this document."}
      </ErrorState>
    );
  }

  const data = source.data;

  function goToLine(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const value = Math.max(1, Number(new FormData(event.currentTarget).get("line") ?? 1) || 1);
    const next = new URLSearchParams();
    next.set("line", String(value));
    setParams(next);
  }

  function goToWindow(line: number) {
    const next = new URLSearchParams();
    next.set("line", String(Math.max(1, Math.min(data.totalLines, line))));
    setParams(next);
  }

  return (
    <div className="stack">
      <header className="card">
        <div className="result-doc-header">
          <div>
            <p className="eyebrow">Original source · Document {data.document.id}</p>
            <h1>{data.document.title || `Document ${data.document.id}`}</h1>
            <p className="doc-byline">{data.document.uri || "no URI recorded"}</p>
            <div className="hit-meta">
              <span>{data.totalLines} lines</span>
              <span>{data.document.mime || "unknown MIME"}</span>
              <span>
                lines {data.start}–{data.end}
              </span>
            </div>
          </div>
          <div className="result-doc-actions">
            <Link className="button secondary" to={`/document/${docId}`}>
              Back to document
            </Link>
            <a className="button ghost" href={data.rawUrl} target="_blank" rel="noopener">
              Open raw file
            </a>
          </div>
        </div>
      </header>

      <div className="source-toolbar">
        <form className="source-line-form" onSubmit={goToLine}>
          <label className="field">
            <span className="field-label">Go to line</span>
            <input
              className="control pdf-page-input"
              type="number"
              name="line"
              min={1}
              max={Math.max(1, data.totalLines)}
              key={`${data.start}-${focusLine}`}
              defaultValue={focusLine}
            />
          </label>
          <button className="button secondary" type="submit">
            Go
          </button>
        </form>
        <div className="cluster">
          <button
            className="button secondary"
            type="button"
            onClick={() => goToWindow(data.start - 200)}
            disabled={data.start <= 1}
          >
            Previous 200 lines
          </button>
          <button
            className="button secondary"
            type="button"
            onClick={() => goToWindow(data.end + 1)}
            disabled={!data.truncated}
          >
            Next 200 lines
          </button>
        </div>
        <span className="source-hint">
          Line links use <code>#L&lt;n&gt;</code>. Window: lines {data.start}–{data.end} of{" "}
          {data.totalLines}.
        </span>
      </div>

      {data.truncated && (
        <Callout tone="info" title="Showing a window of the source">
          Use “Go to line” or the raw file to inspect the remaining lines.
        </Callout>
      )}

      <section className="card source-card" aria-label="Source lines">
        <ol className="source-lines" start={data.start}>
          {data.lines.map((lineText, index) => {
            const number = data.start + index;
            const highlighted =
              highlight !== null
                ? number >= highlight.start && number <= highlight.end
                : number === focusLine;
            return (
              <li
                id={`L${number}`}
                key={number}
                className={`source-line${highlighted ? " is-highlighted" : ""}`}
              >
                <span className="source-line-number" aria-hidden="true">
                  {number}
                </span>
                <code>{lineText || " "}</code>
              </li>
            );
          })}
        </ol>
      </section>
    </div>
  );
}

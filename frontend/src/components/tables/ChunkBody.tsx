/**
 * The backend stores presentation HTML produced at ingest time by the shared
 * ChunkBodyRenderer. It is the same HTML the server-rendered reader used and
 * every dynamic text block is escaped there. React must not parse AsciiDoc or
 * rebuild tables itself.
 */
export function ChunkBody({ html, text }: { html: string | null; text: string }) {
  if (html) {
    return <div className="chunk-body prose" dangerouslySetInnerHTML={{ __html: html }} />;
  }
  return <pre className="chunk-body chunk-plain">{text}</pre>;
}

# Privacy policy — rag-mcp / kb

`rag-mcp` is a local-first knowledge base. This policy describes the software and the
optional public demo. It does not describe a hosted multi-tenant service.

## Local operation

- Documents, chunks, embeddings, the Lucene index, raw originals, query logs and
  backups are stored under the operator's `KB_HOME`.
- The software sends **no telemetry**, analytics events or usage data to the project or
  to third parties.
- Search and MCP requests run locally; the calling LLM client decides what to do with
  the returned passages.
- Access control is the operator's responsibility: file permissions, the MCP bearer
  token, the optional admin login and a TLS reverse proxy.

## Outbound connections

Outbound HTTP/Git traffic happens only during ingestion, and only for configured
sources (for example IBM Docs, GitHub, Confluence, a documentation sitemap, or a PDF
directory). Connector URLs are configured by the operator. Search does not make
outbound calls.

The optional ONNX model download and release/update checks are explicit operator
actions; they are not background telemetry.

## Logs

The application log contains timestamps, requested modes, query text and document
metadata. Logs stay under `KB_HOME/logs` or the configured `KB_LOG_FILE` and rotate
according to the operator's retention settings. Operators must redact logs before
sharing them publicly.

## Public demo (if one is operated)

A public demo must use the bundled demo corpus only. The reverse proxy may record IP
address, timestamp, requested path and user agent for abuse prevention; queries sent to
the demo may be logged with the same retention as the application log. The demo must
not contain private, licensed or customer documents.

## Data removal

Stop the service and remove `KB_HOME` to delete local data. Backups are ordinary files;
remove them from their backup medium as well. Uninstalling the program keeps user data
unless `rag-mcp uninstall --purge --yes` is used.

## Contact

Open an issue at <https://github.com/dkruempe/rag-mcp/issues> for privacy questions.
Security reports: see [SECURITY.md](SECURITY.md).

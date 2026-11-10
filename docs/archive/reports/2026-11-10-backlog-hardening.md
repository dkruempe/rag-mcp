---
status: archived
updated: 2026-11-10
supersedes: []
---

# Backlog-Härtung Quellen, Confluence, Redaktion, Markdown — Bericht

## Ergebnis

- **Quellennamen** sind global eindeutig. Der Speicher-Key bleibt `(kind, name)`, aber
  `upsert`, `SourceRegistrar` und die Admin-Validierung lehnen einen bereits vergebenen
  Namen mit anderem Kind ab. Ein Altbestand mit doppelten Namen liefert eine
  handlungsfähige Meldung; das Runbook steht in
  [OPERATIONS.md](../../OPERATIONS.md#quellen-name-bereinigen).
- **Confluence** folgt nur same-origin Redirects (maximal 5 Hops), begrenzt
  Response-Bodies auf 64 MiB, kappt `Retry-After` und schreibt weder Tokens noch
  Query-Strings oder Response-Bodies in persistierte Skip-Gründe.
- **Dashboard und MCP** geben `baseUri` ohne Userinfo, Query und Fragment aus; lokale
  Pfade bleiben unverändert. Die Admin-Ansicht bleibt vollständig, damit die Quelle
  editierbar ist.
- **Markdown** verliert bei CRLF-Front-Matter, Listeneinrückungen und Inline-Endtags
  keine Inhalte und erzeugt kein Template-Rauschen; Fences innerhalb von Listenitems
  bleiben Code. `docs/**` matcht über die `/**`-Regel in `SourceGlobs` auch das
  Verzeichnis `docs` selbst (Include- und Exclude-Globs); ein blankes `index` bleibt
  segmentgebunden.
- **Leere, redirect- und heading-only Markdown-Stubs** werden als zero-chunk
  `ChangedDocument` behandelt: Der neue Hash wird gespeichert, alte Sections/Chunks
  werden gelöscht, der nächste Lauf ist unverändert. Das erzeugt kein `FAILED` und
  bricht nicht am Skip-Limit ab.
- **Home Assistant** ist vollständig ingestiert; die erste HA-Eval-Baseline ist gemessen
  und steht in [SEARCH.md](../../SEARCH.md#evaluation).

## Nachweise

- `mvn -B -ntp test` -> `Tests run: 1630, Failures: 0, Errors: 0, Skipped: 11`
  (182 Klassen), BUILD SUCCESS.
- HA-Voll-Ingest (`home-assistant-docs`, Branch `current`, Commit
  `f7e0841f1ce2c7139a29abc4bf681d5a9bddd04e`): 3 608 Kandidaten/Dokumente aktiv,
  0 `FAILED`, 0 Skips nach dem Retry, 25 462 Chunks, 24 614 Sections, 25 445 embedded
  vectors, `embedding_coverage_ratio=1.0`; `doctor` meldet READY, 0 verwaiste
  Embeddings. Der erste Batch lief 2 h 11 min und übersprang 15 redirect-/heading-only
  Stubs; nach dem Parser-Fallback-Fix beendete `--kb.mode=retry-failed` den Rest in
  9,6 s mit 0 Fehlern.
- Eval (`questions-home-assistant.yaml`, hybrid, Top-10): 14/14 gültig, Recall@10 0,571,
  strict Recall@10 0,571, MRR@10 0,403, strict MRR@10 0,403, p50 70 ms, p95 132 ms,
  `section_rate` 0,571, `doc_term_rate` 0,357, `termMatched` 3/3, `citationResolvable` 8.
  `corpus_fingerprint`:
  `25462:3608:7216:8333d284edb82d74c8b96412c11c2dc044c3d6a7467f5f9f36208470f958186a`.
- `scripts/check-docs.sh` -> exit 0, `docs check OK (62 markdown files)` (finaler Lauf
  nach den Doku-Änderungen).

## Review

- Security: PASS.
- Reviewer: final nur Low-Befunde.

Vorbestehende Befunde, die nicht aus diesem Plan stammen (Details unter Offene Punkte):

- `ConfluenceStorageParser`-Regex ist O(n²).
- `PUBLIC_WEB`-Dokument-URI kann einen signierten Query-String für Anzeige und Fetch
  behalten.
- Git-Checkout-Key kollidiert nach dem Sanitizing.
- `www.`-Trust-Erweiterung (same-origin).

## Offene Punkte

- `ConfluenceStorageParser`-Regex ist O(n²) — vorbestehend.
- `PUBLIC_WEB`-Dokument-URI kann einen signierten Query-String für Anzeige und Fetch
  behalten — vorbestehend.
- Git-Checkout-Key kollidiert nach dem Sanitizing — vorbestehend.
- `www.`-Trust-Erweiterung (same-origin) — vorbestehend.

Aus diesem Plan bleibt kein Backlog-Punkt offen.

---
status: active
updated: 2026-12-18
supersedes: []
---

# Archiv

Abgeschlossene, datierte Artefakte. Sie werden **nicht mehr gepflegt** und nicht
inhaltlich korrigiert; Fehler darin bleiben stehen. Gültige Aussagen wandern vor dem
Archivieren in die Referenzdocs, offene Reste in den Backlog von
[../plans/README.md](../plans/README.md).

Dated artifacts are kept in German as the original engineering log; they are not translated.

## Pläne

| Datei | Ergebnis |
|---|---|
| [plans/2026-10-25-usability-roadmap.md](plans/2026-10-25-usability-roadmap.md) | P0–P3, read-only Website und Admin-UI-Kern umgesetzt; P4-Rest/P5 → Backlog |
| [plans/2026-10-25-chunking-phase2.md](plans/2026-10-25-chunking-phase2.md) | WP1 Chunk-Seitenbereiche und WP2 Multi-Heading-Split aktiv; WP3 Budget-Chunking verworfen |
| [plans/2026-10-25-chunking-phase2-implementation.md](plans/2026-10-25-chunking-phase2-implementation.md) | Umsetzung WP1/WP2, WP3 getestet und nicht übernommen |
| [plans/2026-10-25-platform.md](plans/2026-10-25-platform.md) | H2 optional, Docker/Gitea, Laufzeit-Ingestion; Registry-Push blieb ungetestet |
| [plans/2026-10-26-admin-ui.md](plans/2026-10-26-admin-ui.md) | Admin-UI Phase 0–3 umgesetzt; optionale Punkte → Backlog |
| [plans/2026-11-02-usability-ascii-structure.md](plans/2026-11-02-usability-ascii-structure.md) | AsciiDoc-Quellzeilen, vorgerenderte Chunk-Präsentation, Bild-Assets und Quelltext-Viewer umgesetzt; Schema v5 |
| [plans/2026-11-02-ibm-pdf-structure.md](plans/2026-11-02-ibm-pdf-structure.md) | Strukturierte PDF-Chunk-Präsentation für IBM-Handbücher; Grafiken bleiben im PDF-Viewer |
| [plans/2026-11-03-jpx-jpeg2000.md](plans/2026-11-03-jpx-jpeg2000.md) | JPX-Decoding, Schema v7-Diagrammtexte und korrekte Chunk-Zuordnung; 0 JPX-Errors |
| [plans/2026-11-09-source-onboarding-home-assistant.md](plans/2026-11-09-source-onboarding-home-assistant.md) ([Wellenplan](plans/2026-11-09-source-onboarding-home-assistant.waves.md)) | PUBLIC_WEB, Mehrfach-Globs und Markdown-Härtung umgesetzt; HA-Quelle dokumentiert und per Preflight belegt |
| [plans/2026-11-10-backlog-hardening.md](plans/2026-11-10-backlog-hardening.md) ([Wellenplan](plans/2026-11-10-backlog-hardening.waves.md)) | Quellennamen eindeutig, Confluence-/Redaktionsgrenzen, Markdown-Kanten und HA-Baseline umgesetzt |
| [plans/2026-12-08-windows-support.md](plans/2026-12-08-windows-support.md) | Nativer Windows-Installer/CLI (PowerShell 5.1/7), Zip-Release-Asset und CI-Job; alle Jobs grün |
| [plans/2026-12-18-retrieval-quality-wp1.md](plans/2026-12-18-retrieval-quality-wp1.md) | WP1-Retrieval-Qualitätspass: alle Heading-Token-Rerank-Varianten auf Dev-Sets gemessen und verworfen; Kandidat hob Holdout-Retrieval, ließ Strict-Gate aber auf 89,3 % TPR fallen; Defaults unverändert, Reste im Backlog |

## Reviews

| Datei | Ergebnis |
|---|---|
| [reviews/2026-10-31-pdf-extraction.md](reviews/2026-10-31-pdf-extraction.md) | Review der PDF-Extraktion; Befunde flossen in PDF-QUALITY.md |
| [reviews/2026-11-01-chunking-sqlcode.md](reviews/2026-11-01-chunking-sqlcode.md) | Chunking der SQL-Code-Kataloge an Doc 113; Fixes abgeleitet |
| [reviews/2026-11-01-chunking-sqlcode-round2.md](reviews/2026-11-01-chunking-sqlcode-round2.md) | Verifikation der Fixes am neu ingestierten Index |
| [reviews/2026-11-01-passage-rerank.md](reviews/2026-11-01-passage-rerank.md) | Support@1 0,232 → 0,596, p95 4,4 s → Kaskade nötig |
| [reviews/2026-11-01-spring-corpus.md](reviews/2026-11-01-spring-corpus.md) | MRR-Abfall durch Korpuswachstum und Gold-Abdeckung erklärt, nicht durch Code |

## Berichte

| Datei | Ergebnis |
|---|---|
| [reports/2026-10-29-mcp-audit.md](reports/2026-10-29-mcp-audit.md) | 12 Audit-Behauptungen geprüft: 6 halten, 4 falsch, 2 fehldiagnostiziert |
| [reports/2026-10-25-quality-report.md](reports/2026-10-25-quality-report.md) | Gold-Hygiene und Duplikate auf dem alten Index (27 617 Chunks), historischer Vorher-Stand |
| [reports/2026-11-09-source-onboarding-home-assistant.md](reports/2026-11-09-source-onboarding-home-assistant.md) | Umsetzung, Testzahlen, HA-Preflight, Eval-Gate und offene Punkte |
| [reports/2026-11-10-backlog-hardening.md](reports/2026-11-10-backlog-hardening.md) | Härtung belegt: 1 630 Tests grün, HA-Voll-Ingest, erste HA-Baseline (Recall 0,571/MRR 0,403) |

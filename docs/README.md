---
status: active
updated: 2026-11-02
supersedes: []
---

# kb — Dokumentation

`kb` ist eine lokale Wissensbibliothek für technische Dokumentation. Ingestion und Suche
laufen auf einem Rechner, ohne Cloud und ohne externe Dienste. Ein MCP-Server stellt die
Suche LLM-Clients wie OpenCode, Claude Desktop oder IDE-Assistenten bereit.

Dies ist der **einzige** Doku-Hub. Jedes Dokument ist von hier oder vom README seines
Ordners aus erreichbar.

## Die drei Fragen

| Frage | Kurzantwort | Ausführlich |
|---|---|---|
| **Wofür brauche ich das?** | Damit ein LLM Fragen zu Spring, Db2, CICS, COBOL, z/OS oder internen Handbüchern mit prüfbaren Zitaten beantwortet, statt zu raten. | [USAGE.md](USAGE.md#wofür) |
| **Wie verwende ich es?** | `init` → `batch` → `serve` → `connect`; danach `kb_search` im Client oder die read-only Oberfläche unter `http://127.0.0.1:8080/`. | [USAGE.md](USAGE.md) |
| **Wie funktioniert es?** | Spring Batch holt und chunked Dokumente, Derby (oder optional H2) ist das System of Record, Lucene der abgeleitete Suchindex, ein MCP-Server liefert Belege. | [ARCHITECTURE.md](ARCHITECTURE.md) |

## Ordner

| Ordner | Inhalt | Regel |
|---|---|---|
| `docs/` (flach) | Lebende Referenz: Verhalten, das heute gilt | wird gepflegt, nie archiviert |
| [decisions/](decisions/README.md) | Architektur- und Produktentscheidungen | nach Annahme unveränderlich |
| [plans/](plans/README.md) | Laufende Arbeit mit Exit-Kriterium | nur offene Arbeit |
| [archive/](archive/README.md) | Abgeschlossene Pläne, Reviews, Berichte | unveränderlich, datiert |

## Referenz

| Dokument | Inhalt | Zielgruppe |
|---|---|---|
| [USAGE.md](USAGE.md) | Wofür, Voraussetzungen, Schnellstart, Quellen anbinden, Modi, UI, MCP, Konfiguration, Troubleshooting | Anwender, Betrieb |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Systembild, Komponenten, Datenfluss, Derby/Lucene-Konsistenz, Datenmodell, Suchpipeline, ADRs | Entwickler, Architektur |
| [SOURCES.md](SOURCES.md) | Git, HTML/PDF-Verzeichnisse, Confluence, IBM Docs/PDFs, Änderungserkennung, Lizenzhinweise | Anwender, Betrieb |
| [SEARCH.md](SEARCH.md) | Suchmodi, Ranking, Filter, Zitate, Evaluation, Tuning, aktuelle Messwerte | Anwender, Entwicklung |
| [PDF-QUALITY.md](PDF-QUALITY.md) | PDF-Extraktion, Layout-Split, Chunking, verworfene Varianten, Messwerte | Entwicklung |
| [DEVELOPMENT.md](DEVELOPMENT.md) | Build, Tests, Projektstruktur, Schema-Migration, H2-Tests, neue Connectoren/Parser, Debugging | Entwicklung |
| [OPERATIONS.md](OPERATIONS.md) | Backup/Restore (Derby/H2), Rebuild, Logs, Health, Laufzeit-Ingestion | Betrieb |
| [DOCKER.md](DOCKER.md) | Image bauen, Compose, H2-Volume, Healthcheck, Gitea-Registry, Grenzen | Betrieb, Entwicklung |
| [SYNC.md](SYNC.md) | Dev→Prod-Sync per Backup-Bundle, Admin-Upload, Offline-Swap, Rollback | Betrieb |
| [LATENCY.md](LATENCY.md) | Latenzmessungen je Korpus und Modus | Entwicklung |
| [ANNOTATION-GUIDE.md](ANNOTATION-GUIDE.md) | Label-Regeln für Answerability-Gold | Qualität |
| [USABILITY-ASCII-STRUCTURE-PLAN.md](USABILITY-ASCII-STRUCTURE-PLAN.md) | AsciiDoc-Quellzeilen, vorgerenderte Chunk-Präsentation, Bild-Assets und Quelltext-Viewer (Schema v5, umgesetzt) | Produkt, Entwicklung |

## Entscheidungen, Pläne, Archiv

- [decisions/README.md](decisions/README.md) — was entschieden wurde und warum
- [plans/README.md](plans/README.md) — was gerade läuft, mit Exit-Kriterium und Backlog
- [archive/README.md](archive/README.md) — was abgeschlossen ist, mit Ergebnis in einer Zeile
- [../PLAN.md](../PLAN.md) — Zielbild und Historie (Anhänge A–J); bei Widerspruch gelten
  Code, `application.yml` und die Referenzdocs oben

## Empfohlene Lesepfade

**Ich will es nur benutzen**
1. [USAGE.md → Schnellstart](USAGE.md#schnellstart-in-fünf-minuten)
2. [USAGE.md → Quellen anbinden](USAGE.md#quellen-anbinden) bzw. [SOURCES.md](SOURCES.md)
3. [SEARCH.md → Suchmodi und Zitate](SEARCH.md#suchmodi)

**Ich will es betreiben**
1. [USAGE.md → Modi](USAGE.md#modi)
2. [OPERATIONS.md](OPERATIONS.md) (Backup, Restore, Logs, Health)
3. [DOCKER.md](DOCKER.md) (Container, Volume, Registry) bzw.
   [USAGE.md → Troubleshooting](USAGE.md#troubleshooting)

**Ich will es verstehen oder erweitern**
1. [ARCHITECTURE.md](ARCHITECTURE.md)
2. [SEARCH.md](SEARCH.md)
3. [DEVELOPMENT.md](DEVELOPMENT.md)
4. [decisions/README.md](decisions/README.md)

## Begriffe

| Begriff | Bedeutung |
|---|---|
| **Dokument** | Eine logische Seite oder ein Handbuch (`document`). |
| **Abschnitt** | Ein Heading-Knoten (`section`), z. B. „SQL Reference > LOCK TABLE“. |
| **Chunk** | Sucheinheit (`chunk`), 1..n pro Abschnitt. |
| **Zeile** | Normalisierte Zeile im Chunk-Text (`line_start`/`line_end`), die Zitationen und MCP verwenden. Bei textbasierten Quellen zusätzlich die 1-basierte Originalzeile der Datei (`source_line_start`/`source_line_end`); bei PDFs ist der Seitenbereich (`page_from`/`page_to`) prüfbar. |
| **Serve** | Langlebiger Web-/MCP-Prozess (`--kb.mode=serve`). |
| **Batch** | Einmaliger Nicht-Web-Prozess für Ingestion, Rebuild, Backup oder Evaluation. |
| **Zitation** | `[doc_id:Lx-Ly]`, auflösbar über `kb_get_document` und `/document/{docId}#Lx-Ly`. |

## Aktueller Stand

- Ingestion: Git, HTML/PDF-Verzeichnisse, Confluence Data Center/Server, IBM Docs und
  IBM-PDF-Handbücher.
- Persistenz: Derby ist Default (Schema v5); H2 2.3.232 ist optional über `KB_DB_URL`,
  ohne automatische Derby→H2-Migration.
- Suche: BM25 + HNSW, `multilingual-e5-base` (768 dim), RRF, Heading-Vektor-Rerank,
  Produktanker; Cross-Encoder standardmäßig nur für `spring-batch` aktiv; für IBM aus.
- MCP: fünf Lese-Tools plus guarded `kb_ingest`; Laufzeit-Ingestion im `serve`-JVM,
  standardmäßig deaktiviert.
- UI: Website mit Dashboard als Landeseite, Status, Suche und Dokumentleser;
  gemeinsame responsive Shell mit lokalem CSS/JS, Light/Dark-Theme und mobiler Navigation.
  Bei textbasierten Originalen zusätzlich der Quelltext-Viewer
  (`/document/{id}/source?line=N`, `#L<n>`, `/source/raw`) und beim Ingest erfasste Bilder
  über `/document/{id}/asset?path=…`.
  Bei `kb.admin.enabled=true` zusätzlich `/admin` mit Login für Ingestion, Rebuild,
  Backup, Eval, Quellen und Preflight.
- Betrieb: Docker-Image (non-root, `/data`, Healthcheck), Compose mit Derby-Default, H2 optional,
  Gitea-Actions für Test/Build/Registry-Push.
- Qualität: Baseline und Messwerte stehen in [SEARCH.md](SEARCH.md).
- Tests: aktueller Stand in `target/surefire-reports`; die Zahl im README ist maßgeblich.

## Dokumentation pflegen

Regeln, Front-Matter, Naming und Lifecycle stehen in [AGENTS.md](../AGENTS.md#dokumentation).
Prüfen mit `scripts/check-docs.sh`.

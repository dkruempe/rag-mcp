# kb — Dokumentation

`kb` ist eine lokale Wissensbibliothek für technische Dokumentation. Ingestion und Suche
laufen auf einem Rechner, ohne Cloud und ohne externe Dienste. Ein MCP-Server stellt die
Suche LLM-Clients wie OpenCode, Claude Desktop oder IDE-Assistenten bereit.

## Die drei Fragen

| Frage | Kurzantwort | Ausführlich |
|---|---|---|
| **Wofür brauche ich das?** | Damit ein LLM Fragen zu Spring, Db2, CICS, COBOL, z/OS oder internen Handbüchern mit prüfbaren Zitaten beantwortet, statt zu raten. | [USAGE.md](USAGE.md#wofür) |
| **Wie verwende ich es?** | `init` → `batch` → `serve` → `connect`; danach `kb_search` im Client oder die read-only Oberfläche unter `http://127.0.0.1:8080/`. | [USAGE.md](USAGE.md) |
| **Wie funktioniert es?** | Spring Batch holt und chunked Dokumente, Derby ist das System of Record, Lucene der abgeleitete Suchindex, ein MCP-Server liefert Belege. | [ARCHITECTURE.md](ARCHITECTURE.md) |

## Dokumentationslandkarte

| Dokument | Inhalt | Zielgruppe |
|---|---|---|
| [USAGE.md](USAGE.md) | Wofür, Voraussetzungen, Schnellstart, Quellen anbinden, Modi, UI, MCP, Konfiguration, Troubleshooting | Anwender, Betrieb |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Systembild, Komponenten, Datenfluss, Derby/Lucene-Konsistenz, Datenmodell, Suchpipeline, ADRs | Entwickler, Architektur |
| [SOURCES.md](SOURCES.md) | Git, HTML/PDF-Verzeichnisse, Confluence, IBM Docs/PDFs, Änderungserkennung, Lizenzhinweise | Anwender, Betrieb |
| [SEARCH.md](SEARCH.md) | Suchmodi, Ranking, Filter, Zitate, Evaluation (inkl. 29-Fragen-Chunking-Set), Tuning, aktuelle Messwerte | Anwender, Entwicklung |
| [PDF-QUALITY.md](PDF-QUALITY.md) | Analyse der IBM-PDF-Misses, Multi-Heading-Split, finale Metriken, verworfene Varianten | Entwicklung |
| [CHUNKING-PHASE2.md](CHUNKING-PHASE2.md) | Chunking/Parser Phase 2: Seitenbereiche, Multi-Heading-Split, Budget-A/B, Ergebnis und Entscheidung | Entwicklung |
| [CHUNKING-PHASE2-IMPLEMENTATION.md](CHUNKING-PHASE2-IMPLEMENTATION.md) | Umsetzungsplan mit Status, Messbefehlen und Ergebnissen je Arbeitspaket | Entwicklung |
| [DEVELOPMENT.md](DEVELOPMENT.md) | Build, Tests, Projektstruktur, Schema-Migration, neue Connectoren/Parser, Qualitätsrunden, Debugging | Entwicklung |
| [OPERATIONS.md](OPERATIONS.md) | Backup/Restore, Rebuild, Logs, Health, Restore-Drill | Betrieb |
| [USABILITY-ROADMAP.md](USABILITY-ROADMAP.md) | Umgesetzte und offene Usability-Arbeit | Produkt, Entwicklung |
| [../PLAN.md](../PLAN.md) | Zielbild, Architekturentscheidungen, Datenmodell, Qualitätsrunden, Risiken | Architektur, Entwicklung |

## Empfohlene Lesepfade

**Ich will es nur benutzen**
1. [USAGE.md → Schnellstart](USAGE.md#schnellstart-in-fünf-minuten)
2. [USAGE.md → Quellen anbinden](USAGE.md#quellen-anbinden) bzw. [SOURCES.md](SOURCES.md)
3. [SEARCH.md → Suchmodi und Zitate](SEARCH.md#suchmodi)

**Ich will es betreiben**
1. [USAGE.md → Modi](USAGE.md#modi)
2. [OPERATIONS.md](OPERATIONS.md) (Backup, Restore, Logs, Health)
3. [USAGE.md → Troubleshooting](USAGE.md#troubleshooting)

**Ich will es verstehen oder erweitern**
1. [ARCHITECTURE.md](ARCHITECTURE.md)
2. [SEARCH.md](SEARCH.md)
3. [DEVELOPMENT.md](DEVELOPMENT.md)
4. [PLAN.md](../PLAN.md)

## Begriffe

| Begriff | Bedeutung |
|---|---|
| **Dokument** | Eine logische Seite oder ein Handbuch (`document`). |
| **Abschnitt** | Ein Heading-Knoten (`section`), z. B. „SQL Reference > LOCK TABLE“. |
| **Chunk** | Sucheinheit (`chunk`), 1..n pro Abschnitt. |
| **Zeile** | Zeile im normalisierten Text, nicht im PDF-Layout. Bei PDFs ist zusätzlich der Seitenbereich (`page_from`/`page_to`) prüfbar. |
| **Serve** | Langlebiger Web-/MCP-Prozess (`--kb.mode=serve`). |
| **Batch** | Einmaliger Nicht-Web-Prozess für Ingestion, Rebuild, Backup oder Evaluation. |
| **Zitation** | `[doc_id:Lx-Ly]`, auflösbar über `kb_get_document` und `/document/{docId}#Lx-Ly`. |

## Aktueller Stand

- Ingestion: Git, HTML/PDF-Verzeichnisse, Confluence Data Center/Server, IBM Docs und
  IBM-PDF-Handbücher.
- Suche: BM25 + HNSW, `multilingual-e5-base` (768 dim), RRF, Heading-Vektor-Rerank,
  Produktanker; Cross-Encoder optional, standardmäßig aus.
- MCP: fünf Lese-Tools plus guarded `kb_ingest` (standardmäßig deaktiviert).
- UI: read-only Website mit Dashboard als Landeseite, Status, Suche und Dokumentleser;
  gemeinsame responsive Shell mit lokalem CSS/JS, Light/Dark-Theme und mobiler Navigation.
- Qualität: IBM 160 Recall@10 **0,881** / MRR@10 **0,745**; Spring 30 1,000/0,903;
  Chunking-Regressionsset (29 Fragen) 0,966/**0,925**.
- Chunking: IBM-Boilerplate-Filter aktiv; Chunk-Seitenbereiche aktiv (Schema v2, `pages`
  in MCP/UI); **Multi-Heading-Split aktiv** (`kb.ingest.pdf-layout=true`), Budget 500
  ohne Gewinn und aus ([Details](PDF-QUALITY.md), [Phase 2](CHUNKING-PHASE2.md#8-ergebnis-2026-10-25)).
- Tests: **329**, 0 Fehler.

Details und Messwerte: [../PLAN.md](../PLAN.md), [SEARCH.md](SEARCH.md).

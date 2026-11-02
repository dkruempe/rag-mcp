# kb — Dokumentation

`kb` ist eine lokale Wissensbibliothek für technische Dokumentation. Ingestion und Suche
laufen auf einem Rechner, ohne Cloud und ohne externe Dienste. Ein MCP-Server stellt die
Suche LLM-Clients wie OpenCode, Claude Desktop oder IDE-Assistenten bereit.

## Die drei Fragen

| Frage | Kurzantwort | Ausführlich |
|---|---|---|
| **Wofür brauche ich das?** | Damit ein LLM Fragen zu Spring, Db2, CICS, COBOL, z/OS oder internen Handbüchern mit prüfbaren Zitaten beantwortet, statt zu raten. | [USAGE.md](USAGE.md#wofür) |
| **Wie verwende ich es?** | `init` → `batch` → `serve` → `connect`; danach `kb_search` im Client oder die read-only Oberfläche unter `http://127.0.0.1:8080/`. | [USAGE.md](USAGE.md) |
| **Wie funktioniert es?** | Spring Batch holt und chunked Dokumente, Derby (oder optional H2) ist das System of Record, Lucene der abgeleitete Suchindex, ein MCP-Server liefert Belege. | [ARCHITECTURE.md](ARCHITECTURE.md) |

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
| [DEVELOPMENT.md](DEVELOPMENT.md) | Build, Tests, Projektstruktur, Schema-Migration, H2-Tests, Docker/Gitea, neue Connectoren/Parser, Qualitätsrunden, Debugging | Entwicklung |
| [OPERATIONS.md](OPERATIONS.md) | Backup/Restore (Derby/H2), Docker-Volume, Rebuild, Logs, Health, Laufzeit-Ingestion, Restore-Drill | Betrieb |
| [DOCKER.md](DOCKER.md) | Image bauen, Compose, H2-Volume, Healthcheck, Gitea-Registry, Grenzen | Betrieb, Entwicklung |
| [SYNC.md](SYNC.md) | Dev→Prod-Sync per Backup-Bundle, Admin-Upload, Offline-Swap, Rollback | Betrieb |
| [H2-SPIKE.md](H2-SPIKE.md) | H2/SQLite-Verifikation, optionale H2-Implementierung, Entscheidung und offene Punkte | Architektur, Betrieb |
| [PLATFORM-PLAN.md](PLATFORM-PLAN.md) | Status-Snapshot der Plattform- und Qualitätsrunde (historisch, vor Parser-Fix): Gold-Hygiene, H2, Docker, Gitea, Laufzeit-Ingestion | Entwicklung |
| [QUALITY-REPORT.md](QUALITY-REPORT.md) | Gold-Hygiene und IBM-160-Metriken auf dem alten Index (historisch, vor Parser-Fix), Korpus-Duplikate | Entwicklung, Qualität |
| [USABILITY-ROADMAP.md](USABILITY-ROADMAP.md) | Umgesetzte und offene Usability-Arbeit; Admin-UI umgesetzt, Packaging offen | Produkt, Entwicklung |
| [PLAN-SEARCH-QUALITY-2026-11-01.md](PLAN-SEARCH-QUALITY-2026-11-01.md) | Priorisierter Plan aus dem Suchqualitäts-Review: acht Pakete, Worktrees, Hardware- und Merge-Regeln | Produkt, Entwicklung |
| [REVIEW-2026-11-01-SPRING-CORPUS.md](REVIEW-2026-11-01-SPRING-CORPUS.md) | Warum Spring von 0,902 auf 0,795 fiel: 29 neue Dokumente, Gold-Abdeckung, Navigationsseiten | Entwicklung, Qualität |
| [REVIEW-2026-11-01-PASSAGE-RERANK.md](REVIEW-2026-11-01-PASSAGE-RERANK.md) | Passage-Rerank A/B: Top-1-Support 0,232 → 0,596, aber 4,4 s p95; Kaskade nötig | Entwicklung, Qualität |
| [OPTIMIZATION-LOOP.md](OPTIMIZATION-LOOP.md) | Laufender Optimierungs-Loop: Nordstern-Metriken, Experimente, Entscheidungslog, Guardrails | Produkt, Entwicklung |
| [DECISION-PASSAGE-RERANK.md](DECISION-PASSAGE-RERANK.md) | Optionen für die Auslieferung: Flag aus, global, `mode=deep`; Empfehlung und offene Punkte | Produkt, Entwicklung |
| [ADMIN-UI-PLAN.md](ADMIN-UI-PLAN.md) | Plan für Admin-UI im Docker-Betrieb: Jobs, Quellen, Backups, Eval, Sicherheit und Phasen | Produkt, Entwicklung, Betrieb |
| [../PLAN.md](../PLAN.md) | Zielbild, Architekturentscheidungen, Datenmodell, Qualitätsrunden, Risiken | Architektur, Entwicklung |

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
- Persistenz: Derby ist Default (Schema v3); H2 2.3.232 ist optional über `KB_DB_URL`,
  ohne automatische Derby→H2-Migration.
- Suche: BM25 + HNSW, `multilingual-e5-base` (768 dim), RRF, Heading-Vektor-Rerank,
  Produktanker; Cross-Encoder optional, standardmäßig aus.
- MCP: fünf Lese-Tools plus guarded `kb_ingest`; Laufzeit-Ingestion im `serve`-JVM,
  standardmäßig deaktiviert.
- UI: Website mit Dashboard als Landeseite, Status, Suche und Dokumentleser;
  gemeinsame responsive Shell mit lokalem CSS/JS, Light/Dark-Theme und mobiler Navigation.
  Bei `kb.admin.enabled=true` zusätzlich `/admin` mit Login für Ingestion, Rebuild,
  Backup, Eval, Quellen und Preflight.
- Betrieb: Docker-Image (non-root, `/data`, Healthcheck), Compose mit H2-Default,
  Gitea-Actions für Test/Build/Registry-Push.
- Qualität: IBM 160 nach Gold-Hygiene, Parser-Fix, CICS-Alias und Gruppen-Fixes Recall@10 **0,994** /
  MRR@10 **0,870** (strict 0,975/0,856); Spring 30 1,000/0,903;
  Chunking-Regressionsset (29 Fragen) 0,966/**0,888**. Frühere Layout-Messung:
  0,881/0,745.
- Chunking: IBM-Boilerplate-Filter aktiv; Chunk-Seitenbereiche aktiv (Schema v2, `pages`
  in MCP/UI); **Multi-Heading-Split aktiv** (`kb.ingest.pdf-layout=true`), Budget 500
  ohne Gewinn und aus ([Details](PDF-QUALITY.md), [Phase 2](CHUNKING-PHASE2.md#8-ergebnis-2026-10-25)).
- Korpus: 0 exakte Dokument-Duplikate, 0 dokumentübergreifende Chunk-Duplikate; drei
  Intra-Dokument-Paare in Dokument 101 (`SNAPDB`) sind legitim.
- Tests: **438**, 0 Fehler (1 opt-in PDF-Audit wird normal übersprungen).

Details und Messwerte: [../PLAN.md](../PLAN.md), [SEARCH.md](SEARCH.md).

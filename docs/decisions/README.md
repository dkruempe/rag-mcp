---
status: active
updated: 2026-12-01
supersedes: []
---

# Entscheidungen

Eine Entscheidung wird **nach Annahme nicht mehr geändert**. Korrekturen und
Rücknahmen erfolgen als neue Datei mit `supersedes:` auf die alte. Der Code und
`application.yml` bleiben maßgeblich; diese Dateien begründen nur.

Naming: `ADR-NNNN-slug.md` für Architekturentscheidungen, `YYYY-MM-DD-slug.md` für
datierte Produkt-/Qualitätsentscheidungen.

Dated artifacts are kept in German as the original engineering log; they are not translated.

## Index

| Datei | Datum | Status | Kernaussage |
|---|---|---|---|
| [2026-10-25-h2-vs-sqlite.md](2026-10-25-h2-vs-sqlite.md) | 2026-10-25 | accepted | H2 optional implementiert, SQLite verworfen, Derby bleibt Default; keine automatische Migration |
| [2026-10-31-answerability.md](2026-10-31-answerability.md) | 2026-10-31 | accepted | Gate als Kostenentscheidung auf 99 gelabelten Traffic-Queries; mixed-Gate bleibt Default |
| [2026-11-02-passage-rerank.md](2026-11-02-passage-rerank.md) | 2026-11-02 | proposed | Passage-Rerank nur als opt-in `mode=deep`; Default bleibt schnell. Freigabe/Deployment offen |

## Offene Entscheidung

`2026-11-02-passage-rerank.md` ist noch nicht angenommen: Produktionsfreigabe und
Deployment stehen aus. Nach der Freigabe `status: accepted` setzen.

## ADRs aus PLAN.md

Die sieben Architekturentscheidungen (Derby als System of Record, ein JVM-Prozess,
MCP-SDK, RRF, Embeddings, Lucene als Library, BM25 als Baseline) stehen derzeit noch
in [../../PLAN.md §2](../../PLAN.md#2-zentrale-architekturentscheidungen) und werden
im Zuge der PLAN.md-Auflösung hierher überführt.

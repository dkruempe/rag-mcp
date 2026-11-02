---
status: archived
updated: 2026-10-26
supersedes: []
---

# Chunking/Parser Phase 2 — Umsetzungsplan

**Stand:** 2026-10-25
**Bezug:** [CHUNKING-PHASE2.md](2026-10-25-chunking-phase2.md) · [PLAN.md §7.6](../../../PLAN.md#76-chunking-und-parser-phase-1-2026-10-25) · [Anhang I](../../../PLAN.md#anhang-i-chunkingparser-phase-2-2026-10-25)
**Status:** WP1 und WP2 umgesetzt/aktiv; WP3 getestet, nicht übernommen

> **Historischer Snapshot (Stand vor Parser-Fix/Re-Ingest).** Die Ergebnisse unten
> (IBM 160 0,881/0,745, Chunking-MRR 0,925, 329 Tests) sind der Stand **nach** dem
> Multi-Heading-Split, aber **vor** Gold-Hygiene und Parser-Fix. Sie sind kein aktueller
> Vergleichsmaßstab. **Aktuelle Baseline:**
> [PDF-QUALITY.md §10.4](../../PDF-QUALITY.md#104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline)
> (IBM 0,994/0,870; Chunking 0,966/0,888; 438 Tests, lokal verifiziert).
> Die historischen Tabellen bleiben unverändert.

## Ergebnis auf einen Blick

| Paket | Status | Ergebnis |
|---|---|---|
| WP1 Chunk-Seitenbereiche | **umgesetzt/aktiv** (`d39c3bc`) | Schema v2, damals 27 617 Chunks, davon 26 785 mit Seiten, kein Re-Embedding |
| WP2 Layout-Split | **umgesetzt/aktiv** (`5a0169a`) | Multi-Heading-Split; IBM 160 0,825/0,704 → **0,881/0,745**, Chunking MRR 0,834 → **0,925** |
| WP3 Budget 500 | getestet, **nicht übernommen** | Db2-Keyword 0,911 → 0,911, kein Gewinn; Default 350 |
| WP4 Hybrid | **gelaufen** | IBM 0,881/0,745, Spring 1,000/0,903, p95 132 ms |
| WP5 Rollout | entschieden | WP1 + WP2 bleiben an, WP3 aus |

## Reihenfolge

1. Baseline sichern und Bestand messen.
2. **WP1** Chunk-Seitenbereiche (Schema v2, Migration, Index, MCP, UI).
3. **WP2** Layout-Blöcke + Abschnittssplit (Default an, Rollback per Flag).
4. **WP3** Strukturbewusstes Chunking (Tabellen/Code/Listen atomar, Budget 350/500).
5. **WP4** Db2-Keyword-A/B, dann Db2-Hybrid-A/B, dann Regression.
6. **WP5** Rollout oder Rollback + Doku.

## Schritt 0 — Baseline

**Status: erledigt.** Baseline bestätigt: IBM 160 0,825/0,704, Chunking-Set 0,966/0,834,
Spring 30 1,000/0,903.

```bash
# Derby-Backup vor jeder destruktiven Änderung
scripts/kb-backup.sh /tmp/opencode/phase2-baseline

# Baseline IBM 160 + Chunking-Set + Spring
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 --kb.eval.output-dir=data/eval/phase2-baseline-ibm

KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm-chunking.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 --kb.eval.output-dir=data/eval/phase2-baseline-chunking
```

## Schritt 1 — WP1: Chunk-Seitenbereiche

**Status: umgesetzt und aktiv** (Commit `d39c3bc`), keine Ranking-Änderung.

### Schema

`src/main/resources/db/schema.sql`:

```sql
CREATE TABLE chunk (
  ...
  page_from INT,
  page_to   INT
);
```

`DatabaseBootstrap`:

- `CURRENT_SCHEMA_VERSION = 2`.
- `migrateToV2(connection)`:
  - `ALTER TABLE chunk ADD COLUMN page_from INT` / `page_to INT`, nur wenn Spalte fehlt.
  - Backfill:
    ```sql
    UPDATE chunk c
       SET page_from = (SELECT s.page_from FROM section s WHERE s.id = c.section_id),
           page_to   = (SELECT s.page_to   FROM section s WHERE s.id = c.section_id)
     WHERE c.section_id IS NOT NULL
    ```
  - `schema_version` auf 2, Beschreibung `chunk page ranges`.
- Migration idempotent; Bestands-DB bleibt startfähig.
- Fail-fast nur bei `> CURRENT_SCHEMA_VERSION`.

### Domäne und Writer

- `ChunkDraft` + `pageFrom`, `pageTo` (Integer).
- `ChunkRecord` + `pageFrom`, `pageTo`.
- `StructureAwareChunker.toDraft` setzt die Werte aus `NormSection.pageFrom/pageTo`.
- `DocumentIngestWriter` reicht sie an `ChunkRecord` weiter.
- `JdbcChunkRepository` Insert/Select/Mapper erweitern.

### Index und API

- `IndexedChunk` + `pageFrom`, `pageTo`.
- `LuceneFields.PAGE_FROM`, `PAGE_TO`; `LuceneDocumentFactory` als `StoredField`.
- `LuceneSearchIndex.toHit` liest sie.
- `SearchHit` + `pageFrom`, `pageTo`; `pages`-Objekt in MCP/UI.
- `kb_get_document` bleibt Section-basiert; Chunk-Seiten sind die präzisere Trefferangabe.
- Bestehende Zitate `[doc:Lx-Ly]` bleiben; UI ergänzt `S. 412`.

### Tests

- `DatabaseBootstrapTest`: frische DB → v2; v1-DB → Migration + Backfill; doppelte Migration idempotent.
- `JdbcChunkRepositoryTest`: Insert/Read mit Seiten.
- `LuceneSearchIndexTest`: Seitenfelder im Hit.
- MCP-Contract-Test: `pages` vorhanden, `null` wenn unbekannt.
- UI-Test: Seitenanzeige.

### Gate

`mvn test` grün; IBM 160/Chunking unverändert (keine Ranking-Änderung).

### Ergebnis

- Migration idempotent; `schema_version` = 2, Beschreibung `chunk page ranges`.
- Backfill zum Migrationszeitpunkt: **27 781 von 28 613** Chunks mit Seiten; der Rest blieb
  `null` (u. a. HTML-Quellen ohne Seitenmetadaten). Nach dem vollständigen Layout-Re-Ingest:
  **27 617 Chunks, davon 26 785 mit Seiten**.
- Kein Chunk-Hash-Change, kein Re-Embedding; nur Index-Rebuild.

```bash
# Lucene-StoredFields mit den neuen Seitenfeldern aufbauen
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index

# optional: Migration und Backfill per Derby-ij prüfen
ij /tmp/opencode/pages.sql
# select count(*) as total, count(page_from) as with_pages from sa.chunk;
# select version, description from sa.schema_version order by version;
```

Beispiel: LOCK-TABLE-Treffer in Dokument 108 → `S. 1764-1764`.

## Schritt 2 — WP2: Layout-Blöcke + Abschnittssplit

**Status: umgesetzt und aktiv** (Commit `5a0169a`). Der erste Versuch (Split nur am tiefsten
Heading) war flach; der **Multi-Heading-Split** ist die erfolgreiche Variante.
`kb.ingest.pdf-layout=true` ist Default.

### Domäne

- `NormBlock.Heading(String text)` als zusätzlicher sealed-Typ.
  - Chunker überspringt `Heading` (die Section trägt den Titel bereits) oder rendert ihn
    nicht als Body; keine Dopplung.
- `PdfLayoutExtractor` liefert `HEADING`-Blöcke; `PdfDocumentParser.layoutPageBlocks`
  mappt sie auf `NormBlock.Heading`.

### Split

`PdfOutlineParser.assignPageText`:

- Eine Seite wird an **jedem** Outline-Heading geteilt, das auf ihr beginnt – nicht nur am
  tiefsten. `startsByPage` sammelt alle Drafts, die auf der Seite beginnen.
- Für jeden Start wird der passende `NormBlock.Heading` gesucht (normalisiert,
  Präfix-Vergleich); mehrere Starts werden in Outline-Reihenfolge gesplittet.
- Blöcke vor dem ersten Heading → vorheriger Owner (falls vorhanden).
- Blöcke ab dem jeweiligen Heading → der zugehörige Draft.
- Kein Heading gefunden → bisherige Seitenzuordnung (Fallback).
- Der erste Single-Heading-Split (nur tiefster Treffer) ist damit ersetzt; er blieb flach.
- Seitenbereiche der Sections bleiben; Chunks erben sie.

### Flag

- `kb.ingest.pdf-layout=true` ist Default.
- `false` bleibt als Rollback: alter Parser, keine Verhaltensänderung.
- Aktivierung war Teil des vollständigen IBM-Re-Ingests.

### Tests

- Fixture-PDF mit zwei Sections auf einer Seite: Text vor Heading bleibt beim alten
  Abschnitt; Heading-Text erzeugt keinen doppelten Chunk.
- Kein Heading → Fallback.
- LOCK-TABLE-Beispiel: LEAVE-Code nicht mehr im LOCK-TABLE-Chunk.
- `PdfOutlineParserTest` erweitern.

### Gate

Chunking-A/B: Recall/MRR ≥ Baseline; Hybrid und Regression erst bei Gewinn. Das Gate ist
mit dem Multi-Heading-Split erfüllt, mit dem Single-Heading-Split nicht.

### Ergebnis

- `NormBlock.Heading` und Multi-Heading-Split sind implementiert; Text vor dem ersten
  Heading bleibt beim vorherigen Abschnitt. `PdfOutlineParserTest` deckt Split, mehrere
  Starts pro Seite und Fallback ab.
- **Single-Heading-Split (verworfen):** Db2-Keyword-A/B (10 Fragen,
  `questions-ibm-chunking.yaml`, Produkt `db2`): **0,911 → 0,910**. Kein Gewinn.
- **Analyse:** 27/28 IBM-Misses hatten das Gold-Dokument in den Top-10, 0/28 den
  Gold-Abschnitt; 13/28 hatten den Gold-Abschnitt ohne Chunks, weil die Seite komplett dem
  tiefsten Outline-Abschnitt zugeordnet wurde.
- **Multi-Heading-Split (aktiv):** Seite wird an jedem Outline-Heading geteilt; leere
  Geschwister-Abschnitte werden gefüllt. IBM 160 **0,825/0,704 → 0,881/0,745**,
  Chunking-Set MRR **0,834 → 0,925**, Spring unverändert 1,000/0,903.
- Der Layout-Parser ist Default (`true`); der vollständige IBM-Lauf lief hybrid.
- Details: [PDF-QUALITY.md](../../PDF-QUALITY.md).

```bash
# Aktiver Pfad: Layout-Parser ist Default; explizit setzen für den Repro-Lauf
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true --kb.ingest.pdf-layout=true
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index

# Chunking-Set hybrid messen (29 Fragen)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm-chunking.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/layout-all-chunking
```

Rollback: `--kb.ingest.pdf-layout=false` mit `--kb.full-rescan=true`, danach
`--kb.mode=rebuild-index`.

## Schritt 3 — WP3: Strukturbewusstes Chunking

**Status: getestet, nicht übernommen.** Default bleibt 350 Token.

- Tabellen/Code/Listen bleiben atomar (bestehend).
- `Heading`-Blöcke werden nicht gechunkt.
- Prosa-Split bleibt satzbasiert; keine Überlappung in Phase 2.
- `chunk-tokens` bleibt 350; 500 nur als A/B-Variante.
- Page ranges pro Chunk aus der Section; bei Layout-Split exakter.

### A/B

```bash
# Variante A: 350 (Default)
# Variante B: 500
--kb.ingest.chunk-tokens=500
```

Keyword zuerst; nur der Gewinner wird hybrid mit e5-base auf Db2 neu embedded
(`--kb.source=ibm-db2`, `--kb.full-rescan=true`, `rebuild-index`).

### Ergebnis

- Budget **500** gegen **350** auf dem Db2-Subset, keyword: **0,911 → 0,911**.
  Kein Gewinn.
- Kein Hybrid-Lauf (Gate nicht erreicht), kein Re-Embedding; Default bleibt 350.

```bash
# 500-Token-Variante neu ingestieren und indizieren
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.source=ibm-db2 --kb.full-rescan=true --kb.ingest.chunk-tokens=500
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index

# Db2-Subset keyword messen
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=/tmp/opencode/q-db2-chunking.yaml \
  --kb.eval.mode=keyword --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/phase2-db2-500-keyword
```

Danach mit `--kb.ingest.chunk-tokens=350` neu ingestieren und `rebuild-index`.

## Schritt 4 — WP4: Messung

**Status: abgeschlossen.** Der Single-Heading-Split verfehlte das Keyword-Gate; der
Multi-Heading-Split wurde hybrid auf dem vollständigen IBM-Korpus gemessen.

### Db2-Subset

- 10 Fragen aus `questions-ibm-chunking.yaml` (`product: db2`).
- 53 Db2-Fragen aus `questions-ibm.yaml`.
- Vergleich: Baseline vs. Single-Heading-Split vs. Multi-Heading-Split vs. WP3.

### Gates

| Stufe | Gate |
|---|---|
| Chunking-A/B | Recall und MRR ≥ Baseline (messbarer Gewinn) |
| Hybrid | MRR ≥ Baseline + 0,010; p95 ≤ 150 ms |
| IBM 160 | Recall ≥ 0,825; MRR ≥ 0,704 |
| Spring 30 | Recall 1,000; MRR ≥ 0,903 |
| Zitation | Citation resolvable 100 % |

### Ergebnis

| Lauf | Set | Konfiguration | Recall@10 | MRR@10 | Entscheidung |
|---|---|---|---|---|---|
| Phase-1-Baseline | Chunking 29, hybrid | 350 (Default) | 0,966 | 0,834 | Referenz |
| Single-Heading-Split | Db2 10, keyword | 350, Layout an | 1,000 | 0,910 | flach, verworfen |
| **Multi-Heading-Split** | **Chunking 29, hybrid** | **350, Layout Default an** | **0,966** | **0,925** | **aktiv** |
| WP3 | Db2 10, keyword | 500 | 1,000 | 0,911 | kein Gewinn, Default 350 |

- IBM 160: **0,881/0,745** (strict 0,856/0,728), p50 63 ms, p95 132 ms.
- Kategorien IBM: identifier 0,958/0,850; en-natural 0,854/0,688;
  de-paraphrase 0,833/0,735.
- Produkte: db2 0,887/0,804; cics 0,953/0,764; cobol 0,781/0,557; zos 0,875/0,812.
- Spring 30: **1,000/0,903**, p95 132 ms.
- `mvn test`: **329 Tests, 0 Fehler**.
- Citation resolvable 100 % im Db2-Subset und im IBM-160-Lauf (141/141).

## Schritt 4b — Heading-Kontext-Embedding (A/B)

- Neuer opt-in Schalter `kb.embedding.heading-context=false`.
- Passage = `heading_path + "\n" + body`, Cache-Suffix `#ctx`.
- Db2: 10 Fragen 0,835 → 0,844; 53 Fragen 0,783 → **0,775**.
- Gate verfehlt, Default bleibt `false`; der Code bleibt als Experiment.

## Schritt 5 — Rollout/Rollback

**Status: entschieden.** WP1 und WP2 sind aktiv; WP3 bleibt aus.

- Gewinner-Flags in `application.yml` dokumentieren, Default nur bei belegtem Gewinn.
  Ergebnis: `kb.ingest.pdf-layout=true`, `chunk-tokens=350`.
- Alle IBM-Quellen neu ingestieren (`--kb.full-rescan=true`) + `rebuild-index`.
  Ergebnis: voller IBM-Re-Ingest mit Layout-Parser; kein neues Embedding-Modell.
- `scripts/kb-backup.sh` vorher; Restore-Anleitung in `docs/OPERATIONS.md`.
- Doku: `docs/PDF-QUALITY.md`, `docs/SEARCH.md`, `docs/ARCHITECTURE.md`, `PLAN.md`
  Anhang I, README.
- Commit(s) mit Messwerten: `d39c3bc` (WP1 + erster WP2-Code), `5a0169a`
  (Multi-Heading-Split + Default), `e3c3688` (Chunking-Set/Boilerplate), `1e00af3`
  (Heading-Kontext-Doku).

## Dateien

| Bereich | Dateien |
|---|---|
| Schema/Migration | `db/schema.sql`, `DatabaseBootstrap`, `DatabaseBootstrapTest` |
| Chunk-Metadaten | `ChunkDraft`, `ChunkRecord`, `StructureAwareChunker`, `DocumentIngestWriter`, `JdbcChunkRepository` |
| Index/API | `IndexedChunk`, `LuceneFields`, `LuceneDocumentFactory`, `LuceneSearchIndex`, `SearchHit`, `KbToolCatalog`, Web-Renderer |
| Layout | `NormBlock`, `PdfLayoutExtractor`, `PdfDocumentParser`, `PdfOutlineParser` |
| Tests | Store, Index, Parser, MCP, UI, Eval |
| Doku | `docs/PDF-QUALITY.md`, `docs/SEARCH.md`, `docs/ARCHITECTURE.md`, `PLAN.md`, `README.md` |

## Risikoarme Reihenfolge

WP1 ist unabhängig und liefert sofort Nutzen (Seitenzitate), ohne Ranking zu ändern.
WP2 ist als Multi-Heading-Split aktiv und verbessert die Abschnittsabdeckung; der
Single-Heading-Split war flach. WP3 bleibt flag-gesteuert aus.

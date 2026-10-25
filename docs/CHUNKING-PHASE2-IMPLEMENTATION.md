# Chunking/Parser Phase 2 — Umsetzungsplan

**Stand:** 2026-10-25
**Bezug:** [CHUNKING-PHASE2.md](CHUNKING-PHASE2.md) · [PLAN.md §7.6](../PLAN.md#76-chunking-und-parser-phase-1-2026-10-25) · [Anhang I](../PLAN.md#anhang-i-chunkingparser-phase-2-2026-10-25)
**Status:** WP1 umgesetzt; WP2/WP3 getestet, nicht aktiviert

## Ergebnis auf einen Blick

| Paket | Status | Ergebnis |
|---|---|---|
| WP1 Chunk-Seitenbereiche | **umgesetzt/aktiv** (`d39c3bc`) | Schema v2, 27 781/28 613 Chunks mit Seiten, kein Re-Embedding |
| WP2 Layout-Split | implementiert, **nicht aktiviert** | Db2-Keyword 0,911 → 0,910, kein Gewinn |
| WP3 Budget 500 | getestet, **nicht übernommen** | Db2-Keyword 0,911 → 0,911, kein Gewinn; Default 350 |
| WP4 Hybrid | **nicht gelaufen** | Keyword-Gate verfehlt |
| WP5 Rollout | entschieden | nur WP1 bleibt an |

## Reihenfolge

1. Baseline sichern und Bestand messen.
2. **WP1** Chunk-Seitenbereiche (Schema v2, Migration, Index, MCP, UI).
3. **WP2** Layout-Blöcke + Abschnittssplit (hinter Flag).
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
- Backfill: **27 781 von 28 613** Chunks haben Seiten; der Rest bleibt `null`
  (u. a. HTML-Quellen ohne Seitenmetadaten).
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

**Status: implementiert, nicht aktiviert.** Der Pfad bleibt hinter
`kb.ingest.pdf-layout=false`.

### Domäne

- `NormBlock.Heading(String text)` als zusätzlicher sealed-Typ.
  - Chunker überspringt `Heading` (die Section trägt den Titel bereits) oder rendert ihn
    nicht als Body; keine Dopplung.
- `PdfLayoutExtractor` liefert `HEADING`-Blöcke; `PdfDocumentParser.layoutPageBlocks`
  mappt sie auf `NormBlock.Heading`.

### Split

`PdfOutlineParser.assignPageText`:

- Wenn ein Draft auf der Seite beginnt:
  - suche den ersten `NormBlock.Heading`, dessen Text zum Draft-Titel passt
    (normalisiert, Präfix-Vergleich).
  - Blöcke davor → vorheriger Owner (falls vorhanden).
  - Blöcke ab Heading → aktueller Draft.
- Kein Heading gefunden → bisherige Seitenzuordnung (Fallback).
- Mehrere Starts auf derselben Seite: in Outline-Reihenfolge splitten.
- Seitenbereiche der Sections bleiben; Chunks erben sie.

### Flag

- `kb.ingest.pdf-layout=false` bleibt Default.
- Aktivierung nur für den A/B-Lauf per CLI.
- Bei `false` alter Parser, keine Verhaltensänderung.

### Tests

- Fixture-PDF mit zwei Sections auf einer Seite: Text vor Heading bleibt beim alten
  Abschnitt; Heading-Text erzeugt keinen doppelten Chunk.
- Kein Heading → Fallback.
- LOCK-TABLE-Beispiel: LEAVE-Code nicht mehr im LOCK-TABLE-Chunk.
- `PdfOutlineParserTest` erweitern.

### Gate

Db2-Keyword-A/B: Chunking-Set Db2-Subset Recall/MRR ≥ Baseline; sonst Flag aus und
Dokumentation.

### Ergebnis

- `NormBlock.Heading` und Heading-Split sind implementiert; Text vor dem Heading bleibt
  beim vorherigen Abschnitt. `PdfOutlineParserTest` deckt Split und Fallback ab.
- Db2-Keyword-A/B (10 Fragen, `questions-ibm-chunking.yaml`, Produkt `db2`):
  **0,911 → 0,910**. Kein Gewinn, Gate verfehlt.
- Flag bleibt aus; kein Hybrid-Lauf, kein Re-Embedding.

```bash
# A/B-Variante: Layout-Split neu ingestieren und indizieren
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.source=ibm-db2 --kb.full-rescan=true --kb.ingest.pdf-layout=true
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index

# Db2-Subset keyword messen (10 Fragen)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=/tmp/opencode/q-db2-chunking.yaml \
  --kb.eval.mode=keyword --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/phase2-db2-keyword-layout2
```

Danach mit `pdf-layout=false` neu ingestieren (`--kb.full-rescan=true`) und
`rebuild-index`, um die Baseline wiederherzustellen.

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

**Status: Keyword-Stufe abgeschlossen.** Das Gate wurde verfehlt; Hybrid und Regression
liefen deshalb nicht als Phase-2-Varianten.

### Db2-Subset

- 10 Fragen aus `questions-ibm-chunking.yaml` (`product: db2`).
- 53 Db2-Fragen aus `questions-ibm.yaml`.
- Vergleich: Baseline vs. WP2 vs. WP2+WP3.

### Gates

| Stufe | Gate |
|---|---|
| Keyword | Recall und MRR > Baseline (messbarer Gewinn) |
| Hybrid | MRR ≥ Baseline + 0,010; p95 ≤ 150 ms |
| IBM 160 | Recall ≥ 0,825; MRR ≥ 0,704 |
| Spring 30 | Recall 1,000; MRR ≥ 0,903 |
| Zitation | Citation resolvable 100 % |

Bei Verfehlen: Flag aus, Baseline wiederherstellen, Ergebnis dokumentieren.

### Ergebnis

| Lauf | Konfiguration | Recall@10 | MRR@10 | Entscheidung |
|---|---|---|---|---|
| Baseline | 350 (Default) | 1,000 | 0,911 | Referenz |
| WP2 | 350, Layout an | 1,000 | 0,910 | Gate verfehlt, Flag aus |
| WP3 | 500 | 1,000 | 0,911 | kein Gewinn, Default 350 |

- Kein Hybrid-Lauf, weil der Keyword-MRR nicht stieg.
- Regressionen unverändert: IBM 160 0,825/0,704; Chunking 29 0,966/0,834;
  Spring 30 1,000/0,903.
- `mvn test`: **326 Tests, 0 Fehler**.
- Citation resolvable 100 % im Db2-Subset.

## Schritt 4b — Heading-Kontext-Embedding (A/B)

- Neuer opt-in Schalter `kb.embedding.heading-context=false`.
- Passage = `heading_path + "\n" + body`, Cache-Suffix `#ctx`.
- Db2: 10 Fragen 0,835 → 0,844; 53 Fragen 0,783 → **0,775**.
- Gate verfehlt, Default bleibt `false`; der Code bleibt als Experiment.

## Schritt 5 — Rollout/Rollback

**Status: entschieden.** Nur WP1 wird aktiv; WP2/WP3 bleiben aus.

- Gewinner-Flags in `application.yml` dokumentieren, Default nur bei belegtem Gewinn.
  Ergebnis: keine Flag-Änderung, `kb.ingest.pdf-layout=false`, `chunk-tokens=350`.
- Alle IBM-Quellen neu ingestieren (`--kb.full-rescan=true`) + `rebuild-index`.
  Ergebnis: nur der Index-Rebuild für WP1 war nötig; kein Re-Ingest, kein Re-Embedding.
- `scripts/kb-backup.sh` vorher; Restore-Anleitung in `docs/OPERATIONS.md`.
- Doku: `docs/SEARCH.md`, `docs/ARCHITECTURE.md`, `PLAN.md` Anhang I, README.
- Commit(s) mit Messwerten: `d39c3bc` (WP1 + WP2-Code), Plan-Commits `1330d93`, `5a3118f`.

## Dateien

| Bereich | Dateien |
|---|---|
| Schema/Migration | `db/schema.sql`, `DatabaseBootstrap`, `DatabaseBootstrapTest` |
| Chunk-Metadaten | `ChunkDraft`, `ChunkRecord`, `StructureAwareChunker`, `DocumentIngestWriter`, `JdbcChunkRepository` |
| Index/API | `IndexedChunk`, `LuceneFields`, `LuceneDocumentFactory`, `LuceneSearchIndex`, `SearchHit`, `KbToolCatalog`, Web-Renderer |
| Layout | `NormBlock`, `PdfLayoutExtractor`, `PdfDocumentParser`, `PdfOutlineParser` |
| Tests | Store, Index, Parser, MCP, UI, Eval |
| Doku | `docs/SEARCH.md`, `docs/ARCHITECTURE.md`, `PLAN.md`, `README.md` |

## Risikoarme Reihenfolge

WP1 ist unabhängig und liefert sofort Nutzen (Seitenzitate), ohne Ranking zu ändern.
WP2/WP3 sind flag-gesteuert und werden nur bei belegtem Db2-Gewinn Default.

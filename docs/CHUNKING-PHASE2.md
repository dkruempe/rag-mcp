# Chunking/Parser Phase 2 — Plan

**Stand:** 2026-10-25
**Bezug:** [SEARCH.md](SEARCH.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [PLAN.md §7.6](../PLAN.md#76-chunking-und-parser-phase-1-2026-10-25)
**Status:** Plan beschlossen, Umsetzung folgt

## 1. Ausgangslage

Phase 1 hat drei Dinge gebracht:

- ein **29-Fragen-Regressionsset** für Tabellen, Code, Fehlercodes, mehrseitige Abschnitte,
  Syntax und Heading-Treffer (`questions-ibm-chunking.yaml`),
- einen **IBM-Boilerplate-Filter** (Contents, Notices, Trademarks, Index, Preface,
  About this book, Bibliography, TOC-artige Abschnitte): 30.382 → 28.613 Chunks,
- einen **experimentellen Layout-Extraktor** (`PdfLayoutExtractor`), der aus PDFBox
  Fontgröße, Fettdruck und X/Y-Positionen Blöcke bildet.

Gemessene Wahrheit:

| Set | Recall@10 | MRR@10 |
|---|---|---|
| IBM 160 | 0,825 | 0,704 |
| Chunking-Set (29) | 0,966 | 0,834 |
| Db2-Subset (10, Chunking-Set) | 1,000 | 0,835 hybrid / 0,911 keyword |
| Spring 30 | 1,000 | 0,903 |

**Kein Qualitätsgewinn durch Phase 1.** Der Boilerplate-Filter ist neutral, der
Layout-Extraktor ist standardmäßig aus, Linien-Heuristiken wurden wegen Regression
verworfen. Phase 2 soll einen **messbaren** Gewinn liefern oder ehrlich als nicht tragfähig
enden.

## 2. Problem

Die IBM-Misses sind überwiegend:

1. **Abschnitt im richtigen Dokument falsch** (Heading-/Chunk-Grenzen),
2. **mehrseitige Abschnitte** werden an Seiten- oder Chunk-Grenzen zerschnitten,
3. **Tabellen/Syntaxblöcke** werden als Prosa behandelt und willkürlich getrennt,
4. **Seitenbezug** fehlt am Chunk; Zitate nennen nur Zeilen, nicht die PDF-Seite.

Phase 1 hat gezeigt: Ohne Font-/Positionsdaten sind Tabellen und Prosa nicht zuverlässig
trennbar. Der Layout-Extraktor liefert diese Daten, ist aber noch nicht in die
Abschnittszuordnung und das Chunking integriert.

## 3. Ziel

Ein kontrollierter, messbarer Phase-2-Schnitt:

- Layout-Blöcke (`HEADING`, `TABLE`, `CODE`, `LIST`, `PROSE`) werden **seitenweise**
  rekonstruiert.
- Eine Seite wird an **erkannten Überschriften** in Abschnittsbereiche geteilt; Text vor
  der Überschrift gehört zum vorherigen Abschnitt.
- Jeder Chunk trägt **`page_from`/`page_to`** (PDF-Seite) und den bestehenden
  Zeilenbereich.
- Tabellen, Code und Listen bleiben **atomar**; Prosa wird strukturbewusst gechunked.
- Der Gewinn wird auf dem **Db2-Subset** zuerst keyword, dann hybrid gemessen.
- Erst bei belegtem Gewinn folgt ein vollständiges IBM-Re-Embedding.

**Nicht-Ziel:** ein neuer Parser ohne Messung, ein Modellwechsel, eine Änderung der
Suchgewichte oder eine UI-Änderung.

## 4. Arbeitspakete

### WP1 — Chunk-Seitenbereiche (Metadaten, kein Re-Embedding)

- Schema v2: `chunk.page_from`, `chunk.page_to` (nullable INT).
- `ChunkDraft`, `ChunkRecord`, `IndexedChunk`, Lucene-StoredFields, `SearchHit`.
- `DocumentIngestWriter` füllt die Seiten aus der Section (`NormSection.pageFrom/pageTo`).
- Bestehende DB: idempotente Migration + Backfill aus `section`.
- MCP/UI zeigen `pages` neben `lines`.
- **Kein** Chunk-Hash-Change, **kein** Re-Embedding; nur Index-Rebuild.

### WP2 — Layout-Blöcke und Abschnittssplit

- `PdfLayoutExtractor` in `PdfDocumentParser` hinter `kb.ingest.pdf-layout=true` nutzen.
- Pro Seite Blöcke in `NormBlock` abbilden (`HEADING` → Prose-Marker, `TABLE`, `CODE`,
  `LIST`, `PROSE`).
- Seite an `HEADING`-Blöcken teilen; Outline-Zuordnung nutzt den **ersten Block nach der
  Überschrift**. Text davor bleibt beim vorherigen Abschnitt.
- Fallback: wenn keine Überschrift gefunden wird, bisherige Seitenzuordnung.
- `Page N`-Fallback bleibt.

### WP3 — Strukturbewusstes Chunking

- Tabellen/Code/Listen atomar (bestehende Chunker-Regel).
- Prosa-Chunks respektieren Abschnittsgrenzen; keine künstliche Überlappung in Phase 2.
- Token-Budget bleibt **350** als Default; **500** wird als Variante gemessen, nicht
  vorab gesetzt.
- Chunk-`page_from/page_to` aus dem Section-Bereich; bei späterem Block-Split exakter.

### WP4 — Evaluation und A/B

**Korpus:** 9 Db2-PDFs (SQL Reference, Command Reference, APIs, Config, Performance,
Security, Recovery, PL/SQL, Built-ins) und die 10 Db2-Fragen aus dem Chunking-Set plus die
53 Db2-Fragen aus dem 160er-Set.

**Stufen:**

1. **Keyword-A/B** (keine Embeddings): Baseline vs. Layout-Split. Abbruch, wenn
   Recall/MRR auf dem Db2-Subset nicht steigen.
2. **Hybrid-A/B** (e5-base, nur Db2): Baseline vs. Gewinner aus Stufe 1. Abbruch, wenn
   MRR nicht mindestens **+0,010** steigt oder p95 > 150 ms.
3. **Regression:** IBM 160 und Spring 30 nur, wenn Stufe 2 gewinnt. Kein Spring-MRR unter
   0,903.
4. **Voll-Rollout:** alle IBM-Quellen neu ingestieren + rebuild; nur bei belegtem Gewinn.

**Messgrößen:** Recall@10, MRR@10, p95 warm, Chunk-Zahl, Indexgröße, Citation
resolvable, Kategorien `table/code/error/multi-page/syntax/heading`.

### WP5 — Rollout und Rollback

- Feature-Flags: `kb.ingest.pdf-layout`, `kb.ingest.drop-boilerplate`,
  `kb.ingest.chunk-tokens`.
- Vor jedem Re-Ingest: Derby-Backup.
- Rollback: Flag aus + `--kb.mode=rebuild-index`; bei Schema v2 bleibt die Migration
  rückwärtskompatibel (Spalten nullable).
- Dokumentation: Messwerte, Entscheidung, offene Punkte.

## 5. Akzeptanzkriterien

- [ ] Schema v2 ist idempotent, Bestands-DBs werden migriert und zurückgefüllt.
- [ ] `page_from/page_to` erscheinen in Lucene, `kb_search`, `kb_get_document` und UI.
- [ ] Layout-Split teilt mindestens die LOCK-TABLE-Seite korrekt (LEAVE-Text bleibt beim
      vorherigen Abschnitt).
- [ ] Tabellen/Code/Listen werden nicht willkürlich zerschnitten.
- [ ] Db2-Keyword-A/B: messbarer Gewinn, sonst Abbruch und Dokumentation.
- [ ] Db2-Hybrid-A/B: MRR ≥ Baseline + 0,010, p95 ≤ 150 ms.
- [ ] IBM 160: Recall ≥ 0,825, MRR ≥ 0,704 (keine Regression).
- [ ] Spring 30: Recall 1,000, MRR ≥ 0,903.
- [ ] `mvn test` grün; Rollback dokumentiert.

## 6. Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Layout-Heuristik falsch | Chunks schlechter als Baseline | Keyword-A/B, Fallback auf alte Zuordnung, Flag aus |
| Schema-Migration bricht | Start/Upgrade scheitert | idempotente Migration, Backup, nullable Spalten, Tests |
| Re-Embedding teuer | 2–3 h pro Variante | Keyword-Screening, nur Db2, nur Gewinner hybrid |
| Tabellen bleiben fragil | kein Gewinn | keine Behauptung, Phase 2 dokumentiert Grenze |
| Spring-Regression | Qualitätsverlust | Spring erst nach Db2-Gewinn messen, harter Gate |

## 7. Entscheidungsregel

Phase 2 gilt nur als erfolgreich, wenn der **Db2-Hybrid-MRR** steigt und die Regressionen
frei sind. Sonst bleibt der Layout-Pfad opt-in, die Metadaten (WP1) werden behalten und der
nächste Hebel ist ein anderes Embedding/Chunking, nicht dieser Parser.

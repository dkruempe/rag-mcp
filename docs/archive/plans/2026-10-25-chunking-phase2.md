---
status: archived
updated: 2026-10-26
supersedes: []
---

# Chunking/Parser Phase 2 — Plan

**Stand:** 2026-10-25
**Bezug:** [SEARCH.md](../../SEARCH.md) · [ARCHITECTURE.md](../../ARCHITECTURE.md) · [PLAN.md §7.6](../../../PLAN.md#76-chunking-und-parser-phase-1-2026-10-25) · [Anhang I](../../../PLAN.md#anhang-i-chunkingparser-phase-2-2026-10-25)
**Status:** WP1 und WP2 aktiv; WP3 negativ und nicht übernommen

> **Historischer Snapshot (Stand vor Parser-Fix/Re-Ingest).** Die Messwerte in diesem
> Dokument (IBM 160 0,881/0,745, Chunking-MRR 0,925) und der Teststand (329 Tests) sind
> der Stand **nach** dem Multi-Heading-Split, aber **vor** Gold-Hygiene und Parser-Fix.
> Sie sind kein aktueller Vergleichsmaßstab. **Aktuelle Baseline:**
> [PDF-QUALITY.md §10.4](../../PDF-QUALITY.md#104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline)
> (IBM 0,994/0,870; Chunking 0,966/0,888; 438 Tests, lokal verifiziert).
> Die historischen Tabellen bleiben unverändert.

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
Layout-Extraktor war damals standardmäßig aus, Linien-Heuristiken wurden wegen Regression
verworfen. Phase 2 soll einen **messbaren** Gewinn liefern oder ehrlich als nicht tragfähig
enden.

## 2. Problem

Die IBM-Misses sind überwiegend:

1. **Abschnitt im richtigen Dokument falsch** (Heading-/Chunk-Grenzen),
2. **mehrseitige Abschnitte** werden an Seiten- oder Chunk-Grenzen zerschnitten,
3. **Tabellen/Syntaxblöcke** werden als Prosa behandelt und willkürlich getrennt,
4. **Seitenbezug** fehlt am Chunk; Zitate nennen nur Zeilen, nicht die PDF-Seite.

Phase 1 hat gezeigt: Ohne Font-/Positionsdaten sind Tabellen und Prosa nicht zuverlässig
trennbar. Der Layout-Extraktor liefert diese Daten, war aber in Phase 1 noch nicht in die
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
- Seite an **jedem** `HEADING`-Block teilen, der einen Abschnittsstart markiert; die
  Outline-Zuordnung nutzt den **ersten Block nach der Überschrift**. Text davor bleibt beim
  vorherigen Abschnitt.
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

- [x] Schema v2 ist idempotent, Bestands-DBs werden migriert und zurückgefüllt.
- [x] `page_from/page_to` erscheinen in Lucene, `kb_search` und UI; `kb_get_document`
      bleibt unverändert Section-/Zeilenbasiert.
- [x] Layout-Split teilt mindestens die LOCK-TABLE-Seite korrekt (LEAVE-Text bleibt beim
      vorherigen Abschnitt); im Test `PdfOutlineParserTest` abgesichert.
- [x] Tabellen/Code/Listen werden nicht willkürlich zerschnitten.
- [x] Chunking-A/B: messbarer Gewinn – **erster Versuch (Single-Heading-Split) verfehlt:
      0,911 → 0,910**; der **Multi-Heading-Split** ist die erfolgreiche Variante
      (Chunking-Set hybrid 0,966/0,834 → 0,966/0,925, IBM 160 0,825/0,704 → 0,881/0,745).
- [x] Hybrid-Lauf auf dem vollständigen IBM-Korpus: **0,881/0,745**, p95 132 ms; Gate erfüllt.
- [x] IBM 160: Recall ≥ 0,825, MRR ≥ 0,704 (keine Regression) – **0,881/0,745**.
- [x] Spring 30: Recall 1,000, MRR ≥ 0,903 – **1,000/0,903**, unverändert.
- [x] `mvn test` grün (**329 Tests**, 0 Fehler); Rollback dokumentiert.

## 6. Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Layout-Heuristik falsch | Chunks schlechter als Baseline | Keyword-A/B, Fallback auf alte Zuordnung, Flag aus |
| Schema-Migration bricht | Start/Upgrade scheitert | idempotente Migration, Backup, nullable Spalten, Tests |
| Re-Embedding teuer | 2–3 h pro Variante | Keyword-Screening, nur Db2, nur Gewinner hybrid |
| Tabellen bleiben fragil | kein Gewinn | keine Behauptung, Phase 2 dokumentiert Grenze |
| Spring-Regression | Qualitätsverlust | Spring erst nach Db2-Gewinn messen, harter Gate |

## 7. Entscheidungsregel

Phase 2 gilt nur als erfolgreich, wenn der **Hybrid-MRR** steigt und die Regressionen frei
sind. Das ist mit dem **Multi-Heading-Split** erfüllt (IBM 0,825/0,704 → 0,881/0,745,
Chunking 0,834 → 0,925, Spring unverändert); der **Single-Heading-Split** allein war flach
(0,911 → 0,910). Ergebnis: siehe §8.

## 8. Ergebnis (2026-10-25)

Phase 2 ist abgeschlossen. **WP1 und WP2 sind aktiv**, WP3 wurde getestet und nicht
übernommen. Der erste WP2-Versuch (Split nur am tiefsten Heading) war flach; erst der
**Multi-Heading-Split** brachte den messbaren Gewinn.

### WP1 — Chunk-Seitenbereiche (aktiv, Commit `d39c3bc`)

- Schema **v2**: `chunk.page_from`, `chunk.page_to` (nullable INT); `schema_version` = 2.
- Migration von v1 idempotent, Backfill aus `section.page_from/page_to`.
- Zum Zeitpunkt der Migration: **27 781 von 28 613** Chunks mit Seiten; der Rest blieb
  `null` (u. a. HTML-Quellen ohne Seitenmetadaten).
- Nach dem vollständigen Layout-Re-Ingest (WP2) sind es **27 617 Chunks**, davon
  **26 785 mit Seitenmetadaten**.
- **Kein** Chunk-Hash-Change, **kein** Re-Embedding. Der Lucene-Index muss neu gebaut
  werden (`--kb.mode=rebuild-index`), damit die StoredFields sichtbar sind.
- `SearchHit`, Lucene-StoredFields, MCP `kb_search` (`pages: {"from": N, "to": M}` oder
  `null`) und die Such-UI zeigen den Seitenbereich (`S. 1764-1764`).
- Beispiel: der LOCK-TABLE-Treffer in Dokument 108 trägt `S. 1764-1764`.

### WP2 — Layout-Blöcke und Abschnittssplit (aktiv, Commit `5a0169a`)

**Erster Versuch: Single-Heading-Split (verworfen).**

- `NormBlock.Heading` ergänzt; `PdfOutlineParser` teilte eine Seite nur am **tiefsten**
  passenden Heading. Text davor blieb beim vorherigen Abschnitt.
- Der Pfad hing an `kb.ingest.pdf-layout=false`; der Default blieb aus.
- Db2-Keyword-A/B: **0,911 → 0,910**. Kein Gewinn; das Flag blieb aus.

**Analyse der 28 IBM-Misses.** 104/160 Fragen lagen auf Rang 1, 28 waren Misses. Davon
hatten **27 das Gold-Dokument in den Top-10**, aber **0 den Gold-Abschnitt**. **13 der 28**
hatten den Gold-Abschnitt im Index, aber mit **null Chunks**: Die seitenweise Zuordnung gab
die ganze Seite an den tiefsten bzw. letzten Outline-Abschnitt; Geschwister-Abschnitte auf
derselben Seite blieben leer. Details: [PDF-QUALITY.md](../../PDF-QUALITY.md).

**Fix: Multi-Heading-Split (aktiv).**

- Der Layout-Parser ist standardmäßig an: `kb.ingest.pdf-layout=true`.
- Eine Seite wird an **jedem** Outline-Heading geteilt, das auf ihr beginnt, nicht nur am
  tiefsten. Text vor dem ersten Heading geht an den vorherigen Abschnitt.
- Dadurch füllen sich die bisher leeren Leaf-Abschnitte; der Gold-Abschnitt wird ein
  Kandidat mit Chunks.
- Section-Seiten fließen in `chunk.page_from/page_to` (Schema v2, siehe WP1).
- Kein neues Modell, keine Gewichtsänderung.

**Ergebnis (Hybrid, Top-10).**

| Korpus | Recall@10 | MRR@10 | p95 warm |
|---|---|---|---|
| IBM 160 | **0,881** | **0,745** | 132 ms |
| Chunking-Set (29) | **0,966** | **0,925** | 184 ms |
| Spring 30 | 1,000 | 0,903 | 132 ms |

Vorher: IBM 0,825/0,704, Chunking 0,966/0,834. strict IBM: 0,856/0,728. Kategorien und
Produktwerte: [PDF-QUALITY.md](../../PDF-QUALITY.md#5-ergebnis-2026-10-25-hybrid-top-10).

### WP3 — Strukturbewusstes Chunking (getestet, nicht übernommen)

- Chunk-Budget **500** gegen **350** auf dem Db2-Subset, keyword: **0,911 → 0,911**.
  Kein Gewinn.
- Kein separater Hybrid-Lauf für diese Variante; Default bleibt **350**.

### WP4 — Hybrid und Regression

Der Hybrid-Lauf fand nach dem Multi-Heading-Split auf dem vollständigen IBM-Korpus statt:

- IBM 160: 0,881/0,745 (strict 0,856/0,728), p50 63 ms, p95 132 ms, Warmup 5,75 s.
- Kategorien: identifier 0,958/0,850; en-natural 0,854/0,688; de-paraphrase 0,833/0,735.
- Produkte: db2 0,887/0,804; cics 0,953/0,764; cobol 0,781/0,557; zos 0,875/0,812.
- Spring 30 unverändert 1,000/0,903, p95 132 ms.
- `mvn test`: **329 Tests, 0 Fehler**.

### Entscheidung

WP1 und WP2 bleiben aktiv: Seitenbereiche sind ein belegbarer Zitationsgewinn, der
Multi-Heading-Split füllt die leeren Abschnitte und hebt IBM-Recall und -MRR. WP3 bleibt
aus. Aus dem **Single-Heading-Split** wird weiterhin **kein** Gewinn abgeleitet; die
erfolgreiche Variante ist der Multi-Heading-Split.

**Commits:** `d39c3bc` (WP1/Schema v2), `5a0169a` (Multi-Heading-Split + Layout-Default),
`e3c3688` (Chunking-Set/Boilerplate), `1e00af3` (Heading-Kontext-Doku, negativ).

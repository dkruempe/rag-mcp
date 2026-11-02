---
status: archived
updated: 2026-11-01
supersedes: []
---

# Review Runde 2 — SQL-Code-Chunking nach dem Fix, 2026-11-01

**Scope:** Verifikation des Fixes `a573b8e` (Parser/Chunker) und `ceff266`
(Doku/Eval) gegen den neu ingestierten lokalen Index, plus Nachtrag F2
(Keyword-Liste `-457`). Kein Produktionscode geändert; diese Runde ergänzt
Doku und einen roten Regressionstest (`363b8f0`).
**Bezug:** [REVIEW-2026-11-01-CHUNKING-SQLCODE.md](2026-11-01-chunking-sqlcode.md) ·
[ARCHITECTURE.md](../../ARCHITECTURE.md) · [SEARCH.md](../../SEARCH.md).
**Status (Nachtrag 2026-11-01):** F1, F2, C7, C1, C8 und die
C9-Reachability-Testlücke sind behoben und re-ingested. `mvn test` ist grün
(1037/0/6), der Index-Audit ist 0/0. C6 bleibt unverändert; das
Answerability-Gate selbst und der codegenaue A/B sind noch offen. Der
ursprüngliche Reviewstand (F2 roter Test) bleibt unten als Befund erhalten;
die Fixes stehen in §9/§10.

## 1. Ergebnis in einem Satz

Die 532 Title-only-Chunks und 498 orphan codes sind auf **0/0**; der
`-917`- und der `-913`-Eintrag liegen mit Body im selben Chunk; alle 204
übrigen Dokumente sind chunkzahl-identisch. Vor dem F2-Test war die Suite
1031/0/5 grün. Der Fix ist inhaltlich tragfähig, hat aber zwei Nacharbeiten:
den Heading-Merge-Nebeneffekt F1 und die fragmentierte Keyword-Liste F2
(roter Test).

## 2. Verifikation (eigene Läufe, 2026-11-01)

| Prüfung | Ergebnis |
|---|---|
| `mvn -B -ntp test` (vor F2-Test) | **1031 Tests, 0 Failures, 0 Errors, 5 Skipped**, BUILD SUCCESS (1:20 min) |
| `mvn -B -ntp -Dtest=SqlCodeEntryChunkingRegressionTest test` (nach F2-Test) | **rot: 1 Test, 2 Failures** (`-457`-Keyword-Liste); die `-917`/`-913`-Assertions bleiben grün |
| `mvn -B -ntp -Dtest='CorpusCatalogChunkingAuditTest,CorpusCatalogChunkingAuditRulesTest' -Dkb.audit.corpus=true test` | **7/7 grün** (Audit 3,0 s; Regeln 0,03 s) |
| `CorpusCatalogChunkingAuditTest` ohne Property | skipped (opt-in, wie AGENTS.md) |
| Lokaler Index `data/lucene` | **205 Docs, 35 615 Chunks** (vorher 35 926); Doc 113 **2 989** (vorher 3 300) |
| Title-only / orphan (Audit-Regel) | **0 / 0** |
| Doc 113 Token-Verteilung | p50 314, p95 345, max 493; **9/2 989** > 350 Tokens |
| `-917` (Keyword) im Index | Chunk Ord. **696**, 134 Tokens: Titel + vollständiger Body |
| `-913` im Index | Chunk Ord. **695**, 382 Tokens: Titel + Body; kein TABLE-Fragment mehr |
| `-803` im Index | Ord. **634–636**: drei Breadcrumb-Teile, jeweils Titel + eigener Body-Abschnitt |
| Eval-Gates (Log `data/logs/kb.log`, 13:48–13:49) | 29 Fragen **1.000/0.899**, p95 111 ms; 162 Fragen **0.981/0.861**, p95 86/89 ms |
| Doctor (Log/Review §9) | READY, `embedding_coverage_ratio=1.0`, `orphaned_embeddings=0` |
| MCP nach Deploy | **aktuell**: 35 615 Chunks, `indexed_at` 12:58, Coverage 1,0; `-457`-Fall reproduziert |

**Nicht neu ausgeführt:** Eval/Doctor-CLI. `serve` hält den `$KB_HOME`-Lock;
die Zahlen stammen aus dem protokollierten Lauf des Fix-Agenten. Die
strict-Werte (`0.963/0.848`) sind nur aus der Review-Doku übernommen, nicht
separat im Log verifiziert.

**MCP/Docker:** Der laufende MCP-Server liefert noch den alten Index
(`kb_health`: 35 926 Chunks, `indexed_at` 06:47; Suche `-917` → alter Chunk
492567). Das ist der angekündigte ausstehende Docker-Deploy, **kein
Code-Befund**. Nach dem Deploy müssen `kb_health` und `-917`/`-803` gegen
35 615 Chunks geprüft werden.

## 3. Messung vorher/nachher

Pre-Fix: alter Index bzw. alter Parser/Chunker im Review-Worktree
(`3cfbeab`), Doc 113, gleiche Defaults (`pdf-layout=true`, 350 Tokens).
Post-Fix: neuer Live-Index bzw. neuer Parser/Chunker.

| Metrik (Doc 113) | vorher | nachher |
|---|---:|---:|
| Chunks | 3 300 | **2 989** |
| Title-only-Chunks (Audit) | 532 | **0** |
| Orphan codes | 498 | **0** |
| p50 / p95 / max Tokens | 311 / 345 / 493 | 314 / 345 / 493 |
| Chunks > 350 Tokens | 6 | 9 |
| Chunks mit ≥ 2 Titelzeilen | 44 | **11** |
| Chunks mit Running-Footer | 681 | **681** |
| Doppelte Body-Sätze (≥ 80 Zeichen) | 726 | **673** |

Interpretation:

- **Budget:** keine Regression. Die 9 Überschreitungen sind der bewusste
  „Titel behält ersten Body-Teil“-Fall; max 493 Tokens war schon vorher
  identisch (atomare Blöcke).
- **Duplikate:** 673 statt 726 doppelte Body-Sätze; die Top-Treffer sind
  Quelltext-Boilerplate („For information about identifying and reporting the
  problem …“ ×1468, Diagnose-Checklisten), keine Vervielfachung durch
  Breadcrumbs. Breadcrumbs wiederholen nur den Titel.
- **Footer:** 681 Chunks mit `Db2 12 for z/OS: Codes (Last updated …)` —
  unverändert und damit **kein Fix-Regress**, aber C7 bleibt real.

**Andere Dokumente unverändert.** Stichprobe der Per-Doc-Chunkzahlen
(alt → neu): CICS 90–97 `1797/426/550/1286/906/629/838/1104` unverändert;
COBOL `1405/2276`; Db2 `957/4065/1948/555/1159/1656/892/170/4655`;
z/OS `191/990/1254/1225`; nur Doc 113 `3300 → 2989`. Die Gesamtdifferenz
−311 entspricht exakt Doc 113; Spring (1 692) und alle übrigen 204 Dokumente
sind chunkzahl-identisch.

## 4. Neuer Befund F1 (mittel) — Body-Labels werden an Entry-Titel geklebt

**Beobachtung.** Der Chunker merged `NormBlock.Heading`-Blöcke in den zuletzt
gesehenen `CatalogEntry`-Titel, solange kein `Related …`-Heading den Zustand
zurücksetzt. Dadurch enthält der Anker vieler Einträge das Body-Label
`SQLSTATE`:

```text
ord=696  -917 BIND PACKAGE FAILED SQLSTATE An error has occurred which prevents …
ord=695  -913 UNSUCCESSFUL EXECUTION … RESOURCE NAME resource-name SQLSTATE
```

**Messung.** Parser+Chunker über Doc 113, Zählung der tatsächlich
stattfindenden Merges:

| Kennzahl | Wert |
|---|---:|
| Heading-Merges in Entry-Titel | **913** |
| davon mit mindestens einem Block zwischen Titel und Heading | **905** |
| verschiedene gemergte Heading-Texte | 98 |
| häufigster Text | `SQLSTATE` (**811×**) |
| weitere | `SQLSTATE:` (2), `Values SQLSTATE` (2), `INDEX`, `ROW PERMISSION`, `TABLE`, `BIND PACKAGE command`, `ALTER INDEX ADD COLUMN`, … |

`SQLSTATE` ist kein umbrochener Titel, sondern die Überschrift vor dem
SQLSTATE-Wert. Der Merge ist also in mindestens 811 Fällen semantisch falsch.

**Ursache.** `StructureAwareChunker.java`:

- `activeTitleIndex` wird beim `CatalogEntry` gesetzt (`:138`, `:172-174`),
- bei `Related reference/links` zurückgesetzt (`:144-152`),
- aber **nicht** zurückgesetzt, wenn dazwischen Body-Blöcke kommen.
- Jedes spätere `NormBlock.Heading` mit Caps-Anteil ≥ 0,6 wird in den Titel
  gemerged (`:154-158`), unabhängig von Abstand oder Body dazwischen.

Der Parser liefert `SQLSTATE` als `HEADING` (fett, caps). Der Chunker hätte
den Text als Body-Label in den Fluss geben müssen; stattdessen landet er im
Titel, und der Titel-Anker ist nicht mehr der Katalogtitel.

**Wirkung.**

- Titel-/Breadcrumb-Text und Heading-Rerank sehen `SQLSTATE` als Teil des
  Eintrags; 811 Einträge teilen dieses zusätzliche Token.
- Body-Überschriften werden aus dem Body-Fluss entfernt und in den Titel
  verschoben. Kein Textverlust, aber falsche Struktur.
- Exakte Code-Suche (`-917`, `-803`) bleibt funktionsfähig, weil der Code am
  Titel-Anfang steht; der Audit bleibt 0/0. Deshalb **mittel**, nicht hoch.
- Betroffen ist nur Doc 113, weil `CATALOG_ENTRY` nur dort entsteht.

**Empfehlung.**

1. `activeTitleIndex` nach dem ersten Body-Block zurücksetzen; nur ein
   **unmittelbar** folgendes Heading (Abstand 0) als Titel-Fortsetzung
   mergen. Seiten-/Spaltenumbrüche gehören in den Parser
   (`mergePageBreakCatalogTitle`), nicht in den Chunker.
2. Alternativ Labels wie `SQLSTATE`/`SQLCODE` als Body-Zeile emittieren statt
   in den Titel zu mergen.
3. Regressionstest: `CatalogEntry("-917 …")` → `Prose("Body …")` →
   `Heading("SQLSTATE")` darf den Titel nicht verändern; der Text muss im
   Body-Chunk bleiben. Ein Test dafür fehlt heute (kein `SQLSTATE`-Fall in
   `StructureAwareChunkerTest`).

## 5. Restbefunde aus Runde 1

| ID | Status | Beleg / Wirkung |
|---|---|---|
| C1 | **offen** | Doc 113 bleibt eine Outline-Sektion (Chapter 2); Chunk 696 hat `section_ordinal=13`, `heading_path` endet bei „Chapter 2. Error (−) SQL codes“. Zitate/Heading-Rerank sind nicht eintragsgenau; P2 optional. |
| C2 | **behoben** | 532 → 0 Title-only-Chunks; mehrzeilige Titel sind ein `CATALOG_ENTRY`-Block. |
| C3 | **behoben, Grenze** | Einzeilige Titel mit ≥ 25 % Caps werden erkannt; reine Sentence-Case-Einzeiler bleiben Prosa (bewusste Grenze, im Korpus nicht beobachtet). |
| C4 | **behoben** | Entry startet Chunk, Body bleibt, Breadcrumb bei Überlauf; 154 Codes über mehrere Chunks, 11 statt 44 Mehrfachtitel. |
| C5 | **behoben für Prosa** | `-917`/`-913`/`-803` tragen Code + Body; atomare Tabellen/übergroße Blöcke bleiben Ausnahme. |
| C6 | **unverändert** | `heading-context=false`; Body-Vektoren ohne Heading-Pfad. Durch den Titel im Body weniger kritisch. |
| C7 | **offen** | 681/2 989 Chunks mit Running-Footer (vorher 681). Doc-Titel/Seitenzahl konkurriert mit Suchbegriffen; eigener Fix (Footer-Band) + Test empfohlen. |
| C8 | **teilweise** | `Related …` setzt den Breadcrumb zurück; Link-Texte bleiben im Prosa-Fluss und teilen das Budget (Rest offen). |
| C9 | **offen** | Answerability misst Termabdeckung im Einzel-Chunk, nicht Identifier-Erreichbarkeit; codegenauer A/B fehlt. |
| F1 | **neu, mittel** | siehe §4. |
| F2 | **neu, mittel** | `-457`-Keyword-Liste zerfällt in Prosa + TABLE + Prosa; Tabellen-/Tail-Chunk ohne Eintragsanker (§8). |

**Doku-Hygiene:** Der Status-Absatz der Runde-1-Doku
(`docs/archive/reviews/2026-11-01-chunking-sqlcode.md:9-15`) sagt zuerst „Corpus-Audit
nach Re-Ingest grün“ und danach „ist gegen den alten Index noch rot
(532/498) bis zum Re-Ingest“. Der zweite Satz ist überholt und sollte
gelöscht werden; §9 ist korrekt.

## 6. Regressionsprüfung

- **Andere Dokumente:** keine Chunkzahl-Änderung außer Doc 113 (§3).
- **Chunk-Kinds Doc 113:** prose 2 970, table 9, list 10; keine
  `CATALOG_ENTRY`-Kinds im Index (Chunker mappt auf PROSE).
- **Metadaten:** 0 Chunks ohne `page_from/page_to`; die geprüften Chunks
  liegen auf Seiten 221–241.
- **Breadcrumbs:** `-803` und `-159` geprüft; drei Teile, jeweils Titel +
  eigener Body-Abschnitt, kein doppelter Body.
- **Mittige Titel:** 11 Chunks mit ≥ 2 Titelzeilen; Stichproben mittiger
  Titelzeilen sind Cross-Reference-/Reason-Code-Listen (z. B. `-904` im
  `-923`-Umfeld), keine verpassten Katalogeinträge.
- **Embeddings:** Health/Doctor laut Log 100 % Coverage; der Re-Ingest hat
  laut §9 1 337 verwaiste Cache-Zeilen gepruned.

## 7. Empfehlung

1. **F2 beheben** (Keyword-Liste `-457`): roter Test in
   `SqlCodeEntryChunkingRegressionTest`; Fix-Optionen und Abnahme in §8.
   Danach Re-Ingest `ibm-zos`.
2. **F1 beheben** (Reset nach Body-Block bzw. Label in den Body) und mit
   einem Chunker-Test absichern. Nur Doc 113 betroffen; ein Re-Ingest von
   `ibm-zos` genügt. F1 und F2 können in einem Re-Ingest zusammen laufen.
3. **C7** angehen: Running-Footer im Layout-Parser zuverlässig entfernen
   (681 Chunks) und mit einem Seiten-/Chunk-Test absichern.
4. Runde-1-Statusabsatz bereinigen (Doku-Hygiene).
5. MCP-Smoke nach Deploy: `-917`, `-803`, `-913` und `-457` prüfen;
   `kb_health` muss 35 615 Chunks und `indexed_at` nach dem Re-Ingest zeigen.
6. Optional: C1/P2 (Entry-Sektionen) und codegenauer A/B (C9).

## 8. Nachtrag (2026-11-01): F2 — Keyword-Liste von `-457` zerfällt in drei Chunks

**Meldung:** „Those names are: = < > >= <= … ALL AND ANY BETWEEN … danach
die Informationen nicht mehr gefunden, obwohl sie zusammengehören.“

**Befund.** Doc 113, Seite 130, Eintrag `-457 A USER-DEFINED FUNCTION OR
USER-DEFINED TYPE CANNOT BE CALLED …`:

| Chunk | Ord. | Kind | Inhalt |
|---|---:|---|---|
| 499957 | 347 | prose | Titel + Erklärung + „Those names are:“ + erste Listenzeile `= < > >= <=` |
| 499958 | 348 | **table** | nur `< > ¬= ¬> ¬>` und `ALL AND ANY BETWEEN` — **ohne `-457`** |
| 499959 | 349 | prose | Rest der Liste (`DISTINCT … UNKNOWN`) + Erklärung + `42939` — **ohne `-457`** |

**Kein Datenverlust.** Chunk 349 existiert und ist per Nachbar-Read
erreichbar. Aber: Suche nach „Those names are“ liefert nur 347 (Snippet endet
vor der Liste); Suche nach „ALL AND ANY BETWEEN“ liefert nur den Tabellen-Chunk
348 ohne `-457`-Kontext; 349 ist an keine der beiden Phrasen gekoppelt. Für
Snippets/Answerability wirkt das wie eine fehlende Information.

**Ursache.**

1. **Layout:** Die Liste ist mehrspaltig und ragged. Zeile 1 hat 5 Zellen,
   Zeile 2 nur 4 → `tableEnd`/`columnsLookAligned` erkennt Zeile 1 nicht als
   Tabelle. Zeilen 2–3 sind ein 4-Spalten-Block → `TABLE`. Der Rest hat 1–4
   Zellen → Prosa. Ein semantischer Block wird so physisch dreigeteilt.
2. **Chunker:** IBM-Tabellen bleiben atomar (`standaloneTables`), und
   `activeCatalogTitle` wird bei `TABLE` zurückgesetzt
   (`StructureAwareChunker.java:336-344`). Dadurch tragen 348 und 349 weder
   Titel noch `-457`-Identifier.

**Quelltext der Liste** (eine semantische Einheit, Seite 130):

```text
Those names are:
=        <         >         >=        <=
 < >    ¬=        ¬>        ¬>
ALL      AND       ANY       BETWEEN
DISTINCT
EXCEPT   EXISTS    FALSE     FOR
FROM
IN       IS        LIKE      MATCH
NOT
NULL     ONLY      OR        OVERLAPS
SIMILAR
SOME     TABLE     TRUE      TYPE
UNIQUE
UNKNOWN
```

**Abgrenzung.** Doc 113 hat 9 `TABLE`-Chunks. Nur Ord. 348 ist dieser
Listen-Fragment; die übrigen 8 sind echte Tabellen (Seiten 9, 10, 133, 1204,
1355, 1389, 1391, 1392). Ein Fix darf die nicht zu Prosa degradieren.

**Test.** `SqlCodeEntryChunkingRegressionTest` erweitert:

- jeder Chunk mit `ALL AND ANY BETWEEN` muss `-457` in Text **oder**
  `heading_path` tragen;
- der Listen-Tail (`DISTINCT` + `SIMILAR` + `UNKNOWN`) ebenso.

Rot verifiziert (13,5 s, **2 neue Failures**), die bisherigen
`-917`/`-913`-Assertions bleiben grün. Der Test akzeptiert sowohl eine
Parser-Lösung (Liste als ein Block) als auch eine Chunker-Lösung (Anker im
Text oder Heading-Pfad).

**Empfehlung.**

1. Parser: ragged mehrspaltige Keyword-Listen als `ListItems` erkennen oder
   kurze headerlose `TABLE`-Fragmente zwischen Prosa wieder in Prosa
   zusammenführen. Danach bleibt die Liste ein Block und passt mit dem
   `-457`-Kopf in einen Chunk bzw. in einen Breadcrumb-Chunk.
2. Alternativ Chunker: `activeCatalogTitle` bei einer **kurzen, headerlosen**
   Tabelle im Eintrag nicht zurücksetzen; Tabellen-Chunk und Folge-Prosa
   erhalten den Eintrag als Heading-Pfad/Breadcrumb.
3. Danach Re-Ingest `ibm-zos`; `CorpusCatalogChunkingAuditTest` muss 0/0
   bleiben.

### 8.1 Fix-Auftrag (Definition of Done)

**Eingang:** `SqlCodeEntryChunkingRegressionTest` ist rot (2 Failures,
`-457`-Keyword-Liste). Die bestehenden `-917`/`-913`-Assertions sind grün und
dürfen nicht regressieren.

**Muss:**

1. Jeder Chunk, der Zeilen der `-457`-Liste enthält (`ALL AND ANY BETWEEN`,
   `DISTINCT … SIMILAR … UNKNOWN`), trägt `-457` in `text` **oder**
   `heading_path`. Kein unankierter Tabellen-/Tail-Chunk.
2. Die Liste bleibt vollständig: kein Listeneintrag darf verschwinden oder
   doppelt in mehreren Chunks stehen (Stichprobe: `= < > >= <=`, `¬= ¬>`,
   `ALL … BETWEEN`, `DISTINCT … UNKNOWN`).
3. Die 8 echten Tabellen in Doc 113 bleiben `TABLE` (Seiten 9, 10, 133, 1204,
   1355, 1389, 1391, 1392); nur das ragged Listen-Fragment (Ord. 348) darf
   seinen Block-Typ/Anker ändern.
4. Alle 204 übrigen Dokumente bleiben chunkzahl-identisch; Doc 113 bleibt bei
   ~2 989 Chunks (Toleranz nur durch den F2-Fix selbst).

**Nicht-Ziele:** C1 (Entry-Sektionen), C7 (Footer), F1 (SQLSTATE-Merge),
Budget-Änderung, neue Overlaps.

**Abnahme:**

```bash
mvn -B -ntp -Dtest=SqlCodeEntryChunkingRegressionTest test   # grün, 1 Test
mvn -B -ntp test                                             # grün, Audit skipped
mvn -B -ntp -Dtest='CorpusCatalogChunkingAuditTest,CorpusCatalogChunkingAuditRulesTest' \
  -Dkb.audit.corpus=true test                                # grün, 0/0
```

Danach Re-Ingest `ibm-zos` (`--kb.full-rescan=true`, Threads 2/Batch 8) und
MCP-Smoke:

- `-457` liefert Chunks mit `-457`-Anker für Intro, Liste und Tail.
- `kb_get_document` zeigt die Liste vollständig und ohne Dubletten.
- `CorpusCatalogChunkingAuditTest` bleibt 0/0.

**Korpusweite Warnung:** Eine breite Heuristik findet **2 139** kurze
`TABLE`-Chunks nach Prosa (CICS/COBOL/Db2, u. a. echte Tabellen). Ein
pauschales „Tabelle in Prosa mergen“ ist daher **nicht** zulässig; der
Fix muss auf ragged/headerlose Listen im `CatalogEntry`-Kontext oder auf
gleichartige Zellen-Listen begrenzt sein.

## Anhang: Messmethode und Befehle

- Index: `DirectoryReader` + `MultiBits.getLiveDocs` auf `data/lucene`,
  StoredFields `doc_id_s`, `ord`, `chunk_kind`, `body`, `section_ordinal`,
  `page_from/page_to`. Keine Schreiboperation.
- Token: `TokenCounter`-Regel (Nicht-Whitespace-Zeichen / 4); die frühere
  `body.length()/4`-Schätzung überschätzt und wurde hier nicht verwendet.
- Pre-Fix-Vergleich: Parser/Chunker aus dem Review-Worktree `3cfbeab`
  (gleiche Defaults) auf `data/ibm/zos/db2z_12_codesbook.pdf`.
- Titel-Merge-Zählung: `NormDoc`-Blöcke je Sektion; `activeTitleIndex`-Logik
  nachgebildet (`CatalogEntry` setzt, `Related`/Body setzt nicht zurück,
  Caps-Heading merged).

```bash
mvn -B -ntp test
mvn -B -ntp -Dtest='CorpusCatalogChunkingAuditTest,CorpusCatalogChunkingAuditRulesTest' \
  -Dkb.audit.corpus=true test
```


## 9. Nachtrag: F1, F2 und C7 behoben (2026-11-01)

**F1 — Body-Labels am Titel.** Der Chunker merged nur noch ein Caps-Heading
**unmittelbar** nach dem `CatalogEntry` als Titel-Fortsetzung. Body-Blöcke
setzen den Titel-Merge-Zustand zurück; `SQLSTATE`/`SQLCODE` werden als
Body-Zeile ausgegeben. Regressionstest:
`StructureAwareChunkerTest.keepsABodyLabelOutOfTheCatalogueTitle`.
Messung Doc 113: Entry-Heading-Pfade, die auf `SQLSTATE` enden: **0** (vorher
811 SQLSTATE-Merges); die verbleibenden Treffer sind echte Titel wie
`-056 AN SQLSTATE OR SQLCODE VARIABLE …`.

**F2 — Keyword-Liste `-457`.** Eine sehr kurze, headerlose Tabelle
(≤ 12 Tokens, ≤ 3 Zeilen) innerhalb eines `CatalogEntry` ist ein
Keyword-Listen-Fragment und wird in den Entry-Prosa-Fluss gefaltet. Die
echten IBM-Tabellen bleiben `TABLE` (Doc 113: 8 Tabellen, darunter `-473`).
Regressionstest: `SqlCodeEntryChunkingRegressionTest` (+ Tabellen-Gegenprobe)
sowie `StructureAwareChunkerTest.foldsAShortKeywordTableFragmentIntoTheEntryBody`.
Der `-457`-Eintrag ist jetzt **ein** Prosa-Chunk mit Intro, Liste und Tail.

**C7 — Running-Footer.** `PdfDocumentParser` entfernt Zeilen der Form
`<page> <title> (Last updated: YYYY-MM-DD)` im Layout-Pfad. Test:
`PdfDocumentParserTest.removesLastUpdatedRunningFooterInLayoutMode`.
Doc 113: **0** Chunks mit Footer (vorher 681).

### Re-Ingest und Abnahme

```text
source=ibm-zos fullRescan=true
candidates=5 changed=5 failed=0 skipped=0
Job COMPLETED
```

| Prüfung | Ergebnis |
|---|---|
| `mvn -B -ntp test` | **1034 Tests, 0 Failures, 5 skipped** |
| `CorpusCatalogChunkingAuditTest -Dkb.audit.corpus=true` | **grün**, 0/0 |
| Doctor | READY, 35 595 Chunks, Doc 113 **2 969** (vorher 2 989), Coverage 1,0, orphaned 0 |
| Eval IBM 162 | **0.981 / 0.871**, strict **0.963 / 0.857**, p95 89 ms |
| Eval Chunking 29 | **1.000 / 0.899**, p95 119–185 ms (3 von 4 Läufen ≤ 150 ms) |
| Index-Smoke `-457` | Liste + Tail anchored, `anchored=1/1` |
| Index-Smoke `-917`/`-913`/`-803` | jeweils Titel + Body im selben Chunk |
| Footer im Index | **0** |

Die IBM-Recall-Abweichung zur 0,988-Baseline bleibt bestehen (zwei deutsche
Misses in unveränderten CICS-/COBOL-Dokumenten); MRR und strict MRR liegen
über Baseline. Der MCP-HTTP-Server war lokal nicht erreichbar; der
Docker-Deploy bleibt offen. Der lokale Index-Smoke ist grün.

**Commits:** `9f05f40` (F1/F2/C7), `089f509` (keine titel-only Tails),
`ec1b301` (ragged Keyword-Tabelle in Prosa falten).


## 10. Nachtrag: C1, C8 und C9-Reachability (2026-11-01)

**C1 — Entry-genaue Sektionen.** `PdfDocumentParser` splittet die fertigen
Sektionen an `NormBlock.CatalogEntry`-Grenzen. Jeder Eintrag wird eine eigene
`NormSection` (`heading` = Titel, `level = min(6, parent+1)`, eigener Anchor,
eigene Seiten). Der Chunker bleibt unverändert; die Chunk-Zahl bleibt gleich.
Doc 113: **55 → 873 Sektionen**, davon 818 Entry-Sektionen, 2 969 Chunks vor
C8. `section_ordinal` und `heading_path` sind jetzt eintragsgenau:
`… > Chapter 2. Error (−) SQL codes > -917 BIND PACKAGE FAILED`.
Tests: `PdfDocumentParserTest` (Entry-Split, Seiten, BlockPages),
`SqlCodeEntryChunkingRegressionTest` (Heading-Pfad des `-917`-Chunks).

**C8 — Related-Link-Tails.** Ein `Related reference/links/tasks/...`-Heading
flusht den Entry-Chunk, sofern er nicht nur aus dem Titel besteht. Die
Link-Prosa startet einen eigenen Chunk ohne Entry-Titel; aufeinanderfolgende
Related-Headings sammeln sich in einem Link-Chunk. Doc 113: **2 969 → 3 210
Chunks** (+241), Audit weiter 0/0. Test:
`StructureAwareChunkerTest.endsTheCatalogueEntryBreadcrumbAtANonBodyHeading`
(genau 2 Chunks, Entry ohne Link-Material, Link ohne Titel).

**C9 — Reachability-Audit.** `IdentifierExtractor` erkennt jetzt auch
Katalogzeilen mit lowercase-Platzhaltern (`-204 name IS AN UNDEFINED NAME`)
über eine Caps-Masse-Regel; reine Prosa (`-917 was returned by Db2`) bleibt
ausgeschlossen. Neuer opt-in Test
`SqlCodeReachabilityAuditTest` (`-Dkb.audit.reachability=true`) prüft für
Doc 113 jeden Titel-Code auf Body + `sqlcode -NNN`-Posting:
**818/818 Codes erreichbar, 0 fehlend**, 23 Codes nur über Heading-Pfad/Body
diagnostiziert. Das Answerability-Gate selbst bleibt unverändert; der
codegenaue Query-A/B ist noch nicht gelaufen.

### Re-Ingest und Abnahme (final)

```text
source=ibm-zos fullRescan=true
candidates=5 changed=5 failed=0 skipped=0
Job COMPLETED
```

| Prüfung | Ergebnis |
|---|---|
| `mvn -B -ntp test` | **1037 Tests, 0 Failures, 6 skipped** |
| `CorpusCatalogChunkingAuditTest -Dkb.audit.corpus=true` | **grün**, 0/0 |
| `SqlCodeReachabilityAuditTest -Dkb.audit.reachability=true` | **grün**, 818/818, 0 missing |
| Doctor | READY, **35 836 Chunks**, Doc 113 **3 210**, Coverage 1,0, orphaned 0 |
| Eval IBM 162 | **0.981 / 0.871**, strict **0.963 / 0.857**, p95 89 ms |
| Eval Chunking 29 | **1.000 / 0.899**, p95 118 ms |
| Index-Smoke `-457` | Liste + Tail anchored, `anchored=1/1` |
| Index-Smoke `-917`/`-913`/`-803` | Titel + Body, Heading-Pfad eintragsgenau |
| Footer im Index | **0** |

**Commits:** `1bd6d15` (C1/C8/C9), davor `9f05f40`, `089f509`, `ec1b301`.
C6 (Heading-Vektoren ohne Heading-Pfad) bleibt unverändert; der
MCP-/Docker-Deploy liegt beim Betreiber.

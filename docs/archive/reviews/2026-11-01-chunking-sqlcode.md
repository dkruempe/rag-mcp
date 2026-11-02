---
status: archived
updated: 2026-11-01
supersedes: []
---

# Review — Chunking der SQL-Code-Kataloge, 2026-11-01

**Scope:** `ingest/parse` (`PdfLayoutExtractor`, `PdfDocumentParser`,
`PdfOutlineParser`) + `ingest/chunk` (`StructureAwareChunker`) am Beispiel von
Doc 113, *Db2 12 for z/OS: Codes*.
**Bezug:** [ARCHITECTURE.md](../../ARCHITECTURE.md) · [SEARCH.md](../../SEARCH.md) ·
[CHUNKING-PHASE2.md](../plans/2026-10-25-chunking-phase2.md) ·
[REVIEW-2026-10-31-PDF-EXTRACTION.md](2026-10-31-pdf-extraction.md).
**Status:** Fix umgesetzt und committet (2026-11-01); diese Doku ist am
2026-11-01 an den Ist-Stand angepasst. Die Review-Befunde bleiben als Befunde
stehen — umgesetzte und offene Punkte sind je Abschnitt markiert. P1 ist
umgesetzt, P0 ist damit entbehrlich, P2 bleibt optional. Der Corpus-Audit ist
nach dem Re-Ingest grün (§9). Offen sind C1, C7, C8 (Rest), C9 und der
Code-Erreichbarkeits-A/B.
Die Review-Artefakte sind per Cherry-Pick als `133202a` übernommen.
`SqlCodeEntryChunkingRegressionTest` ist grün; der opt-in
`CorpusCatalogChunkingAuditTest` ist nach dem Re-Ingest ebenfalls grün.
Details und Messwerte: §9.

## 1. Ausgangsbeobachtung

MCP-Suche nach `-917` (keyword, `product=db2`, `expand=false`) liefert genau
einen Treffer, Chunk `492567`, Ordinal 850, `[113:L12153-L12182]`:

- Der Titel `-917 BIND PACKAGE FAILED` steht bei Zeichen 1372 von 1527
  (~90 %), also am Chunk-Ende.
- Der Body (`The bind fails and the package is not created. … 42969`) liegt in
  Chunk `492568`.
- `492568` enthält `-917` **nirgends**; die exakte Identifier-Suche kann den
  Body nicht erreichen.
- `kb_search` meldet trotzdem `answerable=true`, `confidence=1` — das
  Answerability-Gate sieht den Fehler nicht.

Das ist strukturell, nicht größenbedingt: der `-917`-Eintrag hat ca.
140–150 Tokens und passt in das 350-Token-Budget. Reproduktion mit dem
damaligen Quellstand (vor dem Fix, Produkt `db2-zos`, 350 Tokens) erzeugte
denselben Chunk 850 mit 321 Tokens; der Folge-Chunk enthielt den Body ohne
Code. Mit dem Fix liegt der Body im Eintrags-Chunk (§9).

## 2. Messung

Methode: Live-Dokumente aus `data/lucene` mit `DirectoryReader` +
`MultiBits.getLiveDocs` gelesen (StoredFields `doc_id_s`, `ord`, `chunk_kind`,
`body`, `line_start`), keine Schreiboperation, kein Reindex. Code-Skizze in
[Anhang A](#anhang-a-messmethode).

Doc 113, alter Live-Index (Index-Generation 139, 3 300 Chunks; vor dem Fix):

| Metrik | Wert |
|---|---|
| Chunks, deren Body mit `-NNN` beginnt (Titel-Fragment, Audit §5) | **532** |
| davon < 40 Tokens | **454** (Bucket 20–39: 453; < 20: 1) |
| Durchschnittsgröße eines Titel-Fragments (korpusweit) | ~31 Tokens |
| verschiedene `-NNN`-Codes | **823** |
| Codes, deren Body in **keinem** anderen Chunk den Code enthält | **498 / 823 (60,5 %)** |
| Codes, die im ganzen Dokument in genau **einem** Chunk vorkommen | **765 / 823** |
| Prosa-Chunks, die auf einem Code-Titel enden (weites Signal, korpusweit) | 58 |
| Prosa-Chunks, die auf einem Code-Titel enden (streng, Doc 113) | 11, davon **8** mit Folge-Chunk ohne Code |
| Chunks mit ≥ 2 Entry-Titeln (weites Signal, korpusweit) | 77 |

Korpusweit (35 926 Live-Chunks): **532** Titel-Fragment-Chunks, **alle in
Doc 113**. Die frühere Zählung von 3 Fragmenten in Doc 107 war ein
False Positive: `-19567 -1523 55039` ist eine numerische Mapping-Tabelle ohne
Buchstaben in der ersten Zeile, kein Katalogeintrag (§5). Die 532 Fragmente
sind ~1,5 % der Chunks des Codes-Buchs, tragen aber die exakten Identifier.

Wichtig für die Bewertung: `LuceneSearchIndexTest.codesChunkWithLateRow`
(`src/test/java/org/example/kb/index/LuceneSearchIndexTest.java:254-266`)
prüft nur Snippet/Ranking auf einem **synthetischen** Chunk. Der Test ist grün,
obwohl der reale Parser vor dem Fix genau diesen Chunk erzeugte. Die Chunking-Eval
(`docs/SEARCH.md`, 29 Fragen, `error`-Kategorie) ist zu klein, um die 498
nicht erreichbaren Codes sichtbar zu machen.

## 3. Befunde

| ID | Schwere | Ort | Befund |
|---|---|---|---|
| C1 | 🔴 | `PdfOutlineParser.java:52-54`, `415-466`, `560-596` | Eine Outline-Sektion („Chapter 2. Error (−) SQL codes“) umfasst das ganze Kapitel. Entry-Grenzen existieren im Modell nicht; `pageTo` ist Kapitel-, nicht Eintragsbereich. |
| C2 | 🔴 | `PdfLayoutExtractor.java:184-185`, `913-926`, `1142-1148` | Mehrzeilige fette Entry-Titel beginnen mit `-NNN`; `boldBodyRunEnd` greift ab 3 Zeilen und `SQL_CODE_ROW` macht daraus `TABLE`. IBM-Tabellen sind atomar → Titel wird eigener Chunk (`-803`, `-913`, `-918`, …). |
| C3 | 🔴 | `PdfLayoutExtractor.java:1161-1183` (Uppercase-Guard Z. 1181) | Einzeilige fette Titel (`-917 BIND PACKAGE FAILED`) sind kein `HEADING`, weil sie mit `-` beginnen. Sie bleiben Prosa und landen am Ende des vollen 350-Token-Chunks. |
| C4 | 🟡 | `StructureAwareChunker.java:56`, `193-284`, `451-537` | Der Chunker packt Prosa nach Sätzen/Wörtern; es gibt keine Entry-Grenze. `mergeTinyProse` (`:300-325`) merged nur Prosa, nie Titel-`TABLE` + Body. |
| C5 | 🟡 | `LuceneDocumentFactory.java:55-61`, `IdentifierExtractor.java:24-34`, `69-80` | Identifier werden aus `title + heading_path + body` gezogen. Body-Chunks ohne Code bekommen kein `sqlcode -917`-Posting; nur der Titel-Chunk ist exakt auffindbar. |
| C6 | 🔵 | `application.yml:104`, `EmbeddingService.java:307-311` | `heading-context=false`: Body-Vektoren enthalten den Heading-Pfad nicht. Der Kapitel-Pfad hilft nicht, weil er den Eintrag nicht nennt. |
| C7 | 🔵 | `PdfDocumentParser.java:604-639` | Running-Footer `230 Db2 12 for z/OS: Codes (Last updated: …)` bleibt im Body (10 Wörter > `FOOTER_FURNITURE_MAX_WORDS=8`). |
| C8 | 🔵 | `PdfLayoutExtractor.java` (Related-Links) | Link-Tails (`Lock contention … DSNT500I …`) werden als Prosa an den Eintrag gepackt und konkurrieren mit dem Body um das Budget. |
| C9 | 🔵 | Messdesign | Answerability/`confidence` misst Termabdeckung im **einen** Hit, nicht die Erreichbarkeit des Bodys. 498 nicht erreichbare Codes bleiben unsichtbar. |

Die Zeilennummern beziehen sich auf den Stand **vor** dem Fix; den Status je
Befund führt §9.

Der `TABLE`-Workaround aus C2 ist historisch begründet: der Kommentar in
`PdfLayoutExtractor.java:913-916` nennt ausdrücklich, dass eine
Heading-Klassifikation den `-803`-Text „in tiny blocks“ zerlegt hat. Ein Fix
darf das nicht wieder einführen: der **gesamte** umbrochene Titel muss ein
Block bleiben, der Body Prosa.

## 4. Lösungen

### P0 — Retrieval-Stopgap (nicht umgesetzt, mit P1 entbehrlich)

`kb_search` erkennt Titel-Fragment-Hits (`chunk_kind=table`, Body matcht
`^[−-]\d{3,5}\s+[A-Z]`, < 60 Tokens) und liefert den Folge-Chunk als
`continuation` mit. Behebt das Leseproblem sofort, ändert aber weder Ranking
noch Identifier-Erreichbarkeit. Nur als Zwischenschritt gedacht; mit dem
umgesetzten P1 (§9) nicht mehr nötig.

### P1 — Entry-aware Ingestion (umgesetzt, §9)

**Parser** _(umgesetzt)_

1. Neuer Block `CATALOG_ENTRY` (kein `HEADING`-Flag), erkannt **nach** der
   Tabellenerkennung und **vor** `boldBodyRunEnd`:
   - erste Zeile fett, höchstens Body-Größe (+ 0,75 pt), nicht monospaced,
     `^[−-]\d{3,5}\b` und mindestens ein Buchstabe;
   - Folgezeilen sammeln, solange fett, nicht monospaced, gleiche Größe
     (± 0,3 pt), Baseline-Abstand ≥ 0 und ≤ 1,6 × Median-Zeilenhöhe und die
     Zeile beginnt keinen neuen Code;
   - der Titel ist auf **12 Zeilen / 400 Zeichen** begrenzt; er wird **ein**
     Block (`normalizeProse`), nie `TABLE`.
   - zweizellige fette Codetabellen werden vor der Entry-Erkennung abgefangen
     (zwei Zellen je Zeile, erste zwei Zellstarts aligned); über Seiten-/
     Spaltenumbrüche laufende Caps-Titelzeilen werden zusammengeführt.
   - Groß-/Kleinschreibung: ein **mehrzeiliger** Titel darf Sentence Case sein
     (`-20276 The XML namespace prefix …`) — die Umbruchzeilen belegen die
     Titelform. Nur ein **einzeiliger** Titel braucht ≥ 25 % Großbuchstaben,
     weil er sonst nicht von Prosa zu unterscheiden ist. Ein Kriterium
     „kein Satzende“ gibt es nicht.
2. `PdfDocumentParser.toNormBlock` (`:227-242`) mappt den Block auf
   `NormBlock.CatalogEntry(text)`.
3. Regressionstests: 1-, 3- und 6-zeiliger Titel, Sentence-Case-Titel,
   Platzhalter in Kleinschreibung (`-396 object-type object-name`),
   Seitenumbruch-Titel; fetter Body-Run ohne Code-Präfix bleibt `PROSE`,
   ausgerichtete fette Codetabellen bleiben `TABLE` (Schutz gegen die alte
   `-803`-Zersplitterung).

**Chunker** _(umgesetzt)_

1. `CatalogEntry`-Segment: laufenden Chunk flushen, neuen Chunk mit dem Titel
   beginnen; danach Prosa/Code/Liste bis zum Budget weiterpacken.
2. Überläuft ein Eintrag, Folge-Chunk mit dem Titel als Breadcrumb beginnen
   („-917 BIND PACKAGE FAILED“), damit jeder Teil-Chunk den Code trägt.
   Der Breadcrumb ist sektionslokal und entfällt, wenn der erste Body-Block
   atomar ist (Tabelle oder übergroßer Block) — Atomarität gewinnt.
3. Ganze kleine Einträge bleiben gebündelt (kein Zwang zu 80-Token-Chunks,
   `MIN_CHUNK_TOKENS` bleibt für Resttexte); `mergeTinyProse` merged
   Entry-Chunks nie in benachbarte Prosa. Ein titel-only Chunk wird
   vermieden: Steht der Titel noch allein, bleibt der erste Body-Teil auch
   dann bei ihm, wenn das Paar das Budget leicht überschreitet.
4. Heading-Pfad um den Entry-Titel ergänzen: **nicht umgesetzt**, bleibt
   optionale Erweiterung. Identifier kommen über den Titel im Chunk-Text.

**Zielmetriken**

| Metrik | heute | Ziel |
|---|---|---|
| Codes ohne Code-Token im Body-Chunk | 498 | 0 |
| Titel-only-Fragmente (Doc 113) | 532 | 0 |
| „Titel am Chunk-Ende“ (streng) | 11 | 0 |
| Chunks mit ≥ 2 Entry-Titeln | 77 | ~0 (nur kleine, verwandte Codes) |
| `-917`-Keyword: Body im selben Chunk | nein | ja |
| `-803`-Keyword: Body erreichbar | nein | ja |

Die beiden Kernzielwerte (0 Titel-only-Fragmente, 0 orphan codes) sind im
In-Memory-Lauf über alle 24 IBM-PDFs erreicht (§9); den `-917`/`-913`-Fall
deckt der Pipeline-Test ab. Die Spalte „heute“ beschreibt weiterhin den alten
Live-Index und ändert sich erst mit dem Re-Ingest.

### P2 — Synthetische Sektion pro Eintrag (optional)

Sektionen im Parser an `CatalogEntry`-Blöcken splitten. Vorteil: exakte
`section_ordinal`, präzise Zitate, Heading-Vektor pro Code. Nachteil: der
Chunker kreuzt keine Sektionsgrenzen (`StructureAwareChunker.java:24-26`),
also entstehen viele kleine Chunks. Nur mit Cross-Sibling-Merge sinnvoll,
wenn P1 für Zitate nicht reicht.

### Nicht tun

- Budget auf 500 erhöhen: bereits gemessen, keyword flach
  (`CHUNKING-PHASE2.md:217-221`).
- Overlap einführen: verdoppelt Embeddings, verschiebt das Problem nur.
- Titel weiter als `TABLE` lassen und nur die Snippets retten: der Body bleibt
  unauffindbar (C5).

## 5. Korpusweite Ausweitung (alle 205 Dokumente)

Dieselbe Messung über **alle** Dokumente des Live-Index, nicht nur Doc 113:
205 Dokumente, 35 926 Chunks (24 IBM-PDFs, Doc 90–113, plus 181
Spring-HTML/Markdown-Dokumente). Gruppiert nach Dokumentfamilie:

| Familie | Docs | Chunks | Title-only-Chunks | Codes ohne Body-Chunk |
|---|---:|---:|---:|---:|
| Spring Boot Guides (1–89) | 89 | 833 | 0 | 0 |
| CICS (90–97) | 8 | 7 536 | 0 | 0 |
| COBOL (98–99) | 2 | 3 681 | 0 | 0 |
| Db2 Manuals (100–108) | 9 | 16 057 | 0 | 0 |
| z/OS (109–112) | 4 | 3 660 | 0 | 0 |
| **Db2 Codes (113)** | **1** | **3 300** | **532** | **498** |
| Spring Batch (213–277) | 63 | 437 | 0 | 0 |
| Spring Boot Appendix/How-to (313, 413–440) | 29 | 422 | 0 | 0 |
| **Summe** | **205** | **35 926** | **532** | **498** |

**Ergebnis:** Die exakte Fehlersignatur (Titel-Chunk ohne Body + Body-Chunk
ohne Code) tritt **nur in Doc 113** auf. Die Nullen der anderen Familien sind
„Defekt nicht vorhanden“, nicht „keine Kataloge“:

- **CICS (90–97):** Kommandos und Ressourcen sind echte Tabellen- oder
  Code-Blöcke. Die atomare Tabellen-Regel des Chunkers hält sie zusammen. Der
  weite Scan „Prosa endet auf Großbuchstaben-Zeile“ trifft hier
  Abbildungsunterschriften, z. B. Doc 92 Ord. 269 `Figure 5-2 The Bank's
  CICSPlex SM topology` — kein Katalogeintrag.
- **COBOL (98–99):** Statements und Reserved Words liegen als Code-/Tabellen-
  Blöcke vor; keine Titel/Body-Trennung.
- **Db2 Manuals (100–108):** SQLCODE-Mentions stehen im Fließtext
  („SQLCODE -803“), nicht als Katalogzeile. Doc 107 (PL/SQL) hat genau einen
  Tabellen-Chunk, der mit `-19567 -1523 55039` beginnt: eine numerische
  Mapping-Tabelle ohne Buchstaben in der ersten Zeile, korrekt **kein**
  Titel-Fragment; 0 orphan codes.
- **z/OS (109–112):** Message-IDs (`IEF404I`, `IRR52177I`, `IOEZ00004I`, …)
  stehen in Beispiel-Jobausgaben und Prosa, nicht als Katalog. Kein
  Titel/Body-Split.
- **Spring (1–89, 213–277, 313, 413–440):** keine `-NNN`-Kataloge; die
  Property-Anhänge laufen über `PropertyTableSplitter`, der jede Familie mit
  wiederholter Kopfzeile als vollständige Tabelle ausgibt.

**Nicht im Korpus:** CICS-Message-Handbuch und z/OS-Message-Bände. Sobald ein
solcher Band ingestiert wird, greift derselbe Audit; die Titel-Erkennung muss
dann um Message-ID-Familien (`DSNT…`, `DFH…`, `IEA…`) erweitert werden. Das ist
eine bewusste Scope-Grenze dieses Reviews, keine Entwarnung.

**Test:** `src/test/java/org/example/kb/index/CorpusCatalogChunkingAuditTest.java`
liest `data/lucene`, gruppiert die StoredFields pro `doc_id_s` und prüft
korpusweit:

1. kein kurzer Chunk (`TokenCounter.count` < 120), dessen erste Zeile
   `-NNN <Text>` mit mindestens einem Buchstaben ist und der entweder
   strukturell `table`/`list` ist oder keinen Body-Satz enthält (kein
   kleingeschriebenes Funktionswort),
2. kein `-NNN`-Code, der ausschließlich in solchen Titel-Chunks vorkommt.

Als Fortsetzung gilt nur ein **Breadcrumb-Tail**: der unmittelbare Vorgänger
(Ordinal − 1) beginnt mit demselben Titel-Präfix (mind. 20 Zeichen, gleicher
Code), ist kein `table`/`list` und enthält Body-Wörter. Ein TOC-/Cross-
Reference-Chunk, der den Code nur nennt, oder eine Kette von Titel-Chunks
unterdrückt den Befund nicht.

Der Audit ist **opt-in** (`-Dkb.audit.corpus=true`), weil er den mutierbaren
Live-Index liest; die Default-Suite skippt ihn. Der Anker `-917 BIND PACKAGE
FAILED` (Doc 113) verhindert ein vakuöses Grün bei fremdem/leerem Index.

```bash
mvn -B -ntp -Dtest=CorpusCatalogChunkingAuditTest -Dkb.audit.corpus=true test
```

Erwartetes Rot (verifiziert 2026-11-01, alter Live-Index):

```text
Tests run: 1, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 2.03 s
title-only catalogue chunks: total=532, first examples:
doc=113 ord=85 kind=table tokens=23 [-056            AN SQLSTATE OR SQLCODE ...]
...
codes whose body chunk does not repeat the code: total=498, first examples:
doc=113 code=-056
...
```

Der Test ist bewusst **indexbasiert**: Er prüft das Ergebnis, das Nutzer über
MCP sehen. Er wird erst nach `--kb.full-rescan=true` grün; der Code-Fix
allein ändert den Index nicht. Die Produktionspipeline prüft parallel
`SqlCodeEntryChunkingRegressionTest` ohne Re-Ingest. **Status:** weiterhin
offen (opt-in rot bis Re-Ingest, §9); die Default-Suite bleibt grün.

## 6. Regressionstest (vor dem Fix rot)

**Status:** mit P1 grün (§9). Der Abschnitt dokumentiert den roten
Ausgangslauf und bleibt als Befund erhalten.

**Datei:** `src/test/java/org/example/kb/ingest/chunk/SqlCodeEntryChunkingRegressionTest.java`
**Test:** `keepsSqlCodeEntryTitleWithItsBody`
**Pipeline:** echter `PdfDocumentParser` mit `pdfLayout=true`, Produkt
`db2-zos`, 350 Tokens → echter `StructureAwareChunker`. Kein Fixture, keine
synthetischen Blöcke; der Test kann nicht vom Produktionspfad abdriften.

**Vertrag:** Es muss mindestens einen Chunk geben, der den Eintrag nennt
(`-917\s+BIND PACKAGE FAILED`, `-913\s+UNSUCCESSFUL EXECUTION`) **und** den
Antwortsatz enthält. Cross-Reference-Tabellen, die den Titel ohne Body
wiederholen, erfüllen den Vertrag nicht.

**Ausführen:**

```bash
mvn -B -ntp -Dtest=SqlCodeEntryChunkingRegressionTest test
```

**Rot vor dem Fix (verifiziert 2026-11-01, damaliger Quellstand):**

```text
Tests run: 1, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 13.09 s
Multiple Failures (2 failures)
[no chunk names -917 and contains its body [The bind fails and the package is
 not created.]; the title ends a chunk and the follow-up chunk has no code]
[no chunk names -913 and contains its body [The application was the victim in a
 deadlock]; the title is a standalone title-only fragment]
```

Der Test wurde mit P1 grün (§9). Beide Assertions sind Sammel-Assertions
(`SoftAssertions`), damit der rote Lauf **beide** Fehlermodi zeigte.

**Kosten:** Der Test parst das komplette 1 414-Seiten-PDF: ~12 s,
~750 MB Heap, `@Timeout(120 s)`. Bei fehlendem Korpus wird er — wie die
übrigen Real-PDF-Tests — per `assumeTrue` geskippt.

**Später ausgeführt:** die volle Suite (`mvn test`) mit **1031 Tests,
0 Failures, 5 skipped** (§9). Der 75-Test-Lauf aus §9 war der erste Nachfix;
nach Breadcrumb-/Tabellen-/Page-Break-Nachfix sind es 81 Pipeline-Tests plus
6 synthetische Audit-Regeltests. Vor dem Fix einzeln ausgeführt:
`StructureAwareChunkerTest` + `PdfLayoutExtractorTest` = 50/50 grün,
`CorpusCatalogChunkingAuditTest` = rot (~2 s, siehe §5).

## 7. Rollout und Abnahme

1. **[x] umgesetzt** — P1 implementiert und committet;
   `SqlCodeEntryChunkingRegressionTest` (Pipeline) ist grün (§9). Der
   `CorpusCatalogChunkingAuditTest` (alle Dokumente) war opt-in bis zum
   Re-Ingest rot und ist danach grün.
2. **[x] erledigt (2026-11-01)** — Korpus-Audit als Gate: 532 → 0
   Title-only-Chunks, 498 → 0 orphan codes; alle übrigen Dokumente bleiben
   bei 0. Opt-in-Lauf: `mvn -Dtest=CorpusCatalogChunkingAuditTest
   -Dkb.audit.corpus=true test` grün.
3. **[ ] offen** — A/B auf `db2-zos` (nur dieses Buch reicht für den Nachweis):
   Keyword-Recall/MRR je Code, dann hybrid. Die Eval-Gates aus Punkt 4 sind
   gelaufen, der codegenaue A/B nicht.
4. **[x] erledigt (2026-11-01)** — Eval-Gates: Chunking 29 `1.000/0.899`,
   p95 111 ms; IBM 162 `0.981/0.861`, strict `0.963/0.848`, p95 89 ms.
   MRR/strict MRR ≥ Baseline, Recall 0,007 unter der dokumentierten Baseline;
   die zwei deutschen Misses (`cics-de-racf`, `cobol-de-redefines`) liegen in
   unveränderten CICS-/COBOL-Dokumenten. Details §9.

```bash
mvn -B -ntp -Dtest=SqlCodeEntryChunkingRegressionTest test
mvn -B -ntp -Dtest=CorpusCatalogChunkingAuditTest -Dkb.audit.corpus=true test
```

**Re-Ingest:** Parser-/Chunker-Änderungen brauchen
`--kb.full-rescan=true`; `rebuild-index` reicht nicht (AGENTS.md). Der
Embedding-Cache greift per Chunk-Hash; betroffen ist vor allem Doc 113
(vorher 3 300, mit Fix 2 989 Chunks; §9) von 35 926.
ONNX-Sicherheit: `--kb.embedding.threads=2 --kb.embedding.batch-size=8`.

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.source=ibm-zos --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
KB_HOME=./data java -jar target/kb.jar --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10
```

**Rollback:** Chunker-/Parseränderung zurücknehmen, `--kb.mode=batch
--kb.full-rescan=true` erneut. Kein Schema-Change, keine Migration.

## 8. Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Titel-Erkennung zu breit | Body-Zeilen werden Titel, Textverlust | Fett + höchstens Body-Größe (+ 0,75 pt) + nicht monospaced + gleiche Schriftgröße + Zeilenabstand ≤ 1,6 × Median + max. 12 Zeilen/400 Zeichen; mehrzeilig darf Sentence Case sein, einzeilig braucht ≥ 25 % Großbuchstaben; Tests für den alten `-803`-Fall |
| Titel-Erkennung zu eng | `-917`-Klasse bleibt Prosa | Test deckt 1-zeiligen Titel ab; Regex `[−-]\d{3,5}\b` |
| Einzeiliger Sentence-Case-Titel | bleibt Prosa, weil ohne Umbruch das Formsignal fehlt | bewusste Grenze; mehrzeilige Titel sind abgedeckt |
| Titel vor atomarem Block | Titel steht allein, Body liegt im Tabellen-/Code-Chunk | Atomarität hat Vorrang; im Korpus-Lauf nicht beobachtet (0/0, §9) |
| Chunk-Hash ändert viele Docs | Re-Embedding-Kosten | erst `db2-zos`, Hash-Cache, Threads=2/Batch=8 |
| Entry-Mixing bleibt | falsche Antwort aus Nachbar-Code | Zielmetrik „Chunks mit ≥ 2 Titeln“, Eval `error`-Kategorie |
| Zitate weiter kapitelweit | UI springt an Kapitelanfang | P2 nur bei Bedarf; `pageFrom/pageTo` pro Block bleiben korrekt |

## 9. Nachtrag: Fix und Verifikation (2026-11-01)

Der Fix ist umgesetzt und committet:

- `NormBlock.CatalogEntry` + `PdfBlockKind.CATALOG_ENTRY`.
- `PdfLayoutExtractor` erkennt den umbrochenen Titel als **einen** Block:
  echte Tabellen zuerst, dann die Entry-Erkennung vor der
  Bold-Body-Heuristik; einzeilige Titel nur mit ≥ 25 % Großbuchstaben,
  mehrzeilige auch in Sentence Case; maximal 12 Zeilen/400 Zeichen.
  Zwei-Zellen-Tabellen werden vor der Entry-Erkennung abgefangen, die
  Startzeile unterliegt demselben Cap.
- `StructureAwareChunker` startet am Eintrag einen neuen Chunk, hält den Body
  im selben Chunk und wiederholt den Titel als Breadcrumb, wenn ein Eintrag
  über das Budget läuft. Steht der Titel noch allein, bleibt der erste
  Body-Teil bei ihm (kein titel-only Chunk). Ein End-Heading (z. B.
  `Related reference`) setzt den Breadcrumb zurück, damit spätere Prosa den
  Titel nicht erbt; der Link-Text bleibt im normalen Prosa-Fluss (C8-Rest
  offen).
- Nachreview-Nachfix: Breadcrumb endet an `Related …`-Headings (kein
  Titel-Leak in spätere Chunks), Caps-Titelzeilen über Seiten-/Spaltenumbrüche
  werden zusammengeführt, zweizellige Codetabellen bleiben `TABLE`, der
  Titel-Cap gilt auch für die Startzeile (400 Zeichen).
- `CorpusCatalogChunkingAuditTest` ist opt-in (`-Dkb.audit.corpus=true`),
  verankert Doc 113 und toleriert Breadcrumb-Tails nur noch über gleichen
  Titel-Präfix + Body im Vorgänger; `CorpusCatalogChunkingAuditRulesTest`
  deckt die Regeln synthetisch ab.
- `docs/ARCHITECTURE.md` beschreibt Blockart und Chunker-Regel; diese
  Review-Doku ist an den Ist-Stand angepasst (§4, §5, §8).
- Die Parser-/Chunker-Tests sind mitgezogen.

**Befundstatus:**

| ID | Status |
|---|---|
| C1 (Outline-Sektion = Kapitel) | **offen** — Entry-Grenzen existieren im Sektionsmodell weiterhin nicht; P2 wäre die Lösung. |
| C2 (mehrzeilige Titel als `TABLE`) | **behoben** — `CATALOG_ENTRY` vor `boldBodyRunEnd`, ganzer Titel ein Block. |
| C3 (einzeiliger Titel bleibt Prosa) | **behoben** — einzeiliger Titel wird `CATALOG_ENTRY`, wenn er ≥ 25 % Großbuchstaben hat. |
| C4 (keine Entry-Grenze im Chunker) | **behoben** — Entry startet Chunk, Body bleibt, Breadcrumb bei Überlauf. |
| C5 (Body ohne Code-Posting) | **behoben für Prosa-Body** — der Titel steht im selben Chunk; atomare Folge-Blöcke (Tabelle/übergroß) bekommen bewusst keinen Breadcrumb. |
| C6 (`heading-context=false`) | **unverändert** — Body-Vektoren enthalten den Heading-Pfad weiterhin nicht. |
| C7 (Running-Footer im Body) | **offen**. |
| C8 (Link-Tails konkurrieren ums Budget) | **teilweise behoben** — `Related reference`/`Related links` setzen den Breadcrumb zurück; der Link-Text bleibt aber im Prosa-Fluss und konkurriert weiter ums Budget (Rest offen). |
| C9 (Answerability misst Erreichbarkeit nicht) | **offen**. |

**Verifikation (ausgeführt 2026-11-01, committeter Fix):**

| Prüfung | Ergebnis |
|---|---|
| `mvn -B -ntp -Dtest='SqlCodeEntryChunkingRegressionTest,StructureAwareChunkerTest,PdfLayoutExtractorTest,PdfDocumentParserTest' test` | **81/81 grün**, 0 Failures (nach Breadcrumb-/Tabellen-/Cap-/Page-Break-Nachfix). |
| `CorpusCatalogChunkingAuditRulesTest` (synthetische Audit-Regeln) | **6/6 grün** (Breadcrumb-Tail, TOC-Cross-Reference, Numerik-Tabelle, Tabellen-Fragment, Titel-Kette, zusammengefügte Body-Zeile). |
| In-Memory-Pipeline über **alle 24 IBM-PDFs** (Parser + Chunker, gleiche Defaults), Audit-Logik wie `CorpusCatalogChunkingAuditTest` | **33 923 Chunks, 1 raw Tail → 0 Verletzungen, 0 orphan codes**. Doc 113: 2 989 Chunks (vorher 3 300), 0/0. |
| `mvn -B -ntp -Dtest=CorpusCatalogChunkingAuditTest -Dkb.audit.corpus=true test` (vor Re-Ingest) | **rot: 532 / 498** — erwartet, der Live-Index war noch der alte. |
| `mvn -B -ntp -Dtest=CorpusCatalogChunkingAuditTest -Dkb.audit.corpus=true test` (nach Re-Ingest) | **grün** — 0 Title-only, 0 orphan codes. |
| `mvn -B -ntp -Dtest=CorpusCatalogChunkingAuditTest test` (ohne Property) | **1 skipped** — der Audit ist opt-in. |
| `mvn -B -ntp test` | **1031 Tests, 0 Failures, 5 skipped** — der Live-Index-Audit ist der fünfte Skip. |

Der eine im In-Memory-Lauf auffällige Doc-113-Chunk ist ein
**Breadcrumb-Tail** eines langen Eintrags (`-159`): der vorherige Chunk enthält
den Code und den Body, der Tail wiederholt den Titel plus Tail-Inhalt
(SQLSTATE). Der Audit toleriert ihn über die Adjazenz-Regel (gleicher
Titel-Präfix, vorheriger Prosa-Chunk mit Body); die 532/498 im alten Index
bleiben unverändert rot.

**Re-Ingest und Eval-Gates (2026-11-01):**

- Re-Ingest `ibm-zos`: 5 Kandidaten, 5 changed, 0 failed, 0 skipped;
  `indexStep` 7m59s, Job COMPLETED; 1337 verwaiste Embedding-Zeilen gepruned.
- Doctor: READY, `embedding_coverage_ratio=1.0`, `orphaned_embeddings=0`.
- Index-Audit (`-Dkb.audit.corpus=true`): **grün**, 0 Title-only, 0 orphan codes.
- Chunking 29: **1.000/0.899**, p95 111 ms → Gate grün.
- IBM 162: **0.981/0.861**, strict **0.963/0.848**, p95 89 ms. MRR und strict
  MRR über Baseline; Recall 0,007 unter `0.988`. Die beiden deutschen Misses
  (`cics-de-racf`, `cobol-de-redefines`) betreffen unveränderte CICS-/COBOL-
  Dokumente, nicht den `db2-zos`-Re-Ingest.

Reproduktion des Re-Ingests:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.source=ibm-zos --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
mvn -B -ntp -Dtest=CorpusCatalogChunkingAuditTest -Dkb.audit.corpus=true test
```

**Offen:**

- Der Code-Erreichbarkeits-A/B je `-NNN`-Code ist noch nicht gelaufen.

- P2 (Sektion pro Eintrag) bleibt optional; P0 ist mit dem Fix nicht mehr nötig.
- C1, C7, C8 (Rest) und C9 sind offen; der codegenaue A/B aus §7 ist noch
  nicht gelaufen, die Eval-Gates schon.

## Anhang A: Messmethode

Einmal-Harness, nicht im Repo; die ausführbare Fassung ist
`CorpusCatalogChunkingAuditTest`. Live-Dokumente statt `maxDoc`, sonst zählen
gelöschte Indexgenerationen mit (35 926 live vs. 43 729 inkl. Deletes):

```java
try (Directory dir = FSDirectory.open(Path.of("data/lucene"));
     DirectoryReader r = DirectoryReader.open(dir)) {
    StoredFields sf = r.storedFields();
    Bits live = MultiBits.getLiveDocs(r);
    for (int i = 0; i < r.maxDoc(); i++) {
        if (live != null && !live.get(i)) continue;
        Document d = sf.document(i);
        // alle Dokumente; pro doc_id_s gruppieren
        String body = d.get("body");
        // Titel-Fragment: tokens < 120 && erste Zeile ^[−-]\d{3,5}\b.*\p{L}
        // Identifier-Erreichbarkeit: Code-Token in einem Nicht-Titel-Chunk
    }
}
```

Reproduktion des Einzelfalls mit dem Produktionspfad:

```java
KbProperties props = new KbProperties();          // pdfLayout=true, 350 Tokens
IngestCandidate cand = new IngestCandidate("db2z-12-codes", uri.toString(),
        "Db2 12 for z/OS: Codes", "db2-zos", "12", "en", "application/pdf");
NormDoc doc = new PdfDocumentParser(props).parse(raw, cand, null);
List<ChunkDraft> chunks = new StructureAwareChunker(props).chunk(doc);
// -> vor dem Fix: 3 300 Chunks, 532 Titel-Fragmente, Chunk 850 = der MCP-Treffer
// -> mit Fix: 2 989 Chunks, 0 Titel-Fragmente, 0 orphan codes (§9)
```

## Anhang B — Belegstellen

- MCP-Treffer: `[113:L12153-L12182]` (Chunk 492567, Ordinal 850).
- Folge-Chunk: 492568, `[113:L12184-L12190]`, Body ohne `-917`.
- Titel-Fragment `-913`: Chunk 492566, `chunk_kind=table`, 5 Zeilen,
  `[113:L12147-L12151]`.
- Titel-Fragment `-918`: Chunk 492569, `chunk_kind=table`,
  `[113:L12192-L12194]`.
- `-803`: Keyword-Suche liefert nur den Titel-Chunk 492486; der Body ist über
  den Identifier nicht erreichbar.
- Doc 107, Ord. 115: `-19567 -1523 55039` ist eine numerische Mapping-Tabelle,
  kein Titel-Fragment (keine Buchstaben in Zeile 1).

## Anhang C — Befehle dieses Reviews

```bash
# Pipeline-Test (Doc 113, echter Parser + Chunker): vor dem Fix rot, mit Fix grün
mvn -B -ntp -Dtest=SqlCodeEntryChunkingRegressionTest test

# Korpus-Audit (alle Dokumente, Live-Index, opt-in): rot bis zum Re-Ingest
mvn -B -ntp -Dtest=CorpusCatalogChunkingAuditTest -Dkb.audit.corpus=true test

# Messung/Harness (Wegwerf, nicht im Repo)
mvn -q -o -DskipTests dependency:build-classpath -Dmdep.outputFile=/tmp/opencode/cp.txt
java -cp "target/classes:$(cat /tmp/opencode/cp.txt)" /tmp/opencode/ParseCheck2.java
```

Der Harness nutzt dieselben Defaults wie die Produktion
(`pdfLayout=true`, `dropBoilerplate=true`, `chunk-tokens=350`,
Produkt `db2-zos`). Ohne Produktfilter schaltet der Chunker auf den
Nicht-IBM-Pfad (Tabellen werden in Prosa gemerged); die Messung vor dem Fix
reproduzierte den Fehler dort **nicht** — das ist beim Nachmessen der
Ausgangslage zu beachten.

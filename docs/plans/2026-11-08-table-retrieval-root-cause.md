---
status: active
updated: 2026-11-08
supersedes: []
---

# Tabellen-Retrieval: Ursache statt Boost

## Problem

Die Tabellen-Retrieval-Zahlen sind nicht belastbar:

- **Die Metrik ist zirkulär.** Alle 36 Fragen in
  `eval/questions-ibm-table-retrieval.yaml` enthalten wörtlich
  „Which table entry or value is listed for …“. Der empfohlene Boost-Gate
  matcht genau diese Phrase (`table-boost-query-terms=table entry,table value`).
  `DocTerm@10` prüft außerdem nur, ob der **Key** (z. B. `INTERCOM`) im
  Chunk-Text vorkommt — nicht, ob der Treffer eine Tabelle, die Gold-Section
  oder die gesuchte Zeile ist.
- **Die 31/36 sind deshalb kein Tabellen-Retrieval-Ergebnis.** Auf der
  tabellengebundenen Metrik (`TableSectionTerm@10`: Gold-Dokument +
  Gold-Heading + `chunk_kind=table` + Term) liegt der Boost bei 25/36,
  nicht bei 31/36; die 26/36 aus 11-07 sind `SectionTerm@10`, nicht
  tabellengebunden.
- **Live ist der Boost aus.** `KB_SEARCH_TABLE_BOOST` bleibt `0.0`; die
  Nutzerstichprobe (2/7) ist damit erwartbar. Eine Aktivierung würde die
  Metrik verbessern, aber die Ursache nicht beheben.

## Gemessene Ursachen

Reproduktion auf einer Kopie des Live-Index (38 095 Chunks, gleicher
Fingerprint), MCP-Paging bis Rang 200, `product` je Frage gesetzt,
`table_boost=0.0`. Die Termprüfung lief über den Snippet und ist damit eine
Untergrenze; die exakte Stage-Messung ist W1.

| Konfiguration | table-section-term erreichbar | davon Top-10 |
|---|---:|---:|
| Default (Cap 4, Heading-Vektor 14) | 18/36 | 9/36 |
| Cap 4 → 50 | 32/36 | 9/36 |
| Heading-Vektor 14 → 0 | 25/36 | 19/36 |
| Heading 0 + Cap 50 | 33/36 | 16/36 |
| Table-Boost 8.0 (Gates) | 31/36 | 25/36 |

Die Richtung ist eindeutig:

1. **Der Per-Document-Cap versteckt Tabellen-Evidenz.** Cap 4 → 50 hebt die
   Erreichbarkeit von 18 auf 32, ohne die Top-10 zu verbessern. Ein Tabellen-Chunk
   kann BM25-Rang 1 sein und trotzdem aus dem erreichbaren Fenster fallen, weil
   vier Prosa-Geschwister desselben Dokuments vor ihm liegen.
   Beispiel `table-retrieval-21` (`AES Master Key`): Tabelle ist BM25-#1
   (Score 81,7), in Hybrid fehlt sie; mit Heading 0 ist sie Rang 2, mit Cap 50
   Rang 65.
   Code: `MmrDiversifier.selectWithReachable`,
   `LuceneSearchIndex.hybrid` (`anchorChunks` nur unscoped).
2. **Der Heading-Vektor-Rerank verdrängt exakte Tabellen-Evidenz.** Der
   Multiplikator ist bis ×15 (`heading-vector-boost=14`), pro Dokument
   min-max-normalisiert. Eine semantisch verwandte Prosa-Section im selben
   Dokument wird gehoben, die Tabelle mit dem exakten Zellterm nicht. Mit
   Heading 0 steigt die Top-10-Ausbeute von 9 auf 19/36.
   Code: `LuceneSearchIndex.hybrid` Zeilen 507–550.
3. **Die Kandidatenunion ist nicht das Hauptproblem.** BM25 allein erreicht
   25/36 tabellengebundene Treffer, die Union mit KNN 29/36 (Snippet-Term-
   prüfung). Cap50/Heading0 erreichen 32–33, weil der Cap die erreichbare
   Menge verändert; die Zahlen sind **nicht additiv** und keine
   Obergrenze. Die exakte Stage-Matrix kommt aus W1. Ein Tabellen-Zweig kann
   die Union zusätzlich erweitern.
4. **Ein Fall ist Parser/Chunker, nicht Ranking.** `table-retrieval-08`
   (`ADMIN_CMD`) hat im Gold-Abschnitt **keinen** `TABLE`-Chunk. Beleg:
   Doc 101, Gold-Section „ADMIN_CMD - run administrative commands“, 37 Chunks
   mit dem Term in der Section, davon 0 mit `kind=TABLE`; der Tabellentext
   liegt in `PROSE`. Das ist ein separater Backlog-Punkt (Full-Rescan), kein
   Ranking-Fix. Q08 wird in `src/test/resources/table-eval/table-exclusions.tsv`
   mit Doc/Section/Kind-Zählung geführt; die Zielmenge wird erst nach der
   exakten Gold-Chunk-Auflösung (inkl. Kind-Sections) daraus abgeleitet.
   `EvalRunner` schreibt `table_target_total`/`table_target_ids` in
   `eval-report.json`; das Gate liest **nur** diese Werte (kein YAML-Parser,
   kein Zugriff auf `src/test/resources` aus dem Jar). Die TSV ist
   menschliche Evidenz, keine Laufzeitquelle. Wenn die Auflösung dort doch
   einen TABLE-Chunk findet, bleibt Q08 in der Menge.

## Ziel

- Eine **tabellengebundene, nicht zirkuläre Metrik** ist die primäre Messgröße.
- Tabellen-Evidenz wird durch **Retrieval-Struktur** gefunden, nicht durch
  einen Score-Multiplikator.
- `KB_SEARCH_TABLE_BOOST` bleibt `0.0`; der Boost ist kein Bestandteil der
  Lösung.
- Queries, für die der Tabellenmodus nicht aktiv ist, bleiben in
  Chunk-IDs, Scores und Ranks byte-identisch; `table_rank` wird bei null
  nicht emittiert.
- Die bestehenden IBM-/Chunking-/Spring-/Spring-Batch- und
  Answerability-Gates bleiben grün.

## Nicht-Ziele

- Kein Parser-/Chunker-Umbau in diesem Plan (Q08, 82 verpasste
  Zwei-Spalten-Tabellen bleiben Backlog).
- Keine Row-/Cell-Level-Lucene-Dokumente in dieser Welle. Row-Level ist ein
  separater Plan, falls W2 die Recall-Ziele verfehlt; er braucht
  Re-Parenting auf `parent_chunk_id`, Zitat-/Reader-Vertrag und eine
  Index-Statistik-Anpassung.
- Kein neues MCP-/`SearchRequest`-Pflichtfeld; `table_rank` ist additiv.
- Kein Default-Wechsel für `table-boost`.

## Design

### W1 — Korrekte Metrik und Stage-Diagnostik

**Metriken** in `EvalRunner`/`EvalReport`/Diagnostics ergänzen:

- `TableSection@k`: Gold-Dokument + Gold-Heading + `chunk_kind=table`.
- `TableDocTerm@k`: Gold-Dokument + `chunk_kind=table` + Term.
- `TableSectionTerm@k`: Gold-Dokument + Gold-Heading + `chunk_kind=table` + Term.
- `TableSectionTermStrict@k`: wie oben, aber mit reinem normalisiertem
  Heading-Substring (kein Parent-Prefix); nur Diagnose.
- `TableSectionTerm@k` ist das primäre Ziel. `TableDocTerm@k` wird
  **berichtet**, hat aber kein Akzeptanzziel (es ist ≤ `DocTerm@10` = 18/36
  ohne Boost).
- `EvalReport` trägt zusätzlich `tableIntentActive` je Frage sowie
  `tableIntentFalsePositive`/`tableIntentRecall` für den
  Intent-Negativ-Satz.
- `DocTerm@k` bleibt Vergleichswert und wird in `docs/SEARCH.md` ausdrücklich
  als **nicht tabellengebunden** markiert.

**Gold-Chunk-Auflösung** im Eval-Lauf (ohne Schemaänderung):

- `SectionRepository.findByDocId(docId)` liefert `SectionRecord`; ein neuer
  `HitMatcher.matchesTableSection(long docId, String headingPath, Set<Long>
  docIds, String headingContains)` ist **ein** Helper für Treffer und
  Gold-Chunks:
  1. `headingMatches(actual, expected)` ist true ⇒ Treffer.
  2. Hat `expected` führende Nummern, ist `actual` eine **Kind-Section**,
     wenn die führenden Nummern des tatsächlichen Leafs mit
     `expectedNumbers + "."` beginnen **und** `words(actual)` alle
     `words(expected)` enthalten. Damit matcht
     `Title > 6.3 Orchestration > 6.3.1 Details` das Gold `6.3
     Orchestration`, aber nicht `6.30`.
  3. Ohne Nummern: normalisierter Segment-Match
     `actual.equals(expected) || actual.contains(" > " + expected + " > ")
     || actual.endsWith(" > " + expected)`. Der Dokumenttitel-Präfix
     (`HeadingPaths.compute`) wird dadurch nicht zum Problem.
  Diese Definition gilt **identisch** für `SearchHit.headingPath` und
  `SectionRecord.headingPath` der Gold-Chunks. `TableSectionTermStrict@k`
  (reiner Substring, ohne Kind-Regel) bleibt als separater Diagnosewert
  erhalten. Test mit realistischem `title > 6.3 > 6.3.1`-Pfad.
- `ChunkRepository.findByDocId(docId)` liefert `ChunkRecord`; Chunks, deren
  `sectionId` in der passenden Section-Menge liegt, werden nach Term und
  `kind=table` gefiltert. Kind- und Term-Prüfung nutzen den vollen
  Chunk-Text, nicht den Snippet.
- `EvalMetricsTest` pinnt den Fall „nummeriertes Eltern-Heading `6.3`,
  Tabelle in `6.3.1`“ als Treffer.

**Stage-Diagnostik** additiv in `SearchExplanation` (nicht in `SearchResult`,
damit MCP/HTTP unverändert bleiben):

- `SearchStages`: `bm25Ranks`, `vectorRanks`, `tableRanks`, `fusedScores`,
  `preMmrScores`, `mmrOrder`, `tableBranchActive`, `tableIntentPrefilter`,
  `tableIntentFinal`, `tableIntentRarityEvaluated`.
  `tableIntentPrefilter` wird in `SearchService.execute` einmal aus den
  billigen Regeln berechnet und in **jedes** `SearchOutcome` kopiert
  (keyword/vector/hybrid/auto), auch bei `table-branch-enabled=false`;
  `tableIntentFinal` ist das Ergebnis inkl. Rarity und nur gesetzt, wenn
  `termStats` lief. `EvalReport` berichtet beide plus
  `tableIntentRarityEvaluated`, damit Baseline- und Branch-Läufe
  vergleichbar bleiben.
- `SearchOutcome` trägt die Maps additiv; `LuceneSearchIndex.hybrid` füllt sie
  in jedem Lauf. `SearchService.explain` reicht sie in `SearchExplanation`.
- Die Maps sind klein (`candidatePool` Default 60 + 50 KNN + 20 Tabellen =
  130 Kandidaten) und werden mit dem bestehenden
  `SearchResultCache` gecacht. Ein Cache-Hit behält damit seine Stages; der
  Eval-Warmup ist unkritisch.
- `EvalRunner` schreibt pro Frage ein `eval-table-diagnostics.json` (neben
  dem bestehenden `eval-diagnostics.md`) mit
  `goldChunkIds`, `goldTableChunkIds`, `inBm25Top60`, `bm25Rank`,
  `inKnnTop50`, `knnRank`, `inFused`, `inPreMmr`, `finalRank`,
  `tableBranchRank`, `tableBranchActive` und den neuen Metrik-Flags.
- Aggregat: `BM25Recall@60`, `KNNRecall@50`, `UnionRecall`, `FusionRecall`,
  `PreMMRRecall`, `FinalRecall@10` plus Konversionsraten.
- Die vom Gate gelesenen Werte stehen mit **exakten JSON-Keys** in
  `eval-report.json` (`@JsonProperty`): `corpus_fingerprint`,
  `corpus_content_sha256`, `eval_file_sha256`, `table_target_total`,
  `table_target_ids`, `table_target_anchors`, `table_excluded_anchors`,
  `table_section_count`, `table_section_rate`, `table_doc_term_count`,
  `table_doc_term_rate`, `table_section_term_count`,
  `table_section_term_rate`, `table_section_term_strict_count`,
  `doc_term_count`, `doc_term_rate`, `section_count`, `section_rate`,
  `section_term_count`, `table_branch_enabled`, `table_boost`,
  `table_branch_weight`, `table_branch_top_k`,
  `table_branch_active_questions`, `table_branch_weight_unscoped`,
  `table_intent_max_doc_freq_ratio`, `table_intent_prefilter_count`,
  `table_intent_final_count`, `table_intent_rarity_evaluated`,
  `table_intent_false_positive_count`, `table_intent_recall_rate`,
  `intent_probes`. `intent_probes=true` nur im Negativ-Satz; sonst sind
  die beiden Intent-Metriken null (kein 36er-„false positive“).
  `table-gate.sh --accept` lehnt einen Lauf mit
  `table_branch_enabled=false`, `table_boost>0`, effektivem Weight 0 oder
  `table_branch_active_questions=0` ab. `eval-table-diagnostics.json` ist nur das
  Detailartefakt.
- `table_target_total` ist eine **Zeilenzahl** (Fragen mit mindestens einem
  Gold-Tabellen-Chunk), keine Chunk-Zahl. `table_target_ids` ist die
  zugehörige Gold-Chunk-Menge für die Stage-Diagnostik. Ein
  `EvalMetricsTest` erzwingt diese Definition.
- Invariante: `table_target_total + dokumentierte Ausschlüsse == 36` für
  blind **und** natural (fresh12: 12). Eine Frage, die ohne dokumentierten
  Ausschluss auf null Gold-Tabellen-Chunks fällt, lässt Gate und Test
  fehlschlagen, statt den Nenner still zu verkleinern.
- W1 pinnt `scripts/table-target.json` als **Map pro Satz**
  (`blind`, `natural`, `fresh12`), jeweils
  `{corpus_content_sha256, eval_file_sha256, table_target_total, anchors,
  excluded_anchors}` (checked in). `table-gate.sh --set=blind|natural|fresh12`
  prüft den passenden Eintrag. `EvalRunner` schreibt dieselben Felder
  nach `eval-report.json`: `corpus_fingerprint` (kanonisch
  `chunks:documents:maxRev:sha256`), `corpus_content_sha256` (nur der
  sha256-Anteil, rescan-stabil), `eval_file_sha256`,
  `table_target_anchors`, `table_excluded_anchors`,
  `table_target_total`, `table_target_ids` (nur Diagnose).
  `anchors` sind content-stabil (`external_id`, `heading_contains`,
  `must_contain_terms`), keine rohen Chunk-IDs.
  `table-gate.sh --set=<name>` prüft **zuerst** fehlenden/leeren Pin, dann
  `corpus_content_sha256`, `eval_file_sha256`, `table_target_total` und
  die Anker-Mengen. Pin und Akzeptanzläufe werden auf der **38
  095-Chunk-Live-Index-Kopie** erzeugt (nicht auf dem 35 837-Dev-Index);
  das wird im Report gedruckt. Erst danach wird
  `T = ceil(0.80 * table_target_total)` berechnet. Jede Abweichung, ein
  leerer Report oder ein falscher Hash endet mit Exit != 0. Der kanonische
  `corpus_fingerprint` wird gedruckt, aber nicht über Rescans hinweg
  gepinnt.

**W1 ist die Messgrundlage für die W2-Entscheidung, nicht für den W2-Bau:**
Die exakten Stage-Zahlen und die Zielmenge werden vor dem Default-Flip
erhoben; die snippet-basierten Werte oben sind nur die Motivation. W2 wird
prototypisch mit `enabled=false/true` gemessen; erst diese Messung entscheidet
über den Default.

**Realistischer Eval-Satz** `questions-ibm-table-natural.yaml`:

- **Genau 36 Zeilen**, dieselben Gold-Anker wie der blinde Satz
  (`external_id`, `heading_contains`, `must_contain_terms`), je eine
  natürliche Formulierung ohne `table entry`/`table value`. Jede Zeile
  trägt eine Spalte `activate_via` (`lookup`, `identifier`, `cell`) und
  mindestens ein Gate-Signal; die Beispiele sind „Which value is
  documented for Adapter?“ (`lookup`), „What does INTERCOM mean in
  CICS?“ (`cell`) und „Where is SQLF_KTN_CPUSPEED defined?“ (`lookup`).
  Die 36 Zeilen sind die Pass/Fail-Zielmenge; `table_target_total` zählt
  nur diese Zeilen (minus dokumentierte Ausschlüsse). Gegen die neue
  Zirkularität: **mindestens 12 `cell`/`identifier`-Zeilen**; die
  `identifier`-Zeilen sind mit `IdentifierExtractor` stub-testbar, die
  `cell`-Zeilen werden im opt-in Live-Test geprüft. Die verbleibenden
  Zeilen aktivieren über ein Lookup-Wort. Zusätzlich wird eine
  Teilmenge ohne Gate-Wort formuliert und nur als
  `table_intent_recall`-Diagnose berichtet.
- Ein Test erzwingt, dass **keine** Frage in natural, intent-negative und
  fresh12 die Gate-Phrase `table entry`/`table value` enthält.
- **Separater Negativ-Satz** `questions-ibm-table-intent-negative.yaml` mit
  **12 bewusst lookup-freien Paraphrasen** (kein Lookup-Wort, kein
  `IdentifierExtractor`-Treffer, kein zellförmiges Token), z. B. „How is
  Adapter used in service flows?“. Jede Zeile trägt dieselben gültigen
  Gold-Anker (`external_id`, `heading_contains`) wie ihre Quellzeile,
  damit `EvalRunner` sie nicht als invalid überspringt. Diese 12 sind
  **nicht** Teil der Pass/Fail-Zielmenge; ihre Trefferquote und
  Gate-Aktivierung werden nur als `table_intent_recall`/
  `table_intent_false_positive` berichtet.
- Der Satz ist eine **Formulierungs-Robustheitsprüfung**, kein sauberer
  Holdout: die Anker waren bereits durch Boost-Tuning belastet.
- Zusätzlich **frische 12 Anker** `questions-ibm-table-fresh12.yaml` aus
  Tabellenzeilen, die nicht in den 36 vorkommen (Doc, Heading, eindeutiger
  Zellterm in `must_contain_terms`, `kind=table`), bis zum Schluss als
  Holdout zurückgehalten. Das
  ist **nicht** der alte `questions-ibm-table-retrieval-holdout.yaml`
  (12/12 mit Boost, verbrannt); nur fresh12 ist die Co-Bedingung.
  Konstruktionsregel: jede der 12 Fragen enthält ein **Lookup-Wort oder
  einen Identifier** (nicht die Rarity-Regel), damit die Gate-Positivität
  auch mit Stub-`TermStats` gilt; mindestens 6 aktivieren über einen
  Identifier (stub-testbar), nicht über ein Lookup-Wort. Zellterm-Zeilen
  sind im Holdout nicht nötig und würden nur im Live-Test geprüft. Auswahl und Prüfung
  stehen in `src/test/resources/table-eval/fresh12.tsv`; die 12 werden
  nicht zum Tuning verwendet. Lauf 5b ist der `enabled=false`-Control.
- Alle drei Sätze existieren identisch unter `src/main/resources/eval/` und
  `src/test/resources/eval/` (AGENTS.md).
- Ein **unscoped**-Lauf (`--kb.eval.ignore-product=true`) für den MCP-Default
  und ein **auto**-Lauf für das echte Mode-Routing.

**Messinfrastruktur korrigieren:**

- `scripts/table-retrieval-audit.sh` defaultet auf den 36er-Satz und
  prüft die Sperre über `instance.json`-PID + `kill -0` (Muster
  `scripts/release-check.sh`); `flock` ist **kein** gültiges Signal, weil
  `KbInstanceLock` `FileChannel.tryLock()`/fcntl nutzt und die Datei nie
  löscht. Der JVM-`KbInstanceLockException` bleibt der Backstop.
  Das Skript dokumentiert die Boost-Env und gibt den kanonischen
  Fingerprint (`chunks:documents:maxRev:sha256`) aus.
- Ein separates `scripts/table-gate.sh` mit `TableSectionTerm@10` als
  Primärziel. `table-gate.sh` braucht keine committete Ranking-Baseline:
  es prüft den Pin in `scripts/table-target.json`, den kanonischen
  Fingerprint und den 80-%-Schwellwert. Der natural-Baseline-Report wird
  lokal mit `--record` nach `$KB_HOME/eval/table-baseline/` geschrieben (nicht
  committed; deployment-lokal).

### W2 — Tabellen-Evidenz als eigener Retrieval-Zweig

**Intent-Klassifikation** (`TableIntent`, deterministisch, testbar,
**unabhängig von der Tabellen-Retrieval selbst**):

Zweistufig: `TableIntent.prefilter(rawQuery)` liefert `Signal` mit
Lookup-Wort-Treffer, `IdentifierExtractor`-Treffer und den zellförmigen
Kandidatentokens (billig, ohne Index). Nur wenn `Signal` Kandidatentokens
enthält, ruft `SearchService` `index.termStats` und danach
`TableIntent.lookup(Signal, TermStats, maxDocFreqRatio)` auf. `lookup` ist
true, wenn mindestens eines gilt:

- Die Query enthält ein **Lookup-Wort** (case-insensitiv, auf den
  English-Stem normalisiert): `entry`, `value`, `row`, `column`, `cell`,
  `field`, `parameter`, `attribute`, `definition`, `option`, `property`,
  `list`, `define`, `mean`, `stand for`, `support`, sowie die Phrasen
  `table entry`, `table value`, `table row`, `table column`.
  Die Normalisierung nutzt denselben `EnglishAnalyzer` wie
  `BODY_STEMMED`, damit `support/supports/supported`, `define/defines/
  defined/defining`, `mean/means/meaning` und `list/lists/listed` gemeinsam
  matchen; `meant` wird als irreguläre Form separat gemappt. Eine
  `AnalyzerFactory` exponiert **beide** Analyzer (`BODY` und
  `BODY_STEMMED`); Mehrwort-Einträge wie `stand for` werden auf der rohen,
  lowercased Query vor der Analyse gematcht, damit `EnglishAnalyzer` das
  `for` nicht als Stoppwort entfernt. `table` **allein** zählt nicht:
  „How do I lock a table
  explicitly?“ ist kein Lookup.
- `IdentifierExtractor.extractQuery(query)` ist nicht leer
  (`SQLCODE -803`, `DFHIR000`, `SC31-8134`).
- Die Query enthält ein **zellförmiges Single-Token**, das im Index
  **selten** ist:
  - all-caps Token mit ≥ 5 Buchstaben (`INTERCOM`, `READCFG`, `DRDAONLY`,
    `VARBINARY`, `MON_GET_CF`, `SQLF_KTN_CPUSPEED`),
  - Token mit `_` oder dem Muster `[A-Z]{2,}[0-9]`.
  Das Token wird mit dem **BODY-Analyzer** tokenisiert. Dafür wird der
  private `createAnalyzer` durch einen geteilten
  `LuceneSearchIndex.bodyAnalyzer()`-Accessor (oder eine kleine
  `AnalyzerFactory`) ersetzt; `TableIntent` analysiert gegen
  `LuceneFields.BODY` und übergibt den entstandenen Term an
  `SearchIndex.termStats`. Nur wenn genau **ein** Term entsteht und
  `0 < df(term) <= max(10, round(ratio * docCount))` gilt, ist es ein
  Zellterm. `docCount` ist `IndexReader.numDocs()` = **Chunks** (ca.
  38 095, nicht die 207 Dokumente). Formen, die die Shape-Vorfilter nicht
  erfüllen (`X'C5'` ohne `_`/`[A-Z]{2,}[0-9]`, `DL/I`,
  `spring.profiles.active`), lösen die Rarity-Regel **nicht** aus;
  sie werden über Lookup-Wörter (`value`, `defined`, `property`) oder
  `IdentifierExtractor` abgedeckt. Ein Analyzer-Test pinnt die Termzahlen
  für `X'C5'`, `DL/I`, `spring.profiles.active`, `SQLF_KTN_CPUSPEED`.
  `df=0` (Tippfehler/unbekannt) zählt nicht als selten.
  Der Schwellwert ist `kb.search.table-intent-max-doc-freq-ratio`
  (Default 0,002, Untergrenze 10).
  Damit fallen `EVALUATE`, `PERFORM`, `NOHANDLE` heraus, obwohl sie
  all-caps sind.

Der Gate ist **nicht selbstreferenziell**: er benutzt nur die Query und die
Index-Dokumentfrequenz, nicht die Treffer des Tabellen-Zweigs. `TermStats`
wird nur berechnet, wenn `table-branch-enabled=true` **und** die billigen
Regeln (Lookup-Wort, `IdentifierExtractor`, zellförmiges Token) mindestens
ein Kandidatentoken liefern; sonst wird `termStats` übersprungen. Die
Berechnung läuft einmal auf der **Rohquery** (`SearchService`), nicht auf der
expandierten Query; das Ergebnis wird als `TableIntent.Signal` an
`LuceneSearchIndex` durchgereicht.

Die additive `SearchIndex`-Überladung
(`search(request, vector, Signal)`, Default delegiert an die 2-Arg-Methode)
wird **nur** aufgerufen, wenn `table-branch-enabled && signal.lookup()`;
sonst bleibt der bestehende 2-Arg-Aufruf. Mockito-Stubs in
`SearchServiceTest` werden für den 3-Arg-Fall ergänzt. Bei
`TermStats.UNAVAILABLE` gilt nur die Lookup-Wort-/Identifier-Regel; das wird
geloggt.

Beispiele: `What is a transaction?` und `How does CICS handle abends?` sind
false; `What does INTERCOM mean?`, `Where is SQLF_KTN_CPUSPEED defined?`,
`Which columns are in the EXPLAIN_OPERATOR table?` und
`Which property activates spring.profiles.active?` sind true.
`X'C5'`, `DL/I` und `8 PB` sind **allein** false (Mehrfach-Token bzw.
Zahl); in den Eval-Fragen sind sie über `table entry`/`value` abgedeckt.
Das wird als Grenze dokumentiert, nicht versteckt.

**Tabellen-Zweig.** `tableBranchActive = TableBranchPolicy.active(scopedRequest, signal, queryVector != null)`; das ist die **einzige** Definition (enabled, lookup, effective weight > 0, `tableBoost == 0`, Embedding verfügbar). `SearchService` übergibt `embeddings.available()`, der Index `queryVector != null`; der Index ruft dieselbe Policy nach der Scope-Auflösung erneut auf und verlangt zusätzlich eine nicht-leere Vector-Branch. Nur dann läuft der Zweig:

- Dieselbe **vollständige** BM25-Query (`queries.build(request,
  QueryParser.Operator.OR, false)`, inkl. Produkt-/Phrasen-/CICS-/DB2-/
  Spring-Boosts und bereits enthaltenem `filter(request)`), nur ohne
  Identifier-MUST. **OR ist für den Tabellen-Zweig fest**, weil ein
  Tabellen-Chunk alle Query-Tokens enthalten müsste, sonst leer; der
  Haupt-BM25 behält sein Produkt-AND/OR. Sie wird als
  `MUST` mit **einem** zusätzlichen `chunk_kind=table`-FILTER umschlossen:
  `MUST builtQuery + FILTER tableFilterOnly()`. Kein doppelter
  Produkt-/Sprachfilter.
  `build(..., false)` schaltet den Identifier-Pfad ab und verwendet dadurch
  `headingBoost` statt `identifierHeadingBoost` (beide Default 2.0); der
  Unterschied wird dokumentiert und ist bei den Defaults neutral.
- Top-N: `kb.search.table-branch-top-k` (Default 10), in
  `KbProperties` auf ≥ 1 validiert (0/negativ ⇒ 1 mit WARN).
- Ohne Identifier-MUST findet der Zweig Zell-Codes; der Identifier bleibt
  als normaler Query-Term enthalten.
- Bei `tableBranchActive=false` läuft der Zweig **nicht**; es gibt keine
  zusätzliche Suche, keine Branch-Kandidaten und keine Score-Änderung.
- `deep` wird im Index auf `hybrid` abgebildet und erbt den Tabellen-Zweig
  (inkl. Heading-Aus). Das ist beabsichtigt; Lauf 4b misst `deep` separat.
- Der Zweig lebt im **Hybrid-Pfad mit Embedding**. Ohne Query-Vektor
  (Embedding-Fallback) oder wenn Hybrid dokumentiert auf Keyword
  zurückfällt, läuft er nicht; `table_rank` bleibt null. Ein
  fehlgeschlagener Embedding-Self-Test ist **eine** mögliche
  DEGRADED-Ursache in `kb_health`/`kb_stats`; ein einzelner Request ohne
  Query-Vektor ist kein Health-Zustand. Das ist eine dokumentierte
  Grenze, kein stiller Verlust.
- `tableBranchActive` wird erst **nach** einer nicht-leeren Vector-Branch
  ausgewertet. Heading-Aus und Tabellen-Anchor gelten nur, wenn der Zweig
  tatsächlich läuft; bei Keyword-Fallback bleiben Heading-Rerank und Anchor
  unverändert. Ein Test prüft den Degraded-Fall.

**Fusion:**

- `RrfFusion` bekommt eine Drei-Listen-Überladung:
  `fuse(bm25, vector, table, k, bm25Weight, vectorWeight, tableWeight)`.
- Einfügereihenfolge und Tie-Order: **BM25 → Vector → Table**. Die
  Zwei-Listen-Überladung bleibt unverändert.
- `tableWeight`: `kb.search.table-branch-weight=-1` bedeutet
  „ableiten“ (scoped = `bm25Weight(request)` aus dem neuen
  `SearchWeights`-Helper, IBM/Spring Batch 5.0, Spring 1.0; unscoped =
  `kb.search.table-branch-weight-unscoped`, Default 1,0; gemessen, nicht
  die gedämpfte Vector-Branch). `LuceneSearchIndex.bm25Weight`
  delegiert an denselben Helper, damit Fusion und Policy nicht driften.
  Ein expliziter Wert
  `>= 0` überschreibt **sowohl** scoped als auch unscoped; dann ist
  `table-branch-weight-unscoped` nur bei `-1` wirksam. `0` bedeutet
  **Tabellenmodus aus** (kein Zweig, keine Heading-Aus, kein Anchor, kein
  Auto-Rerouting). `table-branch-weight-unscoped=0` schaltet den Modus nur
  für unscoped Queries ab; scoped bleibt unberührt. Negative Werte außer
  `-1` werden als 0 mit WARN behandelt. Sweep 1/3/5 scoped und
  0,4/1,0/3,0 unscoped.
- Tabellen-Zweig-Kandidaten werden in `byChunkId`, `fused`, `reranked` und
  die MMR-Kandidatenliste aufgenommen (`putIfAbsent`, BM25 behält den
  Snippet-Kandidaten). Für Branch-only-Treffer wird `rawScore` aus dem
  Tabellen-RRF-Wert gesetzt, damit `score_raw`/`score_boost` nie null sind.
- `tableRanks` wird separat geführt.

**Heading-Verhalten:**

- Wenn `tableBranchActive` **und `tableOrder` nicht leer**: der
  Heading-Vektor-Rerank wird für die gesamte Query deaktiviert
  (`headingSimilarity = Map.of()`, `applyHeadingBoost = false`). Nicht pro
  Chunk: die Prosa-Geschwister würden sonst weiter mit ×15 gehoben. Das
  reproduziert die gemessene Heading-0-Verbesserung. Ein Intent-Treffer
  ohne Tabellen-Kandidaten lässt den Heading-Rerank unangetastet; dafür
  gibt es ein Fixture.
- `HeadingTokenRerank` bleibt aktiv, weil er auf exakten Heading-Tokens
  basiert und nicht auf einem Embedding-Prior.
- Für `tableBranchActive=false` bleibt der Heading-Rerank unverändert.

**Cap/Anchor:**

- Nur im Tabellenmodus wird der **Top-1 des Tabellen-Zweigs** cap-exempt
  (`anchorChunks`). Der globale BM25-Top-1-Anker bleibt unscoped; **keine**
  globale Anchor-Änderung. Die Messung zeigt, dass der Anchor allein die
  Top-10 nicht verbessert; er ist nur der Schutz gegen Cap-Verdrängung,
  nachdem der Tabellen-Zweig den Score liefert.
- Kosten: `selectWithReachable` mit `limit > 0` nutzt ohnehin den
  `simulate`-Pfad mit Tokenisierung; der Anchor fügt nur einen Kandidaten-
  Body hinzu. Das +20-ms-Budget in Lauf 10 wird gemessen, nicht aus einem
  Pfadwechsel abgeleitet; bei Überschreitung wird `table-branch-top-k`
  gesenkt.
- Kein Anchor für jeden Dokument-Top-1; die frühere Chunking-Regression
  (1.000 → 0.966) wird nicht wiederholt.

**`auto`-Modus:**

- **Zielzustand (Änderung):** `SearchService.execute` löst **zuerst den
  Scope** (`resolveAutoScope`) und danach den Modus (`resolveAutoMode`)
  auf; heute ist es umgekehrt. `resolveAutoMode` verwendet
  `TableBranchPolicy.active(scopedRequest, signal, embeddings.available())`:
  `table-branch-enabled && signal.lookup() && effectiveTableWeight(scoped) > 0
  && tableBoost == 0 && embeddingsAvailable`.
- Ist das true, wird die Query als **hybrid** aufgelöst (auch bei
  Identifier), damit der Tabellen-Zweig läuft. Sonst bleibt das bisherige
  Routing: Identifier → `keyword`, sonst `hybrid`.
- `effectiveTableWeight(scoped)` nutzt dieselbe Auflösung wie der Index:
  expliziter `table-branch-weight >= 0` überschreibt; `-1` leitet scoped aus
  `bm25Weight` und unscoped aus `table-branch-weight-unscoped` ab.
- Beispiele: `table-branch-weight=0` ⇒ nie Auto-Hybrid, auch nicht bei
  unscoped 0.4. `table-branch-weight=-1` + `weight-unscoped=0` ⇒ scoped IBM
  bleibt Auto-Hybrid (bm25Weight 5.0), unscoped nicht.
- Das `Signal` wird einmal in `SearchService` auf der Rohquery berechnet und
  an den Index durchgereicht; die Expansion (Deutsch→Englisch) ändert den
  Gate nicht mehr.
- Bei `table-branch-enabled=false` oder `tableBoost>0` ist das Routing
  byte-identisch zum Vorzustand (Control-Run 0c).
- Das ist eine gemessene Verhaltensänderung, kein stiller Default; der
  `auto`-Lauf in der Eval-Matrix entscheidet.

**Sichtbarkeit:**

- `SearchHit` erhält additiv `tableRank` (Integer, null außerhalb des
  Tabellen-Zweigs); MCP/UI emittieren `table_rank` nur, wenn er nicht null
  ist. Damit bleibt die Nicht-Tabellen-Antwort unverändert.
- `candidate_matches` ist im Tabellenmodus die Union inkl.
  Tabellen-Zweig; `score_raw` enthält den Tabellen-RRF-Beitrag. Beides wird
  in `docs/SEARCH.md` dokumentiert.
- `keyword_rank`/`vector_rank` bleiben unverändert (null für
  Branch-only-Treffer); `table_rank` erklärt den dritten Zweig.

**Konfiguration:**

```text
kb.search.table-branch-enabled: true           # ${KB_SEARCH_TABLE_BRANCH_ENABLED:true}
kb.search.table-branch-top-k: 10               # ${KB_SEARCH_TABLE_BRANCH_TOP_K:10}
kb.search.table-branch-weight: -1               # ${KB_SEARCH_TABLE_BRANCH_WEIGHT:-1}; -1=ableiten, 0=aus
kb.search.table-branch-weight-unscoped: 1.0     # ${KB_SEARCH_TABLE_BRANCH_WEIGHT_UNSCOPED:1.0}
kb.search.table-intent-max-doc-freq-ratio: 0.002 # ${KB_SEARCH_TABLE_INTENT_MAX_DOC_FREQ_RATIO:0.002}
```

`KB_SEARCH_TABLE_BRANCH_ENABLED=false` ist der Kill-Switch.
`table-boost` bleibt unverändert `0.0`.

**Default-Disziplin:** Der Zweig wurde mit `enabled=false` gebaut, auf allen
Gates gemessen und danach auf `true` geflippt. `TableBranchConfigGuard`
deaktiviert ihn bei `table-boost>0`.

### W2-Restfälle (keine eigene Welle)

- **Identifier-Tabellen:** Der Tabellen-Zweig ohne Identifier-MUST findet
  Zell-Codes. Fixture mit einem tatsächlich extrahierten Identifier
  (`DFHIR000`, `SC31-8134`), nicht mit `X'C5'` (das extrahiert
  `IdentifierExtractor` nicht). `X'C5'` bleibt ein separater Zelltoken-Test.
- **Sehr große Tabellen** (z. B. `MON_GET_CF`, 4 638 Zeichen): Der
  Tabellen-Zweig hat nur 4 100 Tabellen als Kandidaten und umgeht die
  Längenkonkurrenz gegen 34 000 Prosa-Chunks. Test mit einer übergroßen
  Tabelle.
- **Q08** (`ADMIN_CMD`, kein TABLE-Chunk): Backlog, Full-Rescan nötig.
- Diese Fixtures sind Teil von W2-Schritt 13, nicht eine dritte Welle.

## Umsetzungsschritte

Der Plan wird in **zwei Wellen** umgesetzt; W2 sind **zwei Commits**
(`enabled=false` und separater Flip). W1 ist unabhängig shippbar und
Voraussetzung für die W2-Messung; nur W2 braucht die Zielentscheidung.

**W1 — Messung (eigener Commit, keine Ranking-Änderung)**

1. `EvalRunner`/`EvalReport`: `TableSection@k`, `TableDocTerm@k`,
   `TableSectionTerm@k` + Gold-Chunk-Auflösung über
   `HitMatcher.matchesTableSection(...)` (eine Signatur für Treffer und
   Gold-Chunks). `EvalReport` übernimmt den kanonischen
   `StatsService.corpusFingerprint()` (`chunks:documents:maxRev:sha256`)
   plus `corpus_content_sha256` (nur sha256) und `eval_file_sha256` als
   Top-Level-Felder, damit `table-gate.sh` nicht auf den 4-Feld-Fallback
   angewiesen ist. Die vier Schalter `kb.search.table-branch-*`
   (`enabled=false`, `weight=-1`, `top-k=20`, `weight-unscoped=0.4`)
   werden bereits in W1 in `KbProperties`/`application.yml` deklariert und
   in den Report geschrieben; W2 verdrahtet nur ihre Verwendung.
   Der bestehende 21-Arg-`EvalReport`-Konstruktor bleibt als
   Delegating-Konstruktor mit Defaults erhalten; alle
   `SearchHit`-Kompatibilitätskonstruktoren übergeben `null` für
   `tableRank`.
2. `SearchOutcome` additiv um `SearchStages` erweitern
   (`SearchStages.EMPTY`, Kompatibilitätskonstruktoren für die bestehenden
   `new SearchOutcome`-Aufrufe in `LuceneSearchIndex`); `SearchExplanation`
   additiv um `SearchStages` (`SearchExplanation.of` bleibt gültig). Die
   beiden Rerank-Rebuilds in `SearchService` (Passage- und
   Cross-Encoder-Pfad) müssen `outcome.stages()` in das neue `SearchOutcome`
   kopieren, sonst sind die Stages in `deep`/Spring-Batch leer.
3. `LuceneSearchIndex` füllt die Ranking-Stage-Maps;
   `SearchService.execute` berechnet `tableIntentPrefilter` einmal und
   kopiert es in jedes `SearchOutcome` (auch keyword/vector/auto);
   `SearchService.explain` reicht die Stages durch. `SearchResult`/MCP
   bleiben unverändert.
3b. `TableIntent.prefilter` (Lookup-Wort, `IdentifierExtractor`,
   Shape-Kandidat; **ohne** `TermStats`) + `tableIntentPrefilter` in
   `SearchStages`; Unit-Tests. Die Rarity-Auswertung folgt in W2.
3c. `EvalRunner --kb.eval.capture=<run-dir>` (Writer +
   `<run-dir>/<set>.json`) gehört zu W1, damit 0a/0b/0d/0e auf dem
   **W1-Build** erzeugt werden
   und der Byte-Identitäts-Vergleich nach W2 gegen einen echten
   Pre-Change-Stand läuft.
4. `questions-ibm-table-natural.yaml`,
   `questions-ibm-table-intent-negative.yaml`,
   `questions-ibm-table-fresh12.yaml` in **beiden**
   Ressourcenverzeichnissen (`src/main/resources/eval/`,
   `src/test/resources/eval/`) plus `src/test/resources/table-eval/`-TSV
   und `table-exclusions.tsv`; Tests gegen die Gate-Phrase.
   `EvalQuestion` erhält ein nullable `activateVia` (`lookup|identifier|
   cell`), `EvalSetLoader` reicht es durch; andere Sätze bleiben ohne
   Wert. Ein Loader-Test stellt sicher, dass ein unbekanntes YAML-Feld
   weiterhin abgelehnt wird.
5. `scripts/table-retrieval-audit.sh` (Default 36er, `.kb.lock`,
   kanonischer Fingerprint) und `scripts/table-gate.sh` + Baseline-Report
   für den natural-Satz mit `table-branch-enabled=false`. Die Baseline
   wird mit `scripts/table-gate.sh --record` nach
   `$KB_HOME/eval/table-baseline/` geschrieben (gitignored,
   deployment-lokal; **nicht** in `$KB_EVAL_BASELINE`/`$KB_HOME/eval/baseline`,
   damit `eval-gate.sh`/`release-check.sh` grün bleiben); der Report
   enthält den Fingerprint und den gepinnten Zielumfang aus
   `scripts/table-target.json` (Map `blind`/`natural`/`fresh12`, je
   `{corpus_content_sha256, eval_file_sha256, table_target_total, anchors,
   excluded_anchors}`).
   `table-gate.sh` hat vier Modi: `--write-pin` (schreibt den Pin aus
   einem 0a/0b/5b-Report), `--record` (lokale Baseline),
   `--accept` (Akzeptanzlauf, lehnt `enabled=false`/`boost>0` ab) und
   `--compare <pre-w2-report>` (prüft die `Section@10`/`DocTerm@10`-Guards).
   `scripts/table-gate-selftest.sh` (analog `eval-gate-selftest.sh`) prüft
   Match, `total-1`, **Anker** hinzugefügt/entfernt, fehlenden Pin, leeren
   `table_target_total`/`table_target_ids` und falschen Fingerprint; jeder
   Fehlerfall muss mit Exit != 0 enden. `table_target_ids` muss nur
   nicht-leer sein, wird aber nicht gepinnt.
6. Doku W1: `docs/SEARCH.md` (Metrikdefinition, alte DocTerm-/SectionTerm-
   Werte als nicht tabellengebunden markieren; die
   `KB_SEARCH_TABLE_BOOST=8.0`-Empfehlung wird als überholt ersetzt),
   `docs/ARCHITECTURE.md` (Stage-Diagnostik).

**W2 — Tabellen-Zweig (eigener Commit, Default false, dann Messung)**

7. `TableIntent.lookup` (Rarity-Auswertung auf dem W1-`prefilter`) +
   Unit-Tests; `SearchService` berechnet `Signal` einmal auf der Rohquery
   aus `index.termStats` und reicht es über die additive
   `SearchIndex`-Überladung an den Index.
8. Neue Helper `LuceneQueryFactory.tableFilterOnly()` und
   `tableBranch(request, operator)` (MUST `build(..., false)` + FILTER
   `tableFilterOnly()`) + `RrfFusion`-Drei-Listen-Überladung.
9. `LuceneSearchIndex.hybrid`: Tabellen-Zweig mit vollständiger Built-Query
   als MUST, Heading-Aus, Tabellen-Anchor, Kandidaten in
   `byChunkId`/`fused`/`reranked`, `tableRank`, Diagnostik.
10. `SearchHit` additiv `tableRank`; `PassageReranker.withPassage`,
    `CrossEncoderReranker.withScore`, `KbToolCatalog.hitMap` und
    `SearchPageRenderer` kopieren/zeigen `table_rank`; Contract-Test
    erweitern. Die `kb_search`-Mode-Beschreibung in `KbToolCatalog`
    („auto nutzt keyword für Identifier“) wird um die
    Tabellen-Lookup-Ausnahme ergänzt.
11. `SearchWeights` (Produkt-/Scope-Gewichte) + `TableBranchPolicy`
    (enabled, lookup, effective weight, tableBoost, embedding) +
    `SearchService`: Scope vor Modus auflösen, `auto`-Routing über
    `TableBranchPolicy.active`; `LuceneSearchIndex.bm25Weight` delegiert an
    `SearchWeights`.
12. `TableBranchConfigGuard` (`@PostConstruct`) loggt WARN und setzt
    `table-branch-enabled=false`, wenn `table-branch-enabled=true` und
    `table-boost>0` gleichzeitig gesetzt sind. `docker-compose.yml` erhält
    die `KB_SEARCH_TABLE_BRANCH_*`/`KB_SEARCH_TABLE_INTENT_*`-Variablen in
    der `environment`-Allowlist (oder ein `env_file`), damit der
    Kill-Switch im Container ankommt.
13. Tests und Eval-Matrix; `scripts/table-branch-diff.py` vergleicht die
    W1-Captures (0d/0e) gegen die W2-Pendants (7/7d); bei grünen Gates
    separater Commit `enabled=true`, sonst bleibt der Default false.
14. Doku W2: `docs/USAGE.md`, `docs/OPERATIONS.md`, `docs/ARCHITECTURE.md`
    (Tabellen-Zweig, `table_rank`, `candidate_matches`/`score_raw`),
    `docs/SEARCH.md`, `docs/plans/README.md`; `AGENTS.md` um
    `mvn -Dtest=TableIntentLabelTest -Dkb.audit.intent=true test` in der
    Liste der opt-in-Audits ergänzen. In
    `docs/plans/2026-11-07-open-points-retrieval-layout-answerability.md`
    die verbliebenen Boost-Deployment-/`score_boost`-Stellen als überholt
    markieren.

## Tests

**Unit**

- `TableBranchPolicyTest` (parametrisiert): explicit weight `>=0` vs `-1`
  derive, scoped/unscoped, `0`, `-2`⇒0+WARN, `tableBoost>0`,
  `embeddings.available=false`, enabled=false; jede Kombination prüft
  `active` und den effektiven Weight.
- `TableRetrievalSetTest`: alle `lookup`-/`identifier`-Zeilen aus natural
  und fresh12 ⇒ `TableIntent.lookup=true` (Stub-`TermStats`); die
  `cell`-Zeilen werden im opt-in `TableIntentLabelTest` mit echtem
  `index.termStats` geprüft; alle 12 intent-negative-Zeilen ⇒ false.
- `TableIntentLabelTest` (opt-in, `-Dkb.audit.intent=true`): liest
  `src/test/resources/table-eval/intent-labels.tsv` (Spalten
  `question`, `expected_lookup`, `source`) **und** alle natural/fresh12-
  Zeilen mit `activateVia=cell`; schlägt bei Abweichung fehl. Das
  Label-Set enthält mindestens 30 kuratierte IBM-/Spring-/SpringBatch-
  Fragen; ohne Label-Datei oder ohne Index wird der Lauf **übersprungen**,
  nicht stillschweigend grün.
- `TableIntentTest`: Lookup-Wörter, seltene Single-Token-Zellterme
  (`INTERCOM`, `SQLF_KTN_CPUSPEED`, `MON_GET_CF`), Produkt-Stoppwörter;
  Negativfälle („How does CICS handle abends?“, „What is a transaction?“,
  „How do I lock a table explicitly?“ → false); Mehrfach-Token-Formen
  (`X'C5'`, `DL/I`, `8 PB`) sind **allein** false und nur über ein
  Lookup-Wort true. Dazu Kontraktionen/Abkürzungen (`what's`, `e.g.`,
  `and/or`) → false. Der Schwellwert `max(10, round(ratio * docCount))`
  wird mit einem kleinen Testindex geprüft, in dem die Untergrenze 10
  dominiert.
- `RrfFusionTest`: Drei-Listen-Fusion, Gewichte, Tie-Order
  BM25 → Vector → Table; Zwei-Listen-Ergebnis unverändert.
- `LuceneQueryFactoryTest`: `tableBranch(request, operator)` hat genau
  **einen** zusätzlichen FILTER (`chunk_kind=table`) und **keinen**
  doppelten Produkt-/Sprach-/Versions-/Lizenzfilter; Identifier-MUST fehlt
  im Tabellen-Zweig.
- `MmrDiversifierTest`: Tabellen-Anchor überlebt den Cap; Nicht-Anchor
  unverändert; `reachableCount` ohne Anchor unverändert.
- `EvalMetricsTest`: `TableSectionTerm` zählt nur Dokument+Heading+`table`+Term;
  Kind-Sections zählen; `table_target_total` ist die Zahl der Fragen mit
  mindestens einem Gold-Tabellen-Chunk (nicht die Chunk-Zahl);
  `table_target_ids` ist nur die Matching-Menge; eine synthetische Frage
  mit Gold-Section ohne `TABLE`-Chunk fällt aus der Zielmenge (Q08 selbst
  wird nur über den Pin/Ausschluss belegt).
- `SearchStagesTest`: `explain` liefert BM25-/Vector-/Table-Ranks und
  Pre-MMR-/MMR-Order; Cache-Hit behält Stages; Passage- und
  Cross-Encoder-Rerank kopieren die Stages.

**Integration (`LuceneSearchIndexTest`)**

- Fixture: Tabelle ist BM25-#1, vier Prosa-Geschwister mit höherem
  Heading-Score; Tabellen-Zweig + Heading-Aus ⇒ Tabelle in Top-10.
- Fixture: Tabelle nur im Tabellen-Zweig, nicht in BM25/KNN ⇒ Tabelle in
  Top-10 (Branch-Gewicht).
- Fixture: Tabelle BM25-#1, Cap 4 ⇒ Tabellen-Anchor verhindert
  Cap-Verdrängung.
- Fixture: Nicht-Tabellen-Query ⇒ `tableBranchActive=false`, Ergebnis und
  Scores byte-identisch zu `table-branch-enabled=false`.
- Fixture: `DFHIR000`/`SC31-8134` nur in Tabellenzelle ⇒ Tabellen-Zweig
  findet sie, weil der Identifier dort nur Query-Term ist und kein
  Identifier-MUST den Chunk ausschließt.
- Fixture: 4 638-Zeichen-Tabelle ⇒ Tabellen-Zweig findet sie.
- Fixture: `chunk_kind=prose`-Tabelle ⇒ Tabellen-Zweig findet sie nicht
  (dokumentierte Grenze).
- Fixture: `auto` + `TableIntent.lookup=true` + Identifier ⇒ hybrid, nicht
  keyword.
- Fixture: `auto` + Identifier ohne Lookup ⇒ keyword (unverändert).
- Contract: `kb_search`-Treffer enthalten `table_rank` **nur** im
  Tabellen-Zweig; außerhalb fehlt der Key vollständig (nicht `null`).
  `candidate_matches`/`score_raw` im Tabellenmodus sind dokumentiert und
  nicht null.
- Rerank-Contract: `PassageReranker` und `CrossEncoderReranker` erhalten
  `tableRank` bei `withPassage`/`withScore`; `deep` und Spring-Batch-Rerank
  verlieren das Feld nicht.
- Degraded-Contract: `keyword`-Mode, `vector`-Mode und Hybrid ohne
  Query-Vektor bleiben unverändert; der Tabellen-Zweig ist dort inaktiv und
  dokumentiert.
- Startup-Guard: `table-branch-enabled=true` + `table-boost>0` ⇒ WARN und
  Zweig aus.
- `TermStats.UNAVAILABLE` ⇒ nur Lookup-Wort-/Identifier-Regel; kein Fehler.
- `table-branch-weight=0` ⇒ kein Zweig, keine Heading-Aus, kein Anchor,
  kein Auto-Rerouting.
- Kontraktionen/Abkürzungen (`what's`, `e.g.`, `and/or`) aktivieren den
  Zweig nicht.
- `total_matches` bleibt mit Tabellen-Kandidaten cap- und
  fensterunabhängig (AGENTS-Invariante).
- `table_rank` überlebt Paging und `min-lexical-overlap`.

**Gate-False-Positives**

- Named-Cases: `How does CICS handle abends?`, `What is a transaction?`,
  `How do I lock a table explicitly?` ⇒ `TableIntent.lookup=false` und
  `tableBranchActive=false`.
- Corpus-Vergleich: Vor W2 wird für **alle** Fragen aus
  `questions.yaml` (Spring 33), `questions-ibm.yaml` (162),
  `questions-ibm-chunking.yaml` (29) und `questions-spring-batch.yaml`
  (22) ein `SearchOutcome`-Capture mit `table-branch-enabled=false`
  erzeugt (Läufe 0d/0e, je Satz ein `--kb.eval.file`-Lauf).
  `EvalRunner --kb.eval.capture=<run-dir>` schreibt pro Satz
  `<run-dir>/<set>.json` (z. B.
  `data/eval/table-branch-<UTC>/0d/questions-ibm.json`); der normale
  Eval-Report bleibt unter `<run-dir>/<set>/`. Damit überschreiben sich
  0d und 0e nicht. Die Post-W2-Pendants sind Lauf **7** (hybrid, paired
  0d) und **7d** (auto, paired 0e). Pro Frage:
  `{id, mode, requestedMode, chunkIds[], scores[], keywordRanks[],
  vectorRanks[], tableIntentPrefilter, tableBranchActive, buildSha}`.
  `tableIntentFinal`/`tableIntentRarityEvaluated` werden separat
  berichtet und nicht zwischen Pre- und Post-W2 verglichen.
  `scripts/table-branch-diff.py` vergleicht nach W2 **jede Frage mit
  `tableBranchActive=false`** exakt auf den Schlüsseln
  `id, mode, requestedMode, chunkIds[], scores[], keywordRanks[],
  vectorRanks[]` gegen das Capture (nicht nur gegen `enabled=false` und
  nicht gegen einen Prefilter-Schlüssel); Abweichung = Testfehler.
  Übergänge `tableIntentPrefilter=true → tableIntentFinal=false` werden
  separat mit `tableIntentRarityEvaluated=true` berichtet. Fragen mit `lookup=true`
  werden separat berichtet; für sie gilt die Eval-Matrix, nicht
  Byte-Identität.

**Eval-Matrix**

| Lauf | Satz | Modus | `table-branch-enabled` | Zweck |
|---|---|---|---|---|
| 0a | blind 36 | hybrid | false | Pre-W2-Baseline + Capture |
| 0b | natural 36 | hybrid | false | Pre-W2-Baseline + Capture |
| 0c | blind 36 | auto | false | Auto-Routing-Baseline |
| 0d | IBM/Chunking/Spring/SpringBatch gesamt | hybrid | false | Byte-Identitäts-Capture |
| 0e | IBM/Chunking/Spring/SpringBatch gesamt | auto | false | Byte-Identitäts-Capture |
| 1 | blind 36 | hybrid | true | `TableSectionTerm@10` primär |
| 2 | natural 36 | hybrid | true | Formulierungs-Robustheit |
| 3 | natural 36 | hybrid, unscoped | true | MCP-Default |
| 4 | blind 36 | auto | true | Mode-Routing |
| 4b | blind 36 | deep | true | Deep erbt den Tabellen-Zweig |
| 4c | blind 36 | deep | false | Deep-Control |
| 5a | frische 12 | hybrid | true | Holdout, kein Tuning |
| 5b | frische 12 | hybrid | false | Holdout-Control |
| 6 | tune 24 / holdout 12 | hybrid | true | Overfit-Kontrolle (belastet) |
| 7 | IBM 162, Chunking 29, Spring 33, Spring Batch 22 | hybrid | true | Regression + Post-W2-Capture (paired 0d) |
| 7b | headed 36 | hybrid | false | Headed-Baseline |
| 7c | headed 36 | hybrid | true | Headed-Guard |
| 7d | IBM 162, Chunking 29, Spring 33, Spring Batch 22 | auto | true | Post-W2-Capture (paired 0e) |
| 8a | Answerability-Paraphrasen | hybrid, topK 10 | true | TPR |
| 8b | 300 Negativsonden | `auto`, topK 5 (wie `runNegatives`) | true | FPR |
| 9a | blind 36 | hybrid | true | Scoped-Gewicht 1/3/5 |
| 9b | natural 36, unscoped | hybrid | true | Unscoped-Gewicht 0,4/1,0/3,0 |
| 10 | blind 36 | hybrid | true | Latenz lookup true/false, p95 |
| 11 | intent-labels.tsv (kuratierte IBM/Spring/SpringBatch-Stichprobe) | JUnit `TableIntentLabelTest` | n/a | Gate-Präzision/Recall; Test ruft `index.termStats` direkt |
| 12 | intent-negative 12 | hybrid | true | `table_intent_false_positive`/`recall` (nicht Pass/Fail) |

Jeder Lauf mit `table-boost=0.0`; Boost-Zahlen nur als Vergleich.
`table-branch-enabled=false` nur für Läufe 0a/0b/0c, 0d/0e, 4c, 5b, 7b
und die Byte-Identitäts-Fixtures; Lauf 11 ist ein JUnit-Test ohne
Branch-Schalter.

**Reproduzierbarkeit:** Jeder Lauf schreibt nach
`data/eval/table-branch-<UTC>/<run>/<set>/` (ein
`eval-report.json`/`eval-diagnostics.md` pro Satz, keine
Überschreibung). Vor jedem Lauf ist `serve` gestoppt; `eval` nimmt
`$KB_HOME/.kb.lock` (AGENTS.md). Der Laufname enthält
`table-target.json`-Hash und Build-SHA.

## Akzeptanz

- **`table_section_term_count >= ceil(0.80 * table_target_total)`** auf dem
  blinden Satz, **ohne** `KB_SEARCH_TABLE_BOOST`; das Gate druckt
  Zähler/Nenner und den daraus abgeleiteten Schwellwert
  (`table_target_total`/`table_target_ids` aus `eval-report.json`). Die
  Zielmenge ist 35, wenn die Gold-Auflösung Q08 als nicht
  TABLE-beantwortbar ausweist; sonst 36. Das ist eine
  **Go/No-Go-Hypothese**, keine Prognose aus den Snippet-Zahlen: die
  29/36-Union und die 33/36-Cap50-Zahl sind nicht additiv
  (Snippet-Termprüfung). W2 wird prototypisch gebaut und mit
  `enabled=false/true` gemessen.
- **Wilson-95%-Intervalle** für Lauf 0a/1 (blind), Lauf 0b/2 (natural) und
  Lauf 5a/5b (fresh12) werden im Report und in `docs/SEARCH.md` berichtet.
  Bei n=36 ist ein Unterschied von 25/36 zu 28/36 statistisch nicht
  trennscharf. Die 80-%-Marke ist ein **vorab registrierter
  Entscheidungsschwellwert**, keine Generalisierungsschätzung; der blinde
  36er-Satz ist als boost-getunt markiert.
- **Entscheidungsregel relativ zum berechneten Schwellwert
  `T = ceil(0.80 * table_target_total)` und zu den Co-Bedingungen:**
  - Blind `>= T`, natural `>= T`, Fresh `>= 10/12` ⇒ Flip.
  - Blind `>= T`, natural `>= T`, Fresh `< 10/12` ⇒ kein Flip, Plan offen;
    Fresh-Satz prüfen und mit n ≥ 60 oder Row-Level-Retry nachlegen.
  - Blind oder natural `T-3 .. T-1` ⇒ kein Flip, kein Boost-Deployment,
    `enabled=false` bleibt, Plan offen; n ≥ 60 oder Row-Level-Retry.
  - Blind oder natural `< T-3` ⇒ W2 wird verworfen; ein separates
    Row-Level-Vorhaben ist möglich.
- **≥ Schwellwert auf dem natural-Satz** (gleiche Regel).
- Frische 12: ≥ 10/12 (83 %), ohne Tuning auf diesem Satz; das ist eine
  **Co-Bedingung** des Go, keine reine Zusatzinfo (n=12 ist richtungsweisend,
  nicht signifikant).
- `TableDocTerm@10` wird berichtet, hat aber kein Akzeptanzziel.
- Guards auf dem Tabellensatz: `Section@10` (`section_count`, neuer
  Aggregatwert über `HitMatcher.matchesSection`) und `DocTerm@10`
  (`doc_term_count`, neuer Aggregatwert über die bestehende
  DocTerm-Definition) nicht schlechter als der Pre-W2-Lauf; `table-gate.sh --compare <pre-w2-report>` prüft beide
  automatisch (kein manueller Blick); headed `Section@10` ≥ 35/36
  (`table-retrieval-27` ist der bekannte Einzelmiss ohne Boost; 36/36 nur
  als Stretch-Ziel).
- IBM no-boost `recall@10`/`MRR@10` ≥ 0.981/0.855; Chunking 1.000/0.898;
  Spring 1.000/0.866 (unscoped 0.967/0.662); Spring Batch 1.000/0.964 mit
  Rerank; mixed unscoped 0.850/0.662. **Diese Werte werden in W1 auf dem
  exakten W1-Index neu gemessen** und mit
  `chunks/documents/maxRev/sha256` dokumentiert; die Wave-4-Bezeichnung
  entfällt. `eval-gate.sh` vergleicht nur fingerprint-gleiche Läufe
  (kein `--allow-corpus-drift`).
- Answerability strict: TPR ≥ 90 %, FPR ≤ 10 % (Zielwerte 91,7 %/1,0 %).
- Queries mit `tableBranchActive=false`: byte-identisch zum Pre-W2-Capture
  (Fixture + vollständiger Corpus-Vergleich).
- Latenz: Tabellen-Intent p95 ≤ +20 ms; Nicht-Tabellen-Hybrid p95
  unverändert (der Zweig läuft bei `lookup=false` nicht). Wird das Budget
  gerissen, wird `table-branch-top-k` gesenkt und erneut gemessen.
- Gate-Präzision wird auf IBM/Spring/SpringBatch berichtet.
  `TableIntentLabelTest` ist die **strikte 0-Fehler-Marke** auf den
  gelabelten Zeilen; die 20-%-Regel gilt nur für den ungelabelten
  Corpus-Lauf. Liegt dort die False-Positive-Rate über 20 %, wird die
  zellförmige Regel vor dem Flip auf `IdentifierExtractor` +
  Punctuation-Token eingeengt und erneut gemessen.
- `KB_SEARCH_TABLE_BOOST` bleibt `0.0`; kein Live-Eingriff nötig.

Wenn der gate-abgeleitete 80-%-Schwellwert nicht erreicht wird, bleibt
`table-branch-enabled=false`; je nach Band bleibt der Plan offen (n ≥ 60 /
Row-Level-Retry) oder W2 wird verworfen. Ein separates
Row-Level-Vorhaben ist in beiden Fällen möglich, aber nicht Teil dieses
Plans.

## Umsetzung 2026-11-08

Umgesetzt und auf der 38 095-Chunk-Kopie gemessen (`38095:207:10339:d6e7…`),
`table-boost=0`:

| Satz | vorher | nachher |
|---|---:|---:|
| blind 36 `TableSectionTerm@10` | 9/36 | **34/36** |
| natural 36 | 13/36 | **30/36** |
| fresh12 | 11/12 | **12/12** |
| tune 24 | – | 23/24 |
| holdout 12 | – | 11/12 |
| headed 36 | – | 35/36 |

Regressionen: IBM `0.981/0.855`, Chunking `1.000/0.898`, Spring
`1.000/0.866`, SpringBatch `1.000/0.964`; Answerability strict TPR 91,7 %,
FPR 1,0 %. `table-gate.sh` und `table-gate-selftest.sh` sind grün.

Abweichungen vom Entwurf, jeweils gemessen:

- Der Tabellen-Zweig ist standardmäßig **an** (`table-branch-enabled=true`);
  `TableBranchConfigGuard` deaktiviert ihn bei `table-boost>0`.
- `table-branch-top-k` ist **10** (statt 20) und `table-branch-weight-unscoped`
  ist **1.0** (statt 0.4); beides hält die Gates und senkt die Latenz.
- Die Aktivierung ist dreistufig: billiger Shape-Prefilter
  (`TableIntent.prefilter`), Rarity fuer zellfoermige Tokens und ein
  Coverage-Gate (`explicitTable || tableCoverage >= 0.3`) im Index. Der
  Heading-Vektor-Rerank wird nur deaktiviert, wenn die Query explizit
  tabellenfoermig ist, die Coverage >= 0.5 hat oder kurz ist
  (<= 4 Content-Tokens, Coverage >= 0.33). Das hält IBM/Chunking bei
  Baseline, während die Tabellensaetze steigen. `parameter(s)` wurde aus
  den Lookup-Wörtern entfernt, weil es reine Konfigurationsfragen wie
  `Which parameters can be coded on a JCL DD statement?` fälschlich
  aktivierte.
- `TableIntent` nutzt zusaetzlich eine Interrogativ-Form:
  `what is/which/where is` aktiviert, `how do/how does/what does/why`
  nicht. Ohne diese Weiche fiel IBM-MRR auf 0.818.
- `tableRank` wird von beiden Rerankern kopiert und im MCP nur bei
  Nicht-Null emittiert; `candidate_matches`/`score_raw` sind im
  Tabellenmodus die Union inkl. Tabellen-Zweig.

## Risiken

- **Overfit auf die 36 Anker.** Gegenmaßnahmen: frische 12, natural-Satz,
  unscoped, auto, kein Gate-Phrase-Zwang.
- **Tabellen-Zweig verzerrt Nicht-Tabellen-Queries.** Gegenmaßnahme:
  Query-Intent-Gate, Byte-Identitätstest, Corpus-False-Positive-Test.
- **Heading-Aus im Tabellenmodus kann Section-Präzision kosten.**
  Gegenmaßnahme: `Section@10` und `DocTerm@10` als Guards, headed-36-Lauf.
- **Tabellen-Zweig findet `PROSE`-Tabellen nicht.** Dokumentierte Grenze;
  Q08-Backlog.
- **Dritter RRF-Zweig ändert `candidate_matches`/`score_raw`.** Additiv
  dokumentiert; `table_rank` erklärt den Zweig.
- **Default-Flip ohne Messung.** Ausgeschlossen: `enabled=false` bis zur
  Akzeptanz, separater Commit.
- **Doppelwirkung mit dem alten Live-Boost.** Der Vorgängerplan nennt
  `KB_SEARCH_TABLE_BOOST=8.0` als Deployment-Schritt. `table-branch-enabled`
  wird nur aktiviert, wenn `table-boost=0` ist; die Anwendung loggt sonst
  beim Start eine WARNung und der Tabellen-Zweig bleibt aus. Der alte
  Deployment-Schritt wird im Vorgängerplan als überholt markiert.

## Exit

- Tabellenmetriken und Stage-Diagnostik sind im Eval-Report.
- Natural-Satz, Intent-Negativ-Satz und frische 12 existieren; der
  Natural-Satz ist gate-phrase-frei und gate-positiv.
- Blind **und** natural `table_section_term_count >= ceil(0.80 * table_target_total)`
  **und** Fresh-12 ≥ 10/12, jeweils ohne Boost; sonst bleibt der Plan mit
  dokumentierter Entscheidung offen oder W2 wird verworfen.
- `mvn -B -ntp test` grün, alle Regression-Gates grün,
  `scripts/check-docs.sh` grün.
- `docs/SEARCH.md` enthält die neuen Zahlen und die Metrikdefinition; der
  alte DocTerm-basierte 31/36-Wert und der `SectionTerm@10`-Wert 26/36 sind
  ausdrücklich als nicht tabellengebunden markiert.

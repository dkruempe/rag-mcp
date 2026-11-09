---
status: active
updated: 2026-11-08
supersedes: []
---

# Offene Punkte: Tabellen-Retrieval, DISP-Layout, Answerability

Dieser Plan führt die drei zuletzt getrennt gemessenen Baustellen zusammen. Er
ist **keine** Neubewertung des Tabellenparsers: Extraktion und HTML-Quote sind
abgeschlossen (40/40 Labels, 3 891 `<table>`-Präsentationen), der Dev-Index ist
vollständig neu aufgebaut. Offen sind Retrieval, Lesereihenfolge und
Answerability.

Referenzen:

- [2026-11-05-pdf-table-quality.md](2026-11-05-pdf-table-quality.md) — Parser,
  Renderer, Re-Ingest.
- [2026-11-06-evidence-provenance-and-table-verification.md](2026-11-06-evidence-provenance-and-table-verification.md)
  — Build-/Korpus-Provenienz, Zitat-Vertrag, erste Tabellenmessung.
- `docs/SEARCH.md` — alle Retrieval- und Answerability-Metriken; einzige Quelle
  für veröffentlichte Zahlen.
- `docs/PDF-QUALITY.md` — Parser-/Layout-Audits.

## Ausgangslage (belegt am 2026-11-07)

Korpus: 38 100 Chunks, 207 Dokumente, 4 101 `TABLE`-Chunks, davon 3 891
PDF-Tabellen mit HTML-Präsentation. Fingerprint
`38100:207:10039:d6e7…`, `derby_rev=10039`.

### Tabellen-Retrieval

`scripts/table-retrieval-audit.sh` meldet drei Kennzahlen getrennt:

| Variante | Section@10 | Term@10 | TABLE@10 |
|---|---:|---:|---:|
| headed (Frage nennt Heading) | 28/28 | 26/28 | 20/28 |
| blind (Frage ohne Heading) | 10/28 | 19/28 | 9/28 |

`Term@10` ist derzeit **nicht** dokument-/abschnittsgebunden: `EvalRunner`
prüft den Term in irgendeinem Top-10-Chunk. `table-retrieval-02` und `-04`
haben `Rank: MISS`, aber `Term hit anywhere: true`, weil der Term im falschen
Dokument steht. Diese Zahl ist als Primärziel gamebar. Dieser Plan ersetzt sie
durch:

- **`DocTerm@10`** — Term in einem Treffer des erwarteten Dokuments;
- **`SectionTerm@10`** — Term in einem Treffer aus erwartetem Dokument **und**
  Heading;
- **`Section@10`** — erwartetes Dokument + Heading (Guard);
- **`TABLE@10`** — irgendein `chunk_kind=table` (nur Rendering-Signal);
- rohes `Term@10` — nur noch Diagnose.

Primärziel (**überholt 2026-11-08**, siehe
[2026-11-08-table-retrieval-root-cause.md](2026-11-08-table-retrieval-root-cause.md)):
blind `DocTerm@10` ≥ 80 % auf dem **Gesamtsatz** (≥ 29/36) als
Punktschätzung. `DocTerm@10` ist nicht tabellengebunden; das Nachfolgeziel
ist `TableSectionTerm@10`. Der Holdout (12 Fragen) ist ein **Richtungs-Guard** (≥ 10/12),
kein zweiter 80-%-Test; ein einzelner Holdout-Fall sind 8,3 pp. Wilson-Intervalle
für 29/36 und 10/12 werden berichtet. Guards: `SectionTerm@10` und `Section@10`
nicht unter der Post-Rescan-Baseline; headed `Section@10` = 36/36 (der
headed-Satz wird in W0 auf dieselben 36 Fragen erweitert). `TABLE@10` darf
die 80-%-Marke nicht ersetzen.

### DISP-Layout

Doc 111 (`zos/zos_basics.pdf`), Chunk `967894`, Seite 271, Zeilen
`L5493–L5503`, Heading `6.3 Data set disposition and the DISP parameter`,
ist `PROSE` und mischt eine schmale linke Randspalte mit dem Haupttext:

> `Job step: The normal end parameter … (the The JCL disposition) …`

Ursache ist die Spaltenerkennung, nicht die Tabellen-/Blockklassifikation:
`PdfLayoutExtractor.detectColumnGutter` sucht Kandidaten nur im mittleren
Bereich `[left + 0.25*span, left + 0.75*span]`
(`PdfLayoutExtractor.java:591-592`). Der echte Gutter liegt bei `x=164.16`
(16,8 % der Seitenspanne) und wird nie geprüft. Mit diesem Gutter trennt
`columnLines` die Seite sauber. Ein globales Absenken der 25-%-Grenze ist
unsicher: Auf Seite 236/268 würde dann die linke Hauptspalte als Gutter
gewählt und Definitionen mit Prosa verschmolzen.

Die „82 verpassten Zweispalten-Läufe“ stammen aus
`PdfTableQualityAuditTest.missedTwoColumnRuns` und sind ein
**Tabellenerkennungs**-Signal, kein DISP-/Lesereihenfolge-Signal. Sie bleiben
in diesem Plan ausdrücklich außerhalb des DISP-Fixes.

### Answerability

Drei getrennte Defekte:

1. **Paraphrase-FN:** `boot2`
   („How do I externalize configuration with profiles?“),
   `cobol1` („How do I declare a variable in working storage?“),
   `cobol2` („EVALUATE statement syntax and WHEN clause“) sind nicht in den
   committeten Evals enthalten; sie wurden nur live beobachtet.
   `boot2` scheitert, weil die Evidenz nur Chunk-Bodies enthält, obwohl
   `docs/SEARCH.md` `title + heading_path + snippet` als Coverage-Basis
   dokumentiert. `cobol2` verliert `WHEN` an die gemeinsame Stopwortliste;
   `cobol1` ist eine echte lexikalische Paraphrase ohne gemeinsame Tokens.
2. **Suggestions:** Bei Treffern mit `answerable=false` ruft
   `KbToolCatalog` unbedingt `ZeroHitDiagnosis.suggestionsFor(request)` auf
   (`KbToolCatalog.java:279-281`). Die Liste enthält „Remove the product…“
   immer, sobald irgendein Filter gesetzt ist, auch bei korrekten
   produktgescopten Treffern (`ZeroHitDiagnosis.java:97-101`).
3. **Off-Corpus-Confidence:** `confidence` ist ungewichtete
   Wortabdeckung (`0.6*top1 + 0.4*top5`); „capital of France“ erreicht 0,5,
   weil `capital` in der Evidenz steht und `france` fehlt. Die IDF-Features
   existieren bereits (`AnswerabilityFeatures.java:85-132`), werden aber nicht
   als Confidence ausgeliefert. `strict` kann den Wert nicht senken, weil
   keine Entity-/OOV-Regel greift. Eine globale Schwelle 0,5 würde
   Off-Corpus-France answerable machen und ist ausgeschlossen.

## Umsetzungsstand

### Welle 0 — abgeschlossen (2026-11-07)

- `DocTerm@10` und `SectionTerm@10` sind in `EvalRunner`/Diagnostics und im
  Audit-Skript implementiert; rohes `Term@10` bleibt Diagnose.
- 36 blinde Fragen + 36 headed + 24 Tune + 12 Holdout + Kuratierungs-TSV
  committet. Alle 36 lösen auf ein gültiges Gold-Dokument auf.
- Neues Paraphrase-Set (12 Fragen) inkl. `boot2`, `cobol1`, `cobol2`.

Baseline auf dem 38 100-Chunk-Korpus (vor Welle 1):

| Satz | Section@10 | Term@10 | DocTerm@10 | SectionTerm@10 | TABLE@10 |
|---|---:|---:|---:|---:|---:|
| blind gesamt (36) | 10/36 | 23/36 | 18/36 | 10/36 | 11/36 |
| blind Tune (24) | 7/24 | 14/24 | 11/24 | 7/24 | 7/24 |
| blind Holdout (12) | 3/12 | 9/12 | 7/12 | 3/12 | 4/12 |
| headed (36) | 36/36 | 33/36 | 33/36 | 33/36 | 29/36 |

Hauptevals: IBM `0.975/0.858`, Chunking `1.000/0.898`, Spring
`1.000/0.866`, Spring Batch `1.000/0.964` (Recall/MRR, hybrid, Top-10).
Answerability-Paraphrasen: 9/12 answerable (TPR 75 %, FPR 1 % auf 300
Sonden); die drei FN sind exakt `boot2` (0.40), `cobol1` (0.50),
`cobol2` (0.50). `answerability-gate.sh` ist deshalb erwartungsgemäß rot,
bis Welle 3 die FN adressiert.

### Welle 1 — abgeschlossen (2026-11-07)

- Seitenspalten-Detektor in `PdfLayoutExtractor`: läuft nur, wenn der
  Primär-Gutter `null` ist; linkes Band 8–25 %, linkester passender Kandidat,
  Hauptspalten-Prosa, Mindestbreite/-abstand. Zusätzliche Gates nach
  Corpus-Audit (CICS 273, COBOL 432, DB2 930/1515/1635).
- Corpus-weiter Vorher-Dump (`target/table-audit/side-column-before.tsv`,
  gitignoriert) und Vergleich: **55 von 16 960 Seiten** geändert (0,32 %).
  `zos_basics.pdf` Seite 271 ist getrennt; Seiten **236 und 268 unverändert**.
  Einzige Nicht-zos-Änderung: `cics/security-guide_pdf.pdf` Seite 176.
- Full-Rescan: exit 0, 205 Kandidaten, 0 failed, **38 095 Chunks**
  (TABLE 4 100, davon 3 890 HTML), Fingerprint
  `38095:207:10339:d6e7e66c…`, `doctor` READY.
- Post-Rescan-Baseline `wave-1b`:

| Satz | Section@10 | Term@10 | DocTerm@10 | SectionTerm@10 | TABLE@10 |
|---|---:|---:|---:|---:|---:|
| blind gesamt (36) | 10/36 | 22/36 | 18/36 | 10/36 | 10/36 |
| blind Tune (24) | 7/24 | 13/24 | 11/24 | 7/24 | 7/24 |
| blind Holdout (12) | 3/12 | 9/12 | 7/12 | 3/12 | 3/12 |
| headed (36) | 35/36 | 32/36 | 32/36 | 32/36 | 27/36 |

Hauptevals: IBM `0.981/0.855`, Chunking `1.000/0.898`, Spring
`1.000/0.866`, Spring Batch `1.000/0.964`. Paraphrasen: 9/12 answerable,
FPR 3/300 (1 %); die drei FN bleiben `boot2`, `cobol1`, `cobol2`.
Die headed-`Section@10`-Guard-Zahl fiel von 36/36 auf 35/36
(`table-retrieval-27`, „Auto install“); das wird in Welle 2 mit dem Boost
erneut geprüft und bei Bedarf als Einzelfrage kuratiert.

### Welle 2 — abgeschlossen (2026-11-08)

- `kb.search.table-boost` (Default `0.0`), `table-boost-products` und
  `table-boost-query-terms` implementiert; Insertion nach
  `applySourcePenalties`, vor MMR. `rawScore`/`scoreBoost` bleiben konsistent.
- Ein globaler Boost ist unbrauchbar: 8.0 ohne Gates senkt IBM-MRR von
  0.855 auf 0.664. Mit Produkt-Allowlist und Query-Intent
  (`table entry,table value`) bleibt IBM unverändert.
- Empfohlene, gemessene Konfiguration: Boost **8.0**, Produkte
  `db2-luw,db2-zos,cics,cobol,zos`, Query-Terme `table entry,table value`.

| Messung | vorher | mit Boost |
|---|---:|---:|
| blind `DocTerm@10` (36) | 18/36 | **31/36** |
| blind `SectionTerm@10` (36) | 10/36 | **26/36** |
| blind `Section@10` (36) | 10/36 | **26/36** |
| Holdout `DocTerm@10` (12) | 7/12 | **12/12** |
| headed `Section@10` (36) | 35/36 | **36/36** |
| IBM Recall/MRR | 0.981/0.855 | 0.981/0.855 |
| Chunking Recall/MRR | 1.000/0.898 | 1.000/0.898 |
| Spring / Spring Batch | 1.000/0.866 / 1.000/0.964 | unverändert |
| Answerability FPR/TPR | 1.0 % / 90.6 % | unverändert grün |

Der Code-Default bleibt `0.0`; die Empfehlung wird als Deployment-Env
gesetzt und live verifiziert. Der Query-Intent-Gate ist notwendig, nicht
optional: ohne ihn ist der Boost nicht verantwortbar.

### Welle 3 — abgeschlossen (2026-11-08)

- **Suggestions:** Filter-Entfernen nur noch bei `filter_mismatch`;
  `product_mismatch` nennt den konkreten Treffer-/Anfrage-Produkt-Mismatch;
  `low_coverage`/`entity_absent`/`identifier_absent` mit passenden Treffern
  geben keine Filter-Empfehlung mehr.
- **Evidenz:** Answerability sieht jetzt `title + heading_path + body` wie
  dokumentiert; Snippets, Ranking und Treffer bleiben unverändert.
- **`WHEN`:** Produktgescopte, großgeschriebene technische Tokens zählen
  case-sensitiv in der Evidenz (COBOL/CICS/JCL/Db2/z/OS). `cobol2` ist damit
  answerable; ohne Produktfilter bleibt es die dokumentierte Grenze.
- **Confidence:** `confidence` ist im strict-Pfad IDF-gewichtet
  (`confidence_basis=idf_coverage`), `coverage_v1` bleibt der alte Skalar,
  `evidence_confidence` wird im MCP mitgeliefert. `answerable` bleibt auf dem
  bestehenden Gate.

Messung (Paraphrase-Set + 300 Negativsonden, ohne Table-Boost):

| Metrik | vorher | nachher |
|---|---:|---:|
| answerable Paraphrasen | 9/12 | **11/12** |
| TPR strict | 75.0 % | **91.7 %** |
| FPR strict | 1.0 % | **1.0 %** |
| verbleibende FN | boot2, cobol1, cobol2 | **cobol1** (0.46) |
| Off-Corpus-Confidence | 0.60/0.64 | **0.46–0.52** (`idf_coverage`) |

`boot2` und `cobol2` sind behoben; `cobol1` bleibt als echte lexikalische
Paraphrase offen und wird nicht durch eine globale Schwellensenkung gelöst.

### Welle 4 — abgeschlossen (2026-11-08)

Finale Messung mit der Deployment-Konfiguration
(`table-boost=8.0`, IBM-Produktliste, Query-Intent `table entry,table value`)
auf Fingerprint `38095:207:10339:d6e7e66c…`:

| Satz | Section@10 | Term@10 | DocTerm@10 | SectionTerm@10 | TABLE@10 |
|---|---:|---:|---:|---:|---:|
| blind gesamt (36) | 26/36 | 33/36 | **31/36** | 26/36 | 32/36 |
| blind Tune (24) | 17/24 | 21/24 | 19/24 | 17/24 | 21/24 |
| blind Holdout (12) | 9/12 | 12/12 | **12/12** | 9/12 | 11/12 |
| headed (36) | 36/36 | 36/36 | 36/36 | 36/36 | 36/36 |

`eval-gate.sh` gegen `baseline-w1b`: IBM `0.981/0.855`, Chunking
`1.000/0.898`, Spring `1.000/0.866`, Spring Batch `1.000/0.964`,
Paraphrasen `1.000/0.813` — **alle OK, GRÜN**. Answerability-Gate:
TPR 91,7 %, FPR 1,0 %, **GRÜN**. Suite: 1 442 Tests, 0 Failures,
23 Skips. `doctor` READY, 38 095 Chunks, 4 100 TABLE, 3 890 HTML-Tabellen.

Restoffen: `cobol1` (echte lexikalische Paraphrase, keine globale
Schwellensenkung) und die 82 verpassten Zweispalten-*Tabellen*läufe
(separates Tabellenerkennungs-Thema). Beides ist im Backlog zu führen.

### Welle 5 — Merge/CI erledigt, Deployment blockiert (2026-11-08)

- Feature-Branch `feat/pdf-table-quality` ist nach `main` gemergt und gepusht:
  **`55b2d58`**. Der Arbeitsbaum des Hauptrepos ist clean.
- `docker-compose.yml` trägt die drei Table-Boost-Variablen mit
  No-op-Defaults; der externe `deploy-kb-container.sh` hat den neuen
  `--sync-only`-Modus (`bash -n` grün).
- **Nicht ausgeführt:** CI-Image- und Live-Verifikation. In dieser Session
  sind `sudo` (Passwort nötig) und der Docker-Socket nicht verfügbar; damit
  sind `deploy-check.sh`, `--rsync --sync-only`, `/srv/kb/.env` und
  `/actuator/info` nicht prüfbar. Kein Deploy aus einem unbestätigten Image.
- **Überholt 2026-11-08:** Der folgende Boost-Deployment-Schritt wird nicht
  mehr empfohlen. Das Nachfolgeziel ist
  [2026-11-08-table-retrieval-root-cause.md](2026-11-08-table-retrieval-root-cause.md);
  `KB_SEARCH_TABLE_BOOST` bleibt `0.0`, solange der Tabellen-Zweig aktiv ist.
  Der Schritt bleibt nur als historische Rollback-Option dokumentiert.
- Offene Ausführung (mit sudo, **nicht mehr ausführen**):
  ```bash
  # /srv/kb/.env ergänzen:
  # KB_SEARCH_TABLE_BOOST=8.0
  # KB_SEARCH_TABLE_BOOST_PRODUCTS=db2-luw,db2-zos,cics,cobol,zos
  # KB_SEARCH_TABLE_BOOST_QUERY_TERMS=table entry,table value
  sudo docker compose -f /srv/kb/docker-compose.yml stop kb
  sudo rsync -a /srv/kb/data/ /srv/kb/data.backup-$(date -u +%Y%m%dT%H%M%SZ)/
  deploy-kb-container.sh --rsync --sync-only -y
  scripts/deploy-check.sh /home/dominik/rag-mcp/data /srv/kb/data
  deploy-kb-container.sh --no-pull -y
  ```
  Danach `/actuator/info` (SHA `55b2d58`, `build_dirty=false`),
  Health, Fingerprint, Doc 111/271 und eine Tabellen-Query mit
  `score_boost > 1` prüfen.

## Ziele und Gates

| Bereich | Primärziel | Guard / Sekundär |
|---|---|---|
| Tabellen-Retrieval | blind `DocTerm@10` ≥ 80 % auf dem Gesamtsatz (≥ 29/36), Holdout-Richtung ≥ 10/12 | `SectionTerm@10` + `Section@10` nicht schlechter als Post-Rescan-Baseline; headed `Section@10` = 36/36; `TABLE@10` nur berichten |
| DISP-Layout | Doc 111 Seite 271 trennt Randspalte und Haupttext; kein `Job step: The normal end parameter` / `(the The JCL` mehr in einem Chunk | keine Regression in `PdfLayoutExtractorTest`, `PdfDocumentParserTest`, `PdfLayoutContractRegressionTest`; Tabellen-HTML-Quote hält; negativer Seiten-Set 236/268 unverändert |
| Answerability | Paraphrase-TPR steigt (boot2, cobol2; cobol1 gemessen entschieden), FPR ≤ Baseline | `answerability-gate.sh --rule=strict` bleibt grün; 300 Sonden unverändert gültig; Suggestion nennt keinen Filter, wenn der Treffer zum Filter passt |
| Off-Corpus-Confidence | Off-Corpus-Evidenz deutlich unter 0,5 | Entscheidung (`answerable`) bleibt unverändert; `confidence` wird nicht zur neuen Gate-Schwelle |
| Betrieb | finales Bild trägt den gemergten SHA, `build_dirty=false`, Fingerprint passt | `deploy-check.sh` grün, `/actuator/health` UP, `--rsync`-Pfad unverändert |

**Nachtrag 2026-11-08:** Das Tabellen-Primärziel `DocTerm@10 ≥ 29/36` ist
nicht tabellengebunden (es prüft nur den Key und alle Eval-Fragen enthalten die
Gate-Phrase). Es wird durch
[2026-11-08-table-retrieval-root-cause.md](2026-11-08-table-retrieval-root-cause.md)
mit `TableSectionTerm@10` als Primärziel ersetzt. Die hier dokumentierten
Boost-Zahlen bleiben als Vergleichswert gültig, sind aber kein Tabellen-Recall.

**Nicht-Ziele:** keine pauschale Parser-Neujustierung, kein Default-Table-Boost
ohne Messung, kein Post-Top-k-Filter, keine Änderung des
`[doc:Lx-Ly]`-Formats, keine OCR-/Scan-Unterstützung, keine Migration
Derby→H2.

## Wellen

Jede Welle endet mit fokussierten Tests, **`mvn -B -ntp -DskipTests package`**
(für jedes Eval/Rescan wird das frische `target/kb.jar` benötigt), voller
Suite, einer Messung und einem Commit. `mvn test` allein baut kein Jar.
Zwischen den Wellen wird nicht deployt; deployt wird erst nach Welle 5.

Parser-/Chunking-Änderungen liegen **nur** in Welle 1, damit genau ein
Full-Rescan nötig ist. Welle 2 und 3 messen auf dem danach eingefrorenen
Korpus.

### Welle 0 — Messbasis und Metrik korrigieren (kein Suchverhalten)

**Ziel:** reproduzierbare, nicht gamebare Baseline vor jeder Änderung.

- `EvalRunner`/Diagnostics um `DocTerm@10` und `SectionTerm@10` erweitern:
  - `QuestionDiagnostic` (`EvalRunner.java:557-559`) bekommt `docTermHit` und
    `sectionTermHit`.
  - `docTermHit` = Term in einem Treffer mit
    `resolution.docIds().contains(hit.docId())`.
  - `sectionTermHit` = derselbe Treffer zusätzlich mit
    `HitMatcher.headingMatches(...)`; ohne `heading_contains` ist
    `sectionTermHit` bewusst `false` (nicht „dokumentweit“).
  - `renderDiagnostics` (`EvalRunner.java:529-532`) rendert beide Zeilen;
    `scripts/table-retrieval-audit.sh` parst sie.
  - `EvalReport.termChecked/termMatched` bleibt die bestehende, auf den
    ersten Section-Treffer bezogene Rate; die neue Top-10-Metrik ist
    bewusst binär über alle Treffer und wird zusätzlich ausgewiesen.
  - Rohes `Term@10` bleibt Diagnose.
  - Unit-Tests: `EvalRunnerTest` (Term im falschen Dokument zählt nicht;
    Term im falschen Heading zählt nicht; kein `heading_contains` ⇒
    `sectionTermHit=false`), `HitMatcherTest`.
- Blinden Tabellensatz auf **36 Fragen** kuratieren; die 28 bestehenden
  werden **alle** nach denselben Regeln geprüft und bei Bedarf ersetzt:
  - Frage enthält **keinen** Heading-Namen und keinen Dateinamen.
  - Zellterm ist ein echter Datenzellenwert, kein Artefakt (`0 tries`,
    `vertical bar1`, `SQLF_KTN_DFT_`, `to in PROCEDURE DIVISION`) und kein
    generisches Wort (`database`, `read`, `limit`, `create`, `tcp`, `force`).
  - Term kommt im erwarteten Dokument vor und ist dort möglichst eindeutig
    (Seiten-/Zellanker in `src/test/resources/table-eval/retrieval-curation.tsv`;
    der Eval-Loader bleibt unverändert).
  - `external_id` + `heading_contains` + `must_contain_terms` bleiben die
    Gold-Anker.
  - 8 neue Fragen aus unterrepräsentierten Dateien (z. B.
    `db2_built-in_routines_and_views`, `db2_perf_tune`, `db2_sec_guide`,
    `zos_basics`, `zos_program_management_advanced`).
  - `src/test/resources/table-eval/retrieval-curation.tsv` bleibt die
    Seiten-/Zell-Ankerdatei. Ein Test liest TSV und YAML und erzwingt genau
    eine Zeile pro Frage mit passendem `external_id`, `heading_contains` und
    Term; Waisen/Duplikate sind ein Fehler.
- Den Satz vor der Messung in **24 Tune / 12 Holdout** stratifiziert nach
  Quelle teilen. Der bestehende `EvalSplit` ist ein 50/50-Hash und taugt
  dafür nicht. Deshalb **drei committete Dateien**:
  `questions-ibm-table-retrieval.yaml` (36, Gesamtsatz),
  `questions-ibm-table-retrieval-tune.yaml` (24) und
  `questions-ibm-table-retrieval-holdout.yaml` (12). Der Holdout wird erst
  für das Richtungs-Urteil in Welle 2 benutzt; keine
  Konfigurationsauswahl darauf. Ein Konsistenztest prüft, dass Tune+Holdout
  disjunkt sind und zusammen exakt den Gesamtsatz ergeben.
- Headed-Satz aus demselben Set ableiten und auf **36 Fragen** erweitern,
  aber getrennt halten; keine Heading-Leaks im blinden Satz. Die 8 neuen
  blinden Fragen erhalten eine headed-Variante mit Heading-Nennung.
- Neues positives Paraphrase-Set
  `src/{main,test}/resources/eval/questions-answerability-paraphrases.yaml`
  mit `boot2`, `cobol1`, `cobol2` und mindestens 9 weiteren echten
  Nutzerformulierungen (pro Produkt mindestens 3). Es wird mit den 300
  Negativsonden zusammen ausgeführt; die Standard-Sets `questions.yaml` und
  `questions-ibm.yaml` werden **nicht** verändert. Loader-/Konsistenztest für
  beide Kopien.
- `scripts/table-retrieval-audit.sh`: Default explizit auf den blinden
  Tabellensatz stellen (`KB_EVAL_FILE` überschreibt weiterhin),
  `KB_TABLE_AUDIT_OUT` dokumentieren, `corpus_fingerprint` aus
  `eval-report.json` übernehmen und die neuen Kennzahlen ausgeben. Die
  doppelte `diag, out, topk = sys.argv[...]`-Zuweisung entfernen. Ein
  separater headed-Lauf bleibt Pflicht.
- Baseline-Lauf in `$KB_HOME/eval/wave-0/` (nicht committen): IBM, Chunking,
  Spring, Spring Batch, Tabellen headed/blind, Answerability-Paraphrasen +
  Negativsonden. Report-Metadaten (Fingerprint, SHA, Datum) im Plan
  festhalten.

**Tests:** `mvn -B -ntp -Dtest=EvalRunnerTest,HitMatcherTest,AnswerabilityProbeLoaderTest,EvalSetConsistencyTest,TableRetrievalCurationTest test`
und `scripts/check-docs.sh`.

**Exit:** 36 kuratierte blinde Fragen + Tune/Holdout-Split + Paraphrase-Set
committet; `DocTerm@10`/`SectionTerm@10` implementiert; Baseline mit
Fingerprint; Suite grün.

### Welle 1 — DISP-Seitenspalte, Backup, genau ein Full-Rescan

**Ziel:** Randspalte und Haupttext auf Seiten wie Doc 111/271 korrekt trennen,
ohne normale Hauptspalten zu zerschneiden. Danach ist der Korpus für alle
weiteren Messungen eingefroren.

- **Backup vor dem Rescan:** `--kb.mode=backup` (oder Dateisystem-Kopie von
  DB, `raw/` und Lucene) mit Pfad im Plan protokollieren. Rollback:
  `serve` stoppen, Backup zurückspielen, `--kb.mode=rebuild-index`, `doctor`.
- In `PdfLayoutExtractor.toLines`: primären `detectColumnGutter` beibehalten.
  Nur wenn er `null` liefert, neuen `detectSideColumnGutter` versuchen.
- Kandidaten nur im linken Band `[left + 0.08*span, left + 0.25*span)`.
  Bedingungen:
  - mindestens `MIN_COLUMN_STARTS` Zeilen starten auf `x` (± Toleranz);
  - mindestens `MIN_COLUMN_STARTS` Zeilen beginnen links von `x` und enden
    im Abstand `[MIN_COLUMN_GUTTER_WIDTH, MAX_SIDE_GUTTER]` vor `x`;
    Abstand aus den Zeilenenden messen, **nicht** aus `corridorWidth`;
  - Seitenzeilen teilen einen Start-x (keine Figure-Labels);
  - mindestens 2 Zeilen überqueren `x` (Full-Width-Band);
  - **Hauptspalte** sieht wie Prosa aus; die Randspalte darf aus kurzen
    Labels/Zeilen bestehen (Seite 271: „Job step:“, „The JCL“, …);
  - linkester passender Kandidat gewinnt, nicht der breiteste.
- `MAX_SIDE_GUTTER` neu einführen; Grenze aus der Verteilung der
  Zeilenendabstände ableiten (Seite 271: 10,33 pt; beobachtete Spanne
  5,84–18,42 pt), nicht aus einem Einzelwert.
- Synthetische Tests in `PdfLayoutExtractorTest`: schmale linke Randspalte +
  Haupttext, gemeinsame Grundlinien; Negativfall einspaltig mit kurzem
  Footer/Heading links; echte Seite 271 aus `zos_basics.pdf` prüft exakt die
  erwarteten Rand-/Hauptzeilen. `PdfLayoutExtractorTest` nutzt denselben
  `-Dkb.audit.data-dir` wie der Audit und **muss** bei gesetztem Audit-Flag
  laufen; der exakte Seiten-271-Test liegt zusätzlich verpflichtend im
  `PdfSideColumnAuditTest` (W1-Exit ohne ihn nicht bestanden).
- Opt-in-Audit erweitern (`PdfColumnOrderAuditTest` oder neuer
  `PdfSideColumnAuditTest`): alle Seiten **aller PDFs unter `data/ibm`**
  zählen, auf denen der neue Detektor feuert; Text vor/nach dem Fix diffen;
  negativer Satz inkl. `zos_basics.pdf` Seiten 236 und 268 muss unverändert
  bleiben. Vergleichs-
  einheit ist exakt: Zeilentext (normalisiert), Zeilenanzahl und Blocktext je
  Seite; das Baseline-Artefakt ist
  `target/table-audit/side-column-before.tsv`. **Vor** dem Parser-Commit
  werden dafür **alle Seiten aller PDFs unter `data/ibm`** gedumpt (nicht nur
  die späteren Detektor-Feuerungen; der Detektor existiert vorher noch
  nicht). Der Audit liest diesen Dump, vergleicht **jede** Seite, auf der der
  neue Detektor feuert, und verlangt für `zos_basics.pdf` 236/268 exakte
  Gleichheit. Data-Root über
  `-Dkb.audit.data-dir=/home/dominik/rag-mcp/data/ibm` konfigurierbar machen
  (Worktree hat kein `data/ibm`); alternativ gitignorierten Symlink
  `data/ibm` anlegen und aus dem Worktree testen. Dieselbe
  `-Dkb.audit.data-dir`-Verdrahtung erhalten `PdfColumnOrderAuditTest` und
  `PdfTableQualityAuditTest` (beide hardcodieren heute `data/ibm`). Fehlt
  der Root oder der Pre-Fix-Dump bei gesetztem Audit-Flag, schlagen die
  Tests fehl statt zu skippen.
- **Full-Rescan genau einmal** nach dem Parser-Commit:
  `--kb.mode=batch --kb.full-rescan=true`, `threads=2`, `batch-size=8`,
  kein Timeout, `serve` vorher stoppen. Danach `--kb.mode=rebuild-index`
  nur falls der Index nachhängt, dann `--kb.mode=doctor`. Schlägt der
  Side-Column-Audit danach fehl, ist **genau ein korrigierender Rescan**
  erlaubt; das Backup bleibt liegen, `wave-1b` wird nach dem letzten
  erfolgreichen Rescan neu erzeugt. „Genau einmal“ heißt: kein Rescan pro
  Messwert, nicht: ein fehlerhafter Rescan darf nicht wiederholt werden.
- **Post-Rescan-Baseline `wave-1b`** auf dem neuen Fingerprint: IBM,
  Chunking, Spring, Spring Batch, Tabellen headed/blind, Answerability.
  Diese Baseline ist die Vergleichsbasis für W2/W3/W4; `wave-0` gilt nur
  vor dem Rescan.
- Nach dem Rescan: Doc 111/271 per `kb_get_document` prüfen; Tabellen-Audit
  erneut. Der Parser-Vorher/Nachher-Vergleich läuft **manuell** gegen die
  `wave-0`-Tabellenmetriken (gleiche 36 Fragen, anderer Fingerprint), nicht
  über `eval-gate.sh`; `TABLE@10`/`Section@10` dürfen nicht schlechter
  werden. Die 82 Tabellenläufe werden nur berichtet, nicht als
  DISP-Erfolg gewertet.

**Exit:** Seite 271 getrennt; Side-Column-Audit mit Pre-Fix-Dump und
negativem Set 236/268 grün (nicht geskippt); fokussierte + volle Suite grün;
Backup dokumentiert; Rescan exit 0; `doctor` READY; neuer Fingerprint +
`wave-1b` dokumentiert.

### Welle 2 — Tabellen-Boost opt-in (kein Rescan)

**Ziel:** Tabellen-Evidenz anhebbar machen, ohne Default-Verhalten zu ändern,
und auf dem eingefrorenen Korpus messen.

- Neue Property `kb.search.table-boost` (`double`, Default `0.0`, Env
  `KB_SEARCH_TABLE_BOOST`) in `KbProperties.Search` und
  `application.yml` neben `doc-authority-boost`.
- Optional `kb.search.table-boost-products` (Liste, Default leer = alle
  Produkte), damit IBM-Tabellen geboostet werden können, ohne den
  Spring-Boot-Anhang zu verschieben.
- Insertion Point: `LuceneSearchIndex.hybrid` nach
  `applySourcePenalties`, vor dem MMR-Kandidatenaufbau
  (`LuceneSearchIndex.java:554-555`). Neue Methode
  `applyChunkKindBoost(...)` neben `applyDocumentAuthority`
  (`LuceneSearchIndex.java:798`): `if (!(boost > 0.0)) return;`, nur
  `"table".equals(doc.get(LuceneFields.CHUNK_KIND))`, Multiplikator
  `1.0 + boost`, null-sicher für alte Dokumente ohne Feld.
- **Kein** `SearchRequest`-/MCP-Feld in dieser Welle. Kein Post-Top-k-Filter.
  Ein echter `chunk_kind`-Filter wäre nur als Query-Pushdown in
  `LuceneQueryFactory.filter`/`vectorFilter` zulässig und ist erst eine
  Option, wenn der Boost die 80-%-Marke nicht erreicht.
- Tests: `KbPropertiesTest` (Default 0, Setter-Roundtrip),
  `LuceneSearchIndexTest` (Default aus = identische Reihenfolge; Boost an
  verschiebt TABLE vor PROSE; `rawScore` unverändert; `scoreBoost > 1`;
  Keyword-/Vector-Modus unberührt), optional
  `LuceneDocumentFactoryTest` (`chunk_kind` ist als Term suchbar).
- Messung: Tune-Set (24) für die Auswahl, Holdout (12) nur als
  Richtungs-Guard. Kandidaten **vorab** festlegen: `0.25`, `0.5`, `1.0`,
  `2.0`, jeweils global und IBM-only
  (`table-boost-products=db2-luw,db2-zos,cics,cobol,zos`). Primär
  `DocTerm@10` (**überholt 2026-11-08**, siehe
  [2026-11-08-table-retrieval-root-cause.md](2026-11-08-table-retrieval-root-cause.md));
  Guards `SectionTerm@10`, `Section@10`; sekundär `TABLE@10`, rohes
  `Term@10`. Regressionsläufe: IBM, Chunking, Spring, Spring Batch,
  Answerability-Negativsonden (Rangänderungen können das Gate beeinflussen).
  Berichtet werden: Tune-Ergebnis, Holdout-Richtung (≥ 10/12), Gesamtsatz
  29/36 als **tune-kontaminierte Punktschätzung**, 95-%-Wilson-Intervalle
  für beide Nenner. Der Holdout ist ein **Richtungs-Guard**, kein
  statistischer 80-%-Beweis: Bei n=12 erreicht selbst 12/12 keine
  95-%-Wilson-Untergrenze von 80 %. Die 80-%-Marke gilt daher als
  Punktschätzung; ein bestätigender Test bräuchte ≥ 20 Holdout-Fragen und
  wird in diesem Plan nicht behauptet. Liegt der Holdout-Punkt unter 10/12,
  wird kein Wert deployt und das Ziel als offen dokumentiert.
- Ergebnis: empfohlener Wert + Produktliste werden dokumentiert. **Code-Default
  bleibt 0.0**; für den Live-Betrieb wird die Empfehlung als
  `KB_SEARCH_TABLE_BOOST`/`KB_SEARCH_TABLE_BOOST_PRODUCTS` gesetzt. Dafür
  werden beide Variablen in `docker-compose.yml` (Repo) als explizite
  `environment`-Einträge mit Defaults `0`/leer ergänzt
  (`${KB_SEARCH_TABLE_BOOST:-0}`, `${KB_SEARCH_TABLE_BOOST_PRODUCTS:-}`).
  Die Repo-Compose erhält **kein** `env_file: .env` (lokal existiert keine
  `.env`); `/srv/kb/.env` setzt die Live-Werte, und
  `/srv/kb/docker-compose.yml` liest sie bereits über `env_file`. Welle 4
  misst mit **exakt dieser Deployment-Konfiguration**;
  Welle 5 verifiziert live `score_boost > 1` (**überholt 2026-11-08**:
  `table_rank`/`TableSectionTerm@10`). Wenn kein Wert die 80-%-Marke
  auf dem Gesamtsatz erreicht oder ein Guard fällt, wird kein Wert deployt
  und die Lücke mit Zahlen als offen dokumentiert.
- `KbToolCatalog.score_note` und `docs/SEARCH.md` erklären den Boost
  zusätzlich zum Heading-Boost.

**Exit:** Tests grün; Messmatrix + Holdout + Wilson-Intervall vollständig;
Default unverändert; Empfehlung dokumentiert; keine Korpus-/Indexänderung.

### Welle 3 — Answerability (kein Rescan)

Drei Commits, jeder einzeln messbar; alle Messungen auf `wave-1b`:

**3a — Suggestions reason-aware.**

- Neue Überladung
  `ZeroHitDiagnosis.suggestionsFor(SearchRequest, String reason, List<SearchHit>)`
  oder Aufbau im `KbToolCatalog`; `KbToolCatalog.java:279-281` übergibt
  `result.answerabilityReason()` und die Treffer.
- „Remove the product, lang or license_tag filter“ nur bei
  `filter_mismatch` (echte Nulltreffer). Bei `product_mismatch` den konkreten
  Mismatch nennen („Top-Treffer ist CICS, gefragt war db2“), nicht pauschal
  Filter entfernen. Bei `low_coverage`, `entity_absent`,
  `identifier_absent` mit passenden Treffern entfällt der Satz; stattdessen
  Query-/Identifier-/Mode-Hinweise. Reihenfolge: Korrektur, Query,
  Identifier, Modus, Filter zuletzt.
- Tests: `ZeroHitDiagnosisTest`, `KbToolCatalogContractTest` (scoped Treffer +
  `low_coverage` ⇒ kein Filter-Satz; `filter_mismatch` ⇒ Satz bleibt;
  `product_mismatch` ⇒ konkreter Produktname).

**3b — Evidenz an Dokumentation angleichen.**

- `LuceneSearchIndex.headBodies`/`Evidence` so erweitern, dass die
  Answerability-Evidenz `title + heading_path + body` enthält. `docs/SEARCH.md`
  wird im selben Commit von `title + heading_path + snippet` auf diese Basis
  korrigiert; die aktuelle Body-only-Evidenz ist die Abweichung. Kein
  Retrieval-Ranking ändern.
- Erwartung: `boot2` 0,4 → 0,8 (answerable). Risiko: Titel wiederholen
  Query-Wörter und heben Off-Corpus-Fälle. Deshalb direkt gegen die 300
  Negativsonden messen; FPR darf nicht über `wave-1b` steigen.
- Tests: `AnswerabilityTest` (Body-only vs. Metadata-Evidenz),
  `SearchServiceTest` (boot2-Fixture), `AnswerabilityProbeLoaderTest`,
  Regressionstest, dass `max_snippet_tokens` das Urteil nicht ändert.

**3c — Technische Großschreibung für `WHEN`.**

- Query-only reicht nicht: `Answerability.coverage()` tokenisiert auch den
  Body mit derselben Stopwortliste, deshalb kann `WHEN` ohne Body-Änderung
  nicht 3/5 erreichen. Stattdessen einen **produktgescopten
  Technical-Keyword-Matcher** (COBOL/CICS/JCL) einführen, der `WHEN` als
  technisches Token auf Query- **und** Evidenzseite erkennt, ohne `when` aus
  der globalen Stopwortliste zu entfernen.
- Produkt-Scope explizit durchreichen: `SearchService` übergibt
  `request.product()` an `Answerability.evaluate/evaluateMixed/evaluateStrict`.
  Fallback: kein Request-Produkt ⇒ `ProductScope.detectProducts(query)`; ist
  auch das leer, greift **keine** Keyword-Ausnahme (dokumentiert). Damit ist
  `cobol2` mit `product=cobol` behoben, live ohne Produktfilter aber weiter
  offen; das wird als Grenze dokumentiert. Optional darf der Top-Hit-Produkt
  als letzter Fallback getestet werden (dann auch unscoped live), aber nur
  mit gemessenem FPR und separat ausgewiesen; nicht stillschweigend
  einführen.
- Erwartung: `cobol2` 2/5 → 3/5 = 0,6. Risiko: Off-Corpus-„when“; nur
  Produkt-Scope + Großschreibung/Code-Kontext, gegen 300 Sonden messen.
- Tests: `AnswerabilityTest` (COBOL `WHEN` zählt mit `product=cobol`,
  Prosa-`when` nicht, unscoped ohne Produktname greift nicht),
  `SearchServiceTest` (Produkt wird durchgereicht), Paraphrase-Eval.
- `cobol1` ist ohne semantische Erweiterung nicht lexikalisch lösbar. Plan:
  im Paraphrase-Set messen; entweder als dokumentierte Grenze akzeptieren
  oder eine **gemessene** produktbezogene Synonym-/Alias-Erweiterung
  einführen. Keine globale Schwellensenkung.

**3d — Off-Corpus-Confidence.**

- IDF-gewichtete Evidenzabdeckung aus `AnswerabilityFeatures` als
  `confidence` im strict-Pfad ausliefern. Dazu `SearchResult` additiv um
  `coverageV1` (alter Skalar `0.6·top1 + 0.4·top5`) und `confidenceBasis`
  erweitern, mit Kompatibilitätskonstruktor (Default `coverageV1 = confidence`,
  `confidenceBasis = "term_coverage_v1"`). MCP-JSON:
  `coverage_v1`, `confidence_basis`, `evidence_confidence`; für nicht-strikte
  Regeln bleibt `confidenceBasis = "term_coverage_v1"` und
  `evidence_confidence = confidence`. Fällt die Statistik im strict-Pfad aus,
  bleibt `confidence` = `coverageV1`. Der Fallback ist ein dokumentiertes
  offenes Ergebnis, keine stille Alternative.
- Die Entscheidung (`answerable`) bleibt auf dem bestehenden Gate; die
  0,55-Schwelle wird **nicht** auf den neuen Wert angewendet. Das ist eine
  bewusste Semantikänderung des öffentlichen `confidence`-Feldes: Doku,
  MCP-Beschreibung und Contract-Tests werden im selben Commit aktualisiert.
  Falls der Produktvertrag das nicht zulässt, ist der Fallback rein additiv
  (`confidence` bleibt v1, neues `evidence_confidence`); dann bleibt das
  numerische Off-Corpus-Ziel offen und wird so dokumentiert.
- Erwartung: Off-Corpus-France fällt deutlich unter 0,5; korrekte
  Paraphrasen bleiben answerable, auch wenn ihre Confidence sinkt.
- Tests: `AnswerabilityTest` (France < 0,5; boot2/cobol2 answerable),
  `AnswerabilityFeaturesTest`, `SearchServiceTest`,
  `KbToolCatalogContractTest` (answerable=true mit niedriger Confidence ist
  erlaubt und dokumentiert).
- Doku: `docs/SEARCH.md` „Was `confidence` nicht ist“ und
  `answerability_method`/`confidence_basis` aktualisieren.

**Exit Welle 3:** Paraphrase-TPR steigt ohne FPR-Regression;
`scripts/answerability-gate.sh --rule=strict` grün; Suggestions passen zum
Reason; Off-Corpus-Evidenz < 0,5 (oder additiver Fallback dokumentiert);
Suite grün.

### Welle 4 — Integration, Doku, finale Messung

- Volle Suite nach allen Änderungen: `mvn -B -ntp test` (Ziel: 0 Failures,
  erwartete Skips dokumentieren).
- Alle Evals auf dem **finalen** Korpus/Fingerprint aus Welle 1 und mit
  **exakt der Deployment-Konfiguration** (`KB_SEARCH_TABLE_BOOST` +
  `KB_SEARCH_TABLE_BOOST_PRODUCTS`): IBM, Chunking, Spring, Spring Batch,
  Tabellen headed/blind, Answerability-Paraphrasen + 300 Negativsonden,
  `scripts/answerability-gate.sh --rule=strict`.
- Tabellen-Audit konkret:
  `KB_EVAL_FILE=...-table-retrieval.yaml KB_TABLE_AUDIT_OUT=$KB_HOME/eval/wave-4-table-blind`
  und derselbe Lauf mit `...-headed.yaml`/`wave-4-table-headed`; beide
  Reports mit Fingerprint ablegen.
- `scripts/eval-gate.sh` gegen die **fingerprint-gleiche** `wave-1b`-Baseline;
  keine Kreuzvergleiche mit `wave-0` (38 100 Chunks). Kein
  `--allow-corpus-drift` für ein Release-Gate.
- Latenz/Qualität: p50/p95 aus dem Eval-/Statuspfad, `kb_health`
  (`chunks`, `chunks_by_kind`, `embedding_coverage_ratio`,
  `orphaned_embeddings`), `doctor`.
- Doku: `docs/SEARCH.md` (nur neue, fingerprint-gleiche Zahlen),
  `docs/PDF-QUALITY.md` (DISP-Seitenregel), diesen Plan aktualisieren,
  `docs/plans/README.md`-Zeile setzen. `scripts/check-docs.sh` muss
  `docs check OK` melden.
- Abschluss: offene Reste in den Backlog von `docs/plans/README.md`
  übertragen, Plan auf `archived` setzen und nach `docs/archive/plans/`
  verschieben, sobald alle Wellen belegt sind.

**Exit:** finale Messmatrix mit Fingerprint; Suite und Gates grün; Doku
aktuell; Arbeitsbaum sauber.

### Welle 5 — Merge, CI, Deployment, Live-Verifikation

- Feature-Branch committen, nach `main` mergen, pushen. CI muss
  `check-docs.sh`, `mvn test`, `mvn package -DskipTests` und den Docker-Build
  ausführen und `sha-<kurz>` + `latest` pushen; das Image-Label
  `org.opencontainers.image.revision` trägt den **vollen** Merge-SHA.
- `/home/dominik/rag-mcp` auf den Merge-SHA bringen
  (`git pull --ff-only`, `git rev-parse HEAD` prüfen) und dort
  `mvn -B -ntp -DskipTests package` bauen, damit `deploy-check.sh` dasselbe
  Jar wie das Image prüft.
- Image verifizieren: Label = voller Merge-SHA; `build_dirty=false`.
- Deployment-Reihenfolge, damit `deploy-check.sh` nicht gegen ein laufendes
  Ziel oder einen alten Fingerprint läuft:
  1. lokale `serve`-Instanz stoppen; **Zielcontainer stoppen**
     (`docker compose -f /srv/kb/docker-compose.yml stop kb`), erst danach
     `/srv/kb/data` sichern (kein Kopieren bei laufender Derby/Lucene);
  2. `deploy-kb-container.sh --rsync --sync-only -y` (neuer Modus: führt
     denselben `--rsync`-Pfad aus, startet aber **nicht**);
  3. `scripts/deploy-check.sh /home/dominik/rag-mcp/data /srv/kb/data`
     (beide Homes gestoppt, gleicher Fingerprint);
  4. `deploy-kb-container.sh --no-pull -y` (Image starten, ohne erneuten
     Rsync).
  Der `--sync-only`-Modus ist eine kleine Erweiterung des bestehenden
  Skripts; `bash -n deploy-kb-container.sh` und ein Lauf, der danach
  `docker ps` ohne laufenden `kb`-Container zeigt, verifizieren ihn. Zusätzlich
  wird ein Sentinel (`/srv/kb/data/.rsync-sentinel`, vor dem Sync auf der
  Quelle angelegt) im Ziel geprüft, damit der Modus nicht nur syntaktisch
  grün ist. Der normale `--rsync -y`-Pfad bleibt unverändert; er wird
  **nicht** direkt nach dem Deployment als zweiter destruktiver Sync
  wiederholt. Ein späterer Wartungs-Deploy mit vollem `--rsync -y` ist der
  Regressionstest dafür.
- **Überholt 2026-11-08:** Die in Welle 2 empfohlenen
  `KB_SEARCH_TABLE_BOOST`-Werte werden **nicht** mehr gesetzt. Vor einem
  Tabellen-Zweig-Rollout müssen `KB_SEARCH_TABLE_BOOST*` in
  `/srv/kb/.env` entfernt werden; siehe
  [2026-11-08-table-retrieval-root-cause.md](2026-11-08-table-retrieval-root-cause.md).
- **Ziel-Backup vor `--rsync`:** `/srv/kb/data` (DB, `raw/`, Lucene) vor dem
  Sync sichern. `--rsync` nutzt `--delete`; ein Rollback nur des Images
  würde sonst die alte Ziel-Datenbasis nicht wiederherstellen.
- Live prüfen: `/actuator/health` UP, `/actuator/info` SHA/Branch/Dirty,
  Korpus-Fingerprint, `chunks_by_kind`, Doc 111/271, eine Tabellen- und eine
  Paraphrase-Stichprobe per MCP. Der frühere `score_boost > 1`-Check für
  Tabellen entfällt mit dem Boost; maßgeblich ist `table_rank`.
- Rollback: vorherige Image-ID + `docker tag` bereithalten; bei Fehler
  Container auf das alte Image zurücksetzen, **Ziel-Daten** aus dem
  Pre-Rsync-Backup und Dev-Daten aus dem W1-Backup wiederherstellen,
  `--kb.mode=rebuild-index` nur falls nötig, `doctor` prüfen.
- MCP-Sessions nach Redeploy sind erwartbar ungültig; `Session not found` ist
  kein Deployment-Fehler (der Hint-Filter ist advisory).

**Exit:** Live-Image trägt den Merge-SHA; Fingerprint und Health stimmen;
DISP-, Tabellen- und Paraphrase-Stichprobe live belegt; `--rsync`-Pfad
funktioniert.

## Abhängigkeiten und Reihenfolge

```text
W0 Metrik + kuratierte Baseline
  -> W1 DISP-Parser + Backup + genau ein Full-Rescan + wave-1b
  -> W2 Table-Boost (auf wave-1b; **überholt 2026-11-08**)
  -> W3 Answerability (auf wave-1b)
  -> W4 Integration/Doku/finale Messung (wave-1b als Gate)
  -> W5 Merge/CI/Deploy
```

- W2 und W3 dürfen code-seitig parallel entwickelt werden, aber **nicht
  gleichzeitig eval-laufen**: `eval` nimmt `$KB_HOME/.kb.lock`. Messungen
  sequenziell oder mit getrennten `KB_HOME`-Kopien.
- W1 muss vor W2/W3 liegen, weil der Parser-Change den Korpus ändert. Sonst
  müssten Boost- und Answerability-Messungen nach dem Rescan wiederholt
  werden.
- Nach W1 werden alle Zahlen neu erhoben; `wave-0` bleibt Historie, nicht
  Vergleichsbasis.

## Risiken und Gegenmaßnahmen

| Risiko | Gegenmaßnahme |
|---|---|
| `DocTerm@10` immer noch gamebar über generische Terme | Kuratierung: eindeutiger Datenzellenwert, Seiten-/Zellanker, kein Heading/Dateiname in der Frage; `SectionTerm@10` als Guard |
| Table-Boost verschiebt Spring-Boot-Anhang oder Answerability | Default 0; Produkt-Allowlist; Tune/Holdout; Messmatrix inkl. Negativsonden; Gate auf Section@10 |
| `chunk_kind=table` ist bei gemischten/nicht-IBM Chunks `PROSE` | Boost nur als zusätzliches Signal; `DocTerm@10` bleibt primär (**überholt 2026-11-08**); keine Filter-Pflicht |
| Titel/Heading in Evidenz hebt Off-Corpus-FPR | direkt gegen 300 Sonden messen; bei Regression nur Body-Evidenz oder produktgescopt |
| Query-Token-Fix zählt Off-Corpus-„when“ | Technical-Keyword-Matcher nur Produkt-Scope + Großschreibung/Code-Kontext; Body-Stopwortliste unverändert |
| `confidence`-Semantikwechsel bricht Consumer | `coverage_v1` + `confidence_basis` + Fallback; Entscheidung unverändert; Doku/Tests; additiver Fallback falls Vertrag es verlangt |
| Side-Column-Detektor zerschneidet normale Seiten | nur wenn Primär-Gutter `null`; negatives Set 236/268; Audit zählt alle Feuerungen; Änderungen sampeln |
| Full-Rescan dauert ~11 min und ändert alle Chunks | Backup vorher; ein Rescan in W1, ein korrigierender nach fehlgeschlagenem Audit erlaubt; kein Timeout; `threads=2`, `batch-size=8`; danach `doctor` |
| `--rsync` überschreibt Ziel-Daten mit `--delete` | `/srv/kb/data` vor dem Sync sichern; Rollback stellt Ziel- und Dev-Daten getrennt wieder her |
| Boost nur im Code, nicht im Container | **überholt 2026-11-08**: `KB_SEARCH_TABLE_BOOST*` bleibt unset; Live-Check ist `table_rank`/`TableSectionTerm@10` |
| Deployment aus dirty Tree oder falschem Repo | erst committen/mergen; Hauptrepo pullen+bauen; `deploy-check.sh` verweigert dirty/fingerprint-fremd |
| MCP-Sessions nach Redeploy ungültig | als erwartet dokumentieren; neue Session für Live-Test |

## Offene Entscheidungen (werden in der jeweiligen Welle gemessen)

1. **Boost global vs. IBM-only:** Empfehlung aus Tune/Holdout; Code-Default
   bleibt 0.0, Deployment setzt den gemessenen Wert.
2. **cobol1:** dokumentierte Grenze vs. gemessene Produkt-Synonym-Erweiterung.
   Keine globale Schwellensenkung.
3. **`confidence`-Feld:** IDF-Coverage als `confidence` mit
   `coverage_v1`/`confidence_basis` vs. rein additives
   `evidence_confidence`. Bevorzugt: IDF-Coverage, aber nur mit
   aktualisiertem öffentlichem Vertrag; sonst additiv.
4. **`chunk_kind`-Filter:** nur falls Boost die 80-%-Marke nicht erreicht und
   nur als Query-Pushdown, nie Post-Top-k.

## Verifikationsbefehle (Kurzform)

```bash
# Nach jedem Code-Commit: frisches Jar
mvn -B -ntp -DskipTests package

# fokussiert
mvn -B -ntp -Dtest=LuceneSearchIndexTest,KbPropertiesTest test
mvn -B -ntp -Dtest=AnswerabilityTest,AnswerabilityFeaturesTest,SearchServiceTest,ZeroHitDiagnosisTest,KbToolCatalogContractTest test
mvn -B -ntp -Dtest=PdfLayoutExtractorTest,PdfDocumentParserTest,PdfLayoutContractRegressionTest test
mvn -B -ntp -Dtest=EvalRunnerTest,HitMatcherTest test
mvn -B -ntp test

# Tabellen-Retrieval (serve stoppen): Gesamt, Tune, Holdout, headed.
# BOOST ist die in W2 gemessene Deployment-Konfiguration; ohne sie misst
# dieser Block den Default 0.0 statt des Live-Verhaltens.
export KB_SEARCH_TABLE_BOOST="<gemessener Wert>"
export KB_SEARCH_TABLE_BOOST_PRODUCTS="<gemessene Produktliste>"
KB_HOME=/home/dominik/rag-mcp/data \
KB_EVAL_FILE=$PWD/src/test/resources/eval/questions-ibm-table-retrieval.yaml \
KB_TABLE_AUDIT_OUT=$KB_HOME/eval/wave-4-table-full \
scripts/table-retrieval-audit.sh
KB_HOME=/home/dominik/rag-mcp/data \
KB_EVAL_FILE=$PWD/src/test/resources/eval/questions-ibm-table-retrieval-tune.yaml \
KB_TABLE_AUDIT_OUT=$KB_HOME/eval/wave-4-table-tune \
scripts/table-retrieval-audit.sh
KB_HOME=/home/dominik/rag-mcp/data \
KB_EVAL_FILE=$PWD/src/test/resources/eval/questions-ibm-table-retrieval-holdout.yaml \
KB_TABLE_AUDIT_OUT=$KB_HOME/eval/wave-4-table-holdout \
scripts/table-retrieval-audit.sh
KB_HOME=/home/dominik/rag-mcp/data \
KB_EVAL_FILE=$PWD/src/test/resources/eval/questions-ibm-table-retrieval-headed.yaml \
KB_TABLE_AUDIT_OUT=$KB_HOME/eval/wave-4-table-headed \
scripts/table-retrieval-audit.sh

# Haupt-Evals für das Gate (mit derselben Deployment-Konfiguration)
for f in questions-ibm questions questions-spring-batch questions-ibm-chunking; do
  KB_HOME=/home/dominik/rag-mcp/data java -Xms512m -Xmx3g -jar target/kb.jar \
    --kb.mode=eval --kb.eval.file=src/main/resources/eval/$f.yaml \
    --kb.eval.mode=hybrid --kb.eval.top-k=10 \
    --kb.eval.output-dir="$KB_HOME/eval/wave-4/$f"
done

# Answerability
KB_HOME=/home/dominik/rag-mcp/data java -jar target/kb.jar --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/questions-answerability-paraphrases.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.negatives=src/main/resources/eval/answerability-negatives.yaml \
  --kb.eval.output-dir="$KB_HOME/eval/wave-4-answerability"
scripts/answerability-gate.sh "$KB_HOME/eval/wave-4-answerability" --rule=strict

# Parser-Audit aus dem Worktree mit konfigurierbarem Datenroot.
# PdfLayoutExtractorTest und PdfSideColumnAuditTest sind für W1 verpflichtend
# und dürfen bei gesetztem Flag nicht skippen (Exit-Code prüfen).
mvn -B -ntp -Dtest=PdfLayoutExtractorTest -Dkb.audit.pdf=true \
  -Dkb.audit.data-dir=/home/dominik/rag-mcp/data/ibm test
mvn -B -ntp -Dtest=PdfSideColumnAuditTest -Dkb.audit.pdf=true \
  -Dkb.audit.data-dir=/home/dominik/rag-mcp/data/ibm test
mvn -B -ntp -Dtest=PdfColumnOrderAuditTest -Dkb.audit.pdf=true \
  -Dkb.audit.data-dir=/home/dominik/rag-mcp/data/ibm test
mvn -B -ntp -Dtest=PdfTableQualityAuditTest -Dkb.audit.table=true \
  -Dkb.audit.data-dir=/home/dominik/rag-mcp/data/ibm test

# Full-Rescan (kein Timeout, serve vorher stoppen, Backup vorher)
KB_HOME=/home/dominik/rag-mcp/data java -Xms512m -Xmx3g -jar target/kb.jar \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.ingest.max-parallel-fetches=2 \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8
KB_HOME=/home/dominik/rag-mcp/data java -jar target/kb.jar --kb.mode=doctor

# Regressions-Gate gegen die Post-Rescan-Baseline
scripts/eval-gate.sh "$KB_HOME/eval/wave-4" "$KB_HOME/eval/wave-1b"

# Doku
scripts/check-docs.sh
```

## Definition of Done

- Blinde Tabellenmessung auf 36 kuratierten Fragen mit `DocTerm@10` ≥ 80 %
  als Punktschätzung und Holdout-Richtung ≥ 10/12; `SectionTerm@10`/
  `Section@10`-Guards halten; rohes `Term@10` und `TABLE@10` nur berichtet.
  Ein statistisch bestätigender 80-%-Test ist mit n=12 nicht behauptet.
- DISP-Seite 271 getrennt; Side-Column-Audit inkl. Pre-Fix-Dump und 236/268
  grün; headed `Section@10` = 36/36; volle Suite grün; ein Full-Rescan
  (plus ggf. ein korrigierender); `doctor` READY; `wave-1b` dokumentiert.
- Paraphrase-FN: boot2 und cobol2 behoben oder gemessen verworfen; cobol1
  entschieden; FPR nicht schlechter; Suggestions reason-aware;
  Off-Corpus-Evidenz < 0,5 (oder additiver Fallback explizit dokumentiert).
- Finale Zahlen mit Korpus-Fingerprint in `docs/SEARCH.md`; Doku-Check grün;
  Plan archiviert, Reste im Backlog.
- Merge-SHA deployt, `build_dirty=false`, Health UP, Live-Stichproben
  (DISP + Tabelle + Paraphrase) belegt; `--rsync`-Pfad unverändert.
  **Nachtrag 2026-11-08:** Der Tabellen-Boost-Teil dieses DoD ist überholt.
  Abnahme ist `TableSectionTerm@10` + Fresh-12 aus
  [2026-11-08-table-retrieval-root-cause.md](2026-11-08-table-retrieval-root-cause.md);
  `table_rank` ist nur ein Live-Smoke-Check, keine Abnahmemetrik.
  DISP-/Answerability-Teile bleiben gültig.

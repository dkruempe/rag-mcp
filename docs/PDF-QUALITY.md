---
status: active
updated: 2026-11-06
supersedes: []
---

# PDF-Qualität: IBM-Handbücher und der Layout-Split

**Stand:** 2026-10-25
**Bezug:** [SEARCH.md](SEARCH.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [CHUNKING-PHASE2.md](archive/plans/2026-10-25-chunking-phase2.md) · [PLAN.md §7.6](../PLAN.md#76-chunking-und-parser-phase-1-2026-10-25) · [Anhang I](../PLAN.md#anhang-i-chunkingparser-phase-2-2026-10-25)
**Status:** Multi-Heading-Split aktiv; Parser-Folgefixes, Re-Ingest, CICS-Alias und Gruppen-Fixes am 2026-10-25/26 abgeschlossen (IBM 0,994/0,870; Chunking 0,966/0,888)

> **Aktuelle Baseline: §10.4** – nach Parser-Fix, Re-Ingest, CICS-Alias und den
> Gruppen-Fixes (27 497 Chunks):
> IBM 160 **0,994/0,870** (strict 0,975/0,856), Chunking 29 **0,966/0,888**
> (strict 0,966/0,848), Spring 30 **1,000/0,903**; `mvn test` 438 Tests, 0 Fehler
> (lokal verifiziert). Die Abschnitte §2–§8 und §10.1–§10.3 sind historische
> Zwischenstände (vor Gold-Hygiene bzw. vor Parser-Fix) und bleiben als Vorher-Stand
> erhalten; sie sind kein aktueller Vergleichsmaßstab. Der Gold-Hygiene-Bericht
> beschreibt den noch älteren Index: [QUALITY-REPORT.md](archive/reports/2026-10-25-quality-report.md)
> (historisch, 27 617 Chunks).

## 1. Frage

Warum lagen 28 von 160 IBM-Fragen außerhalb der Top-10, obwohl das richtige Handbuch
meist gefunden wurde – und warum traf dieselbe Pipeline bei Spring fast alles?

## 2. Analyse vor dem Fix

Basis: IBM 160, Hybrid, Top-10, Stand vor `5a0169a` (`data/eval/analysis-current`).

### Rangverteilung IBM 160

| Rang | Fragen |
|---|---|
| 1 | 104 |
| 2 | 9 |
| 3 | 5 |
| 4 | 2 |
| 5 | 5 |
| 6 | 3 |
| 8 | 3 |
| 10 | 1 |
| Miss | 28 |

Das sind **104/160 Top-1**, aber **28 Misses**. Die Ränge 7 und 9 kamen nicht vor.
Der Fehler lag nicht beim Dokument-Recall:

- **27 von 28 Misses** hatten das **Gold-Dokument in den Top-10**.
- **0 von 28 Misses** hatten den **Gold-Abschnitt in den Top-10**.

### Die leeren Abschnitte

- **13 von 28 Misses** hatten den Gold-Abschnitt im Index, aber mit **null Chunks**.
- Ursache: Die seitenweise Outline-Zuordnung gab die **ganze Seite** an den **tiefsten
  bzw. letzten** Outline-Abschnitt. Geschwister-Abschnitte, die auf derselben Seite
  begannen, blieben leer.
- Ohne Chunk gibt es keinen Kandidaten; kein Ranking-Signal kann den Abschnitt dann in
  die Top-10 holen.

### Warum Spring leichter ist

| | Spring | IBM |
|---|---|---|
| Korpus | 89 kurze AsciiDoc-Seiten | 23 PDFs, hunderte Abschnitte pro Handbuch |
| Struktur | saubere Ein-Heading-Abschnitte | seitenweise Outline-Zuordnung, viele Geschwister pro Seite |
| Text | lexikalische Überlappung mit der Frage | lange Fließtexte, Tabellen, Code |
| Gold | eindeutig | überlappende Handbücher (Language Reference vs. Programming Guide) |
| Fragen | überwiegend lexikalisch | semantische Fragen ohne technischen Begriff |

Die 28 IBM-Misses waren damit überwiegend **Abschnitts- und Chunking-Fehler**, keine
Dokument-Recall-Fehler.

## 3. Ursache

1. Der **Layout-Parser war standardmäßig aus** (`kb.ingest.pdf-layout=false`). Ohne
   Font-/Positionsdaten blieb nur die grobe Seitenzuordnung.
2. Der erste Split-Versuch teilte eine Seite nur am **tiefsten** passenden Heading. Das
   änderte die Zuordnung kaum: Die Seite ging weiterhin an einen Abschnitt, die
   Geschwister blieben leer. Der Db2-Keyword-A/B blieb dadurch flach
   (**0,911 → 0,910**).
3. Leere Abschnitte sind im Retrieval unsichtbar. Das erklärt, warum das Gold-Dokument
   in den Top-10 lag, der Gold-Abschnitt aber nie.

## 4. Fix (aktiv, Commit `5a0169a`)

- **Layout-Parser standardmäßig an:** `kb.ingest.pdf-layout=true`.
- **Multi-Heading-Split:** Eine Seite wird an **jedem** Outline-Heading geteilt, das auf
  ihr beginnt – nicht nur am tiefsten. Der Text vor dem ersten Heading geht an den
  **vorherigen** Abschnitt. Damit füllen sich die bisher leeren Leaf-Abschnitte.
- **Seitenbereiche:** Die Section-Seiten fließen in `chunk.page_from/page_to`
  (Schema v2, bereits mit `d39c3bc` eingeführt). Bestand: **27 617 Chunks**, davon
  **26 785 mit Seitenmetadaten**.
- **Kein neues Modell, keine Gewichtsänderung.** Der Gewinn kommt aus vollständigeren
  Abschnitten, nicht aus einem anderen Ranking.

## 5. Ergebnis (2026-10-25, Hybrid, Top-10)

**Historischer Zwischenstand:** nach Multi-Heading-Split, **vor Gold-Hygiene und
Parser-Fix**. Aktuelle Baseline: [§10.4](#104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline).

### IBM 160

| Metrik | Wert |
|---|---|
| Recall@10 | **0,881** |
| MRR@10 | **0,745** |
| Recall@10 (strict Substring) | 0,856 |
| MRR@10 (strict Substring) | 0,728 |
| p50 | 63 ms |
| p95 warm | 132 ms |
| Warmup (separat) | 5,75 s |
| Citation resolvable | 100 % (141/141) |

| Kategorie | Fragen | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 48 | 0,958 | 0,850 |
| en-natural | 82 | 0,854 | 0,688 |
| de-paraphrase | 30 | 0,833 | 0,735 |

| Produkt | Fragen | Recall@10 | MRR@10 |
|---|---|---|---|
| db2 | 53 | 0,887 | 0,804 |
| cics | 43 | 0,953 | 0,764 |
| cobol | 32 | 0,781 | 0,557 |
| zos | 32 | 0,875 | 0,812 |

### Chunking-Set (29 Fragen)

| Metrik | Wert |
|---|---|
| Recall@10 | **0,966** |
| MRR@10 | **0,925** |

| Kategorie | Fragen | Recall@10 | MRR@10 |
|---|---|---|---|
| table | 7 | 1,000 | 1,000 |
| code | 6 | 1,000 | 1,000 |
| error | 4 | 1,000 | 0,833 |
| multi-page | 5 | 0,800 | 0,800 |
| syntax | 6 | 1,000 | 1,000 |
| heading | 1 | 1,000 | 0,500 |

### Spring 30

| Metrik | Wert |
|---|---|
| Recall@10 | 1,000 |
| MRR@10 | 0,903 |
| p95 warm | 132 ms |

Spring bleibt unverändert. Der Korpus ist strukturell sauber; der Fix wirkt dort nicht.

### Vergleich

| Korpus | vorher | nachher |
|---|---|---|
| IBM 160 | 0,825 / 0,704 | **0,881 / 0,745** |
| Chunking 29 | 0,966 / 0,834 | 0,966 / **0,925** |
| Spring 30 | 1,000 / 0,903 | 1,000 / 0,903 |

Damaliger Teststand: `mvn test` **329 Tests, 0 Fehler**. Die Rohberichte liegen unter
`data/eval/layout-all-ibm`, `data/eval/layout-all-chunking` und `data/eval/layout-all-spring`.

## 6. Verworfene Varianten

Diese Varianten bleiben dokumentiert, werden aber **nicht** als Gewinn behauptet:

| Variante | Messung | Entscheidung |
|---|---|---|
| Nur am tiefsten Heading splitten | Db2-Keyword 0,911 → 0,910; flach | verworfen, durch Multi-Heading-Split ersetzt |
| Doc-scoped Vektor-Rerank | IBM-MRR fiel auf ca. **0,556** bei aggressiver Promotion | zurückgenommen/deaktiviert |
| Heading-Kontext-Embeddings (`kb.embedding.heading-context`) | Db2 10 Fragen 0,835 → 0,844; 53 Fragen 0,783 → **0,775** | Gate verfehlt, Default `false` |
| 500-Token-Chunks | Db2-Keyword 0,911 → 0,911 | kein Gewinn, Default bleibt 350 |
| Reine Linien-Heuristiken für Tabellen/Code/Abschnitte | Db2-Hybrid 0,835 → 0,810 | verworfen |

Wichtig: Der alte Satz „Layout-Split ist flach“ gilt nur für den **Single-Heading-Split**.
Der **Multi-Heading-Split** ist die erfolgreiche Variante.

## 7. Nächste Hebel

- **COBOL bleibt schwach** (0,781/0,557): Gold und Top-1 liegen oft in verschiedenen
  Handbüchern (Language Reference vs. Programming Guide). Der Heading-Rerank wirkt nur
  innerhalb eines Dokuments.
- **Semantische Fragen ohne Fachbegriff** (z. B. „jede Zeile löschen“ → `TRUNCATE`)
  bleiben schwer; Glossar und Produktanker helfen nur bei bekannten Begriffen.
- **`multi-page`** (0,800/0,800) und die einzelne `heading`-Frage (MRR 0,500) sind die
  nächsten Struktur-Baustellen, aber klein.
- **Kein weiterer Layout-Split an diesem Parser.** Der nächste sinnvolle Hebel ist ein
  anderes Embedding/Chunking oder eine bessere Gold-Bereinigung, nicht noch mehr
  Seitensplitting.

## 8. Reproduktion

**Historischer Layout-Lauf (vor Parser-Fix).** Die Befehle unten erzeugen die
`layout-all-*`-Berichte. Die aktuelle Baseline (§10.4) nutzt dieselben Schritte mit
korrigiertem Parser und den Ausgabeverzeichnissen `data/eval/parser-fix-ibm`,
`parser-fix-chunking` und `parser-fix-spring`.

```bash
# 1) Alle IBM-Quellen mit Layout-Parser neu ingestieren (Default ist bereits true)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true --kb.ingest.pdf-layout=true

# 2) Lucene aus Derby neu bauen (Seitenbereiche sichtbar machen)
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index

# 3) IBM 160
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/layout-all-ibm

# 4) Chunking-Set (29)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm-chunking.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/layout-all-chunking

# 5) Spring 30
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/layout-all-spring
```

Vor dem Re-Ingest ein Derby-Backup ziehen (`scripts/kb-backup.sh`); der Daemon muss
gestoppt sein. Rollback: `--kb.ingest.pdf-layout=false`, Neu-Ingest mit
`--kb.full-rescan=true`, `--kb.mode=rebuild-index`.

## 9. Commits

| Commit | Inhalt |
|---|---|
| `5a0169a` | Multi-Heading-Split, Layout-Parser als Default |
| `d39c3bc` | Schema v2 mit `chunk.page_from/page_to` |
| `e3c3688` | Chunking-Set und Boilerplate-Filter |
| `1e00af3` | Doku zum Heading-Kontext-Embedding (negativ) |

## 10. Folgeanalyse 2026-10-25 (Parser-Fix und Re-Ingest)

**§10.1–§10.3** beschreiben den Befund **vor** dem Re-Ingest und bleiben als
Vorher-Stand erhalten. **§10.4 ist die aktuelle Baseline.**

### 10.1 Kopf- und Fußzeilen im aktiven Layout-Pfad

`PdfDocumentParser` hat die Erkennung bisher nur auf den Textpfad angewendet.
Der Layout-Pfad rief `PdfLayoutExtractor.extractBlocks` erneut auf. Dadurch
landeten laufende Kopf- und Fußzeilen im Index. Beispiel
`db2_commands_115.pdf`: 571 von 1.888 Chunks enthielten die Zeichenfolge
`IBM Db2 V11.5: Command Reference`, oft als laufende Zeile wie
`488  IBM Db2 V11.5: Command Reference` oder
`Chapter 5. CLP commands  483`.

Behoben:

- Die Erkennung läuft vor `classify` auch im Layout-Pfad.
- Seitenzahlen am Zeilenrand werden beim Vergleich ignoriert.
- Varianten auf derselben Grundlinie (Dokumenttitel/Kapiteltitel) werden über
  die y-Position erkannt. Zusätzlich wird die gesamte untere Randzone
  ausgewertet, damit auch Querformat-Seiten mit Footer über der letzten
  Tabellenzeile erfasst werden.
- Echte Überschriften wie `Section 1` bleiben erhalten: nur die erste und
  letzte Zeile sind Kandidaten, und Zahlen werden nur an der jeweiligen
  Randposition entfernt.

Regressionstests: statische Kopf-/Fußzeilen im Layout-Pfad, nummerierte und
abwechselnde Fußzeilen mit unterschiedlichen Kapiteltiteln, Erhalt echter
Überschriften und Absätze.

End-to-End-Prüfung mit dem neu geparsten `db2_commands_115.pdf`: 0 von 2.008
Chunks enthalten noch die Footer-Zeichenfolge (der alte Index hatte sie in
571 von 1.888 Chunks).

### 10.2 Seitennummerierung bei leeren Seiten

`PdfLayoutExtractor` nummerierte Seiten über `pages.size()`. PDFBox ruft für
leere Seiten ohne Text keine `startPage`/`endPage`-Callbacks auf; dadurch waren
alle folgenden Seiten um eins verschoben. In `db2_config_param_115.pdf` lagen
`applheapsz`, `archretrydelay` und `authn_cache_*` auf PDF-Seite 120, wurden
aber als Seite 119 klassifiziert. Die Outline-Abschnitte blieben leer, der
Text landete im vorherigen Abschnitt.

Behoben: Der Collector verwendet `getCurrentPageNo()` statt `pages.size()`.
Regressionstest: ein PDF mit leerer Seite zwischen zwei Textseiten behält die
absoluten Seitennummern. Neu geparst hat
`applheapsz - Application heap size` in `db2_config_param_115.pdf` wieder 22
Blöcke und 2 Chunks (vorher 0 Blöcke/0 Chunks, Inhalt im Vorgängerabschnitt).

### 10.3 Evaluationsbild vor dem Re-Ingest

Basis: `data/eval/gold-clean-final` (IBM 160) und
`data/eval/gold-clean-chunking` (29), noch mit dem alten Index.

- IBM: 146/160 Treffer, 14 Misses. Nur `db2-cfg-applheapsz` hatte eine leere
  Gold-Sektion als direkte Ursache. Die übrigen 13 Misses hatten Chunks in der
  erwarteten Sektion und waren Retrieval-/Ranking-Fälle.
- Chunking: 28/29. Der einzige Miss (`chunk-db2-rollforward-syntax`) hatte 24
  Chunks in `... > ROLLFORWARD DATABASE` (Seiten 501–511), also keinen
  fehlenden oder falsch zugeordneten Chunk. Die erwartete Command Reference lag
  nicht in den Top-10.
- Kopf-/Fußzeilen waren im alten Index noch enthalten.

### 10.4 Ergebnis nach Re-Ingest (2026-10-25): aktuelle Baseline

**Dies ist der aktuelle Vergleichsmaßstab.** Alle früheren Zahlen (u. a.
[QUALITY-REPORT.md](archive/reports/2026-10-25-quality-report.md) mit 27 617 Chunks) sind historische
Vorher-Stände. Der Lauf wurde lokal mit `mvn test` (438 Tests, 0 Fehler)
verifiziert; eine unabhängige CI-Verifikation wird nicht behauptet.

Re-Ingest aller 112 Dokumente mit dem korrigierten Parser:

- **27.497 Chunks** (vorher 27.617, alter Index).
- `db2_commands_115.pdf`: **0 Chunks** mit der alten Footer-Zeile
  `IBM Db2 V11.5: Command Reference` (vorher 571 von 1.888).
- `applheapsz - Application heap size`: **2 Chunks** (vorher 0).
- `db2_config_param_115.pdf`: **544 Chunks** (vorher 506), weil die
  Seitenzuordnung wieder stimmt.

| Stand | IBM 160 | IBM strict | Chunking 29 | Spring 30 |
|---|---|---|---|---|
| vor Parser-Fix | 0,913 / 0,802 | 0,888 / 0,786 | 0,966 / 0,925 | 1,000 / 0,903 |
| nach Parser-Fix + CICS-Alias | 0,925 / 0,817 | 0,900 / 0,801 | 0,966 / 0,888 | 1,000 / 0,903 |
| nach Gruppen-Fixes | **0,994 / 0,870** | **0,975 / 0,856** | 0,966 / **0,888** | 1,000 / 0,903 |

Rohberichte: `data/eval/final-2026-10-26-ibm/`,
`final-2026-10-26-chunking/`, `final-2026-10-26-spring/`. Spring 30
bleibt unverändert bei 1,000/0,903 (p95 148 ms im warmen Lauf; der letzte Lauf
unter Host-Last lag bei 476 ms). IBM p95 145 ms. Chunking p95 216 ms im letzten
Lauf unter Last; ein früherer Lauf lag bei 169 ms. Das 150-ms-Ziel ist damit
nicht stabil belegt.

**Footer-Validierung an echten IBM-PDFs:** Audit über alle 23 IBM-Handbücher:
**3.227 Tabellenzeilen** in der unteren Randzone, **0 davon entfernt**;
15.471 Footer-Zeilen wurden entfernt. Der synthetische Tabellen-Regressionstest
bleibt zusätzlich bestehen. Reproduzierbar über
`scripts/pdf-footer-audit.sh`; das Ergebnis landet in
`target/pdf-footer-audit.txt`.

IBM: **159/160** Treffer. Gegenüber dem Stand nach Parser-Fix und CICS-Alias
(148/160) wurden elf Fragen neu getroffen, keine verloren; eine davon durch die
Gold-Korrektur `cobol-nat-nested-if`. Die Gruppen-Fixes im Einzelnen:

- **Gruppe A (CICS-Identifier):** `EXEC CICS <CMD> <OPTION>` wird nur noch als
  SHOULD-Boost behandelt; ein bloßes `EXEC CICS <CMD>` bleibt eine harte
  MUST-Restriktion. Damit werden `cics-getmain-shared` und
  `cics-return-immediate` gefunden, ohne `chunk-cics-return-commarea` zu
  verschlechtern.
- **Gruppe B (kanonische Begriffe):** produktbezogene Concept-Regeln für
  `TRUNCATE`, `SAVEPOINT`, `LISTAGG`, `EXTERNAL clause` und `nested COBOL
  programs`. Fünf zuvor verfehlte Fragen werden getroffen.
- **Gruppe C (Heading-Flexion):** gezielte Begriffe `comment lines`,
  `hard links` und `mounting zfs file systems` statt globaler Heading-Flexion.
  Die globale Variante wurde verworfen, weil sie vier IBM-Fragen verschlechterte.
- **Gruppe D (Gold/Heading):** `cobol-nat-nested-if` ist auf
  `EVALUATE statement` korrigiert; das Handbuch nennt EVALUATE ausdrücklich als
  bessere Wahl für mehrere Bedingungen. `db2-ha-hadr` bleibt unverändert.
- **Struktureller Fix:** Der Layout-Parser übersah die Heading-Zeile
  `RETURN IMMEDIATE` und ordnete sie als Prosa ein. Ein Outline-Fallback teilt
  nun auch an einem Prosa-Block, der mit dem Outline-Titel beginnt. Der
  CICS-Bestand wurde neu ingestiert; der Abschnitt `RETURN IMMEDIATE` hat jetzt
  einen eigenen Chunk.

Verbleibender Miss: **`db2-ha-hadr`**. Das Gold ist inhaltlich korrekt: Der
Überblicks-Chunk sagt „HADR uses database logs to replicate data changes“ und
„standby databases are synchronized … through log data“. Die Frage verwendet
aber `synchronized`, während der Gold-Chunk lexikalisch bei `replicate`/`log
data` bleibt. Top-1 ist die Untersektion `Determining the HADR standby database
state`; Top-2 ist der passendere Elternabschnitt `Synchronizing the primary and
standby databases`. Eine HADR-spezifische Query-Expansion (`synchronized` →
`log data replicate`) wäre denkbar, würde aber nur diesen einen Fall adressieren
und wurde deshalb nicht eingebaut. Kein Gold-Wechsel, da Top-1 ein Kind des
passenden Elternabschnitts ist und sonst fälschlich matchen würde.

Chunking: Recall unverändert, MRR 0,888. Die drei Rangwechsel bleiben:
`chunk-db2-lock-modes` 1 → 2, `chunk-db2-explain-tables` 1 → 2,
`chunk-cobol-file-status` 3 → 4. Bei den ersten beiden ist der neue Top-1
fachlich schwächer, der richtige Abschnitt bleibt aber in den Top-10;
`chunk-cobol-file-status` ist ein harmloser Sibling-Shift ohne Score-Änderung
der Gold-Chunks. Kein Inhalt ging verloren; Chunk-Größe und Ranking-Gewichte
bleiben unverändert. `chunk-cics-return-commarea` steht durch den verfeinerten
CICS-Identifier-Fix wieder auf Rang 1.

Nächster Hebel: nur noch `db2-ha-hadr` sowie die drei Chunking-Rangwechsel.
Keine weiteren pauschalen Ranking- oder Chunking-Änderungen.

## Mehrseitige PDF-Tabellen (2026-10-26)

**Problem:** Der Layout-Extraktor klassifiziert pro Seite. Eine Tabelle, die über
einen Seitenumbruch, eine wiederholte Kopfzeile oder eine
`Table N ... (continued)`-Caption läuft, kam als mehrere TABLE-Blöcke an. Der
Reader zeigte daraus mehrere Tabellen; Zitate deckten nur den jeweiligen
Seitenausschnitt.

**Geprüfte Varianten:**

| Variante | Ergebnis |
|---|---|
| Merge im Renderer | Verworfen. Der Reader hat nur Chunk-Text, keine Caption-/Geometrieinformation; Kopfzeilen und Seitenumbrüche lassen sich nicht sicher erkennen. |
| Merge im Chunker | Verworfen. Der Chunker sieht nur normalisierten Text und kann Notizen/Captions nicht von echten Zeilen unterscheiden. |
| Merge nach dem Sectioning | Möglich, verliert aber `PdfBlock`-Seitenbereiche und Caption-Kontext; Cross-Section-Fortsetzungen werden schwer. |
| Merge direkt nach der PDF-Klassifikation | **Gewählt.** `PdfTableMerger` sieht TABLE-Blöcke, Seitenspannen, Captions und Zwischenblöcke. |

**Umsetzung:** `PdfTableMerger` läuft als letzter Pass in
`PdfLayoutExtractor.classify`. Er verbindet TABLE-Fragmente auf derselben oder der
direkt folgenden Seite, entfernt wiederholte Kopfzeilen, akzeptiert
`(continued)`-Captions derselben Tabelle und überspringt nur Seitenzahlen/
Running Footer oder kurze Zellfortsetzungen. Überschriften, Notizen (`Note`,
`Important`, `Warning`, …), andere Captions und längere Prosa stoppen den Merge.
`PdfDocumentParser` legt die Tabelle auf die Startseite und erweitert bei
`Page N`-Fallback-Sections die Seitenspanne bis zur letzten Tabellenseite.

**Darstellung:** Der Reader rendert die vereinigte Tabelle als HTML-Tabelle, wenn
Kopfzeile und dominante Spaltenzahl klar sind; sonst bleibt `<pre
class="table-block">` mit erhaltenen Spalten. Ein TABLE-Block wird als ein Chunk
mit durchgehendem Zeilenbereich zitiert.

**Grenzen:** Stark umbrochene oder ausgefranste IBM-Tabellenzeilen werden teils
weiterhin als PROSE klassifiziert; der Merger hilft nur bei bereits erkannten
TABLE-Blöcken. Exakte Tabellenseiten stehen noch nicht am `NormBlock.Table`;
Zitate nutzen den Zeilenbereich und die Section-/Chunk-Seitenspanne.

## Spaltenfusion Seite 477 (`db2z_12_codesbook.pdf`, 2026-10-29)

**Befund:** Chunk 378854 (normalisierte Zeilen 23548–23578) enthielt
`... The requested operation is not performed. An The en SQLCODE -911, -913, or -923 is issued ...`.
`An The en` ist kein Satz, sondern interleavter Text aus zwei Spalten.

### Ursache

Seite 477 ist eine echte Zweispalterseite. Die rechte Spalte beginnt an zwei
x-Positionen: Aufzählungspunkte und ein Absatz starten bei **x ≈ 312**, die
meisten Absätze sind auf **x ≈ 342** eingerückt. Die alte
`detectColumnGutter`-Heuristik nahm den **häufigsten** mittigen Zeilenstart und
wählte damit 342 – also eine Einrückung *innerhalb* der rechten Spalte, nicht den
Gutter zwischen den Spalten (x ≈ 297–312).

Der Absatz `The environmental descriptor manager (EDM) function ...` beginnt bei
x = 312. Seine Glyphen grenzen bei x ≈ 342 zwischen `en` und `vironmental`
(ohne dass eine Glyphe den Schnitt kreuzt). Mit Gutter 342 zerlegte
`columnLines` die Zeile in `The en` (linke Spalte) und
`vironmental descriptor manager ...` (rechte Spalte). `The en` wurde zwischen
den linken Zeilen `... is not performed. An` und `SQLCODE -911, ...` ausgegeben
und beim Zusammenfügen zum Satz `An The en SQLCODE ...`.

Kein Fall für `PdfTableMerger`: Auf der Seite gibt es keinen TABLE-Block; der
Merger läuft nur auf bereits erkannten Tabellen. Es lag auch keine Tabelle in
einer Spalte vor. Die Ursache ist ausschließlich die Gutter-Position.

### Fix

`PdfLayoutExtractor.detectColumnGutter` bewertet jetzt **Kandidatenstarts nach
dem Korridor links von ihnen**, nicht nach ihrer Häufigkeit:

- Die Glyphenabdeckung der Seite wird mit 0,5 pt Auflösung horizontal
  aufgetragen (`COLUMN_COVERAGE_STEP`). Whitespace-Glyphen zählen nicht als Tinte.
- Ein Kandidat ist nur gültig, wenn links von ihm ein mindestens
  `MIN_COLUMN_GUTTER_WIDTH` (6 pt) breiter glyphfreier Korridor liegt. Ein
  normales Wortzwischenraum (≈ 2,5–4 pt) und eine Einrückung innerhalb der
  Spalte (dort steht die eigene Spaltentinte) fallen damit heraus.
- Die bisherigen Schutzgates bleiben: mindestens `MIN_COLUMN_STARTS` Zeilen
  links, mindestens zwei zeilenbreite Bänder, die den Gutter kreuzen. Dadurch
  werden Tabellenspalten weiterhin nicht als Seitenkolonnen gelesen.
- Bei gleichem Korridor gewinnt der häufigere, dann der linkere Start.

Das ist eine allgemeine Regel, kein Seiten-Sonderfall: Jede Spalte, deren
Absätze eingerückt sind, wird jetzt an ihrem ersten (linkesten) Start getrennt.

### Tests

- Synthetischer Fixture-Test
  `keepsIndentedRightColumnParagraphOutOfTheLeftColumn`: rechte Spalte mit
  Aufzählungsstarts bei 312, eingerückten Absätzen bei 343,2 und einem
  Glyphenschnitt `The en|vironmental` genau auf der Einrückung. Der alte Code
  erzeugt `The en` + `vironmental ...`; der neue Code eine intakte Zeile.
- Echter PDF-Test
  `keepsIndentedRightColumnParagraphOnRealCodesbookPage` (übersprungen, wenn
  `data/ibm/zos/db2z_12_codesbook.pdf` fehlt): extrahiert nur Seite 477 und
  prüft, dass `An The en` fehlt und der EDM-Absatz intakt ist.
- `PdfLayoutExtractorTest`/`PdfTableMergerTest`/`PdfDocumentParserTest` bleiben
  unverändert grün (auch mit vorhandenem `data/`).

### Korpus-Lint in `--kb.mode=doctor`

`SuspiciousTextLint` scannt die aktiven Chunks über die bestehende
`ChunkRepository`-Paginierung (keine Schemaänderung, kein Schreiben) und meldet:

```
Text lint (read-only):
  suspicious_text: fused=0 labels=0 duplicated=145 total=145 of 35804 scanned (… ms)
```

Bei Treffern folgen bis zu drei Beispiele mit Doc-ID, Chunk-ID, Seite,
Zeilenbereich, Muster und Textausschnitt. Muster:

| Muster | Beispiel |
|---|---|
| `fused_function_word` | `\b(An|The|A)\s+[A-Za-z]{1,5}\s+en\b` → `An The en` |
| `fused_column_label` | Kleingeschriebenes Wort + `System action`/`Programmer response` mitten in der Zeile; `Explanation` nur mit folgendem Großbuchstaben → `ensure System action that` |
| `duplicated_function_word` | `the the`, `in in`, `of of` |

Der Scan ist auf `kb.doctor.text-lint-max-chunks` (Default 50 000) begrenzt,
behält höchstens `kb.doctor.text-lint-examples` (Default 3) Beispiele und lässt
sich mit `kb.doctor.text-lint-enabled=false` (oder
`--kb.doctor.text-lint-enabled=false`) abschalten. Er läuft nur im CLI-Doctor,
nicht in `kb_health`, Actuator oder einem MCP-Tool. Treffer ändern den Exit-Code
nicht; sie sind ein Hinweis zum Nachlesen, kein Beweis.

### Re-Ingest und Verifikation

Der Fix ändert den Parser. **`--kb.mode=rebuild-index` reicht nicht**, weil es
gespeicherte Chunks wiederverwendet. Pflicht:

```bash
# serve vorher stoppen (ein Prozess pro KB_HOME)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
```

Der Doctor-Lauf muss `fused=0 labels=0` (oder dokumentierte Restfälle) melden. Seite 477
ohne Datenbank prüfen – im Main-Checkout mit vorhandenem `data/`:

```bash
mvn -B -ntp -Dtest='PdfLayoutExtractorTest#keepsIndentedRightColumnParagraphOnRealCodesbookPage' test
```

Erwartung: 1 Test, 0 Fehler; der Test schlägt mit dem alten Extraktor fehl
(`The en`/`vironmental` statt einer Zeile, `An The en` im Block).

Danach die Chunking- und IBM-Eval wie in §10.4 fahren; die Akzeptanz aus
[MCP-TRUST-PLAN.md](plans/2026-10-29-mcp-trust.md) Paket A2 verlangt Chunking ≥ 1,000/0,909.

## Spaltenfusion in Fehlercode-Einträgen (`db2z_12_codesbook.pdf`, Seite 142, 2026-10-29)

**Befund:** Chunk 413844 (normalisierte Zeilen 6272–6301) enthielt
`Correct the logic of the application program to ensure System action that it does not
attempt to execute an OPEN statement ... 24502 ... -503 A COLUMN CANNOT BE UPDATED ...`.
Die Labels `Explanation`, `System action` und `Programmer response` standen mitten im
Satz, und zwei Fehlercodes waren zeilenweise verschränkt. Der Chunk 6332–6347 derselben
Sektion war sauber; der Schaden war auf Seite 142 lokalisiert.

### Zweite Ursache (kein Tabellenfall)

Seite 142 ist eine **Zweispalterseite**. `Explanation`, `System action` und
`Programmer response` sind keine Tabellenspalten, sondern Definitionszeilen *innerhalb*
jeder Spalte; die rechte Spalte beginnt bei x = 312, die linke ist rechtsbündig bis
x ≈ 284. Es gibt keinen `TABLE`-Block und keine Zelle im Sinne von
`PdfTableMerger` – der Merger hätte hier nichts zu tun. Die Verschränkung entstand, weil
`detectColumnGutter` die Seite als einspaltig einstufte. Zwei Geometrieeffekte blockierten
den Korridor:

1. **PDFBox-Rundung:** Ein Teil der Glyphen der rechten Spalte startet bei x = 311,99,
   andere bei 312,0. Das Kandidatenraster (`COLUMN_COVERAGE_STEP` = 0,5 pt) markiert
   dadurch das Bin *links* vom Gutter als Tinte. `emptyRunLeft` fand dort 0 pt Korridor.
2. **Laufender Footer:** Die Fußzeile
   `132  Db2 12 for z/OS: Codes (Last updated: 2026-03-31)` endet bei x ≈ 310 und reicht
   damit in das 6-pt-Gutterband. Die seitenweite Glyphenabdeckung schloss den Korridor
   auch dann noch, als die Rundung bereits toleriert wurde. Header/Footer sind keine
   Spalten und dürfen den Gutter nicht definieren.

### Fix (in `PdfLayoutExtractor`)

- `emptyRunLeft` startet den Korridor-Scan um `COLUMN_START_EPSILON` (2 Rasterschritte
  = 1 pt) links vom Kandidaten. Glyphen, die zur Kandidatenspalte selbst gehören, können
  den Korridor damit nicht mehr schließen; echte Tinte, die bis an den Gutter reicht,
  ergibt weiterhin ≈ 0 pt.
- `corridorWidth` rastert nur den vertikalen Bereich der mittigen Spaltenzone (erste bis
  letzte Zeile mit Start rechts vom 25-%-Punkt). Die Fußzeile beginnt am linken Rand und
  liegt außerhalb dieser Zone; sie zählt nicht mehr. Die Zone umfasst die komplette
  rechte Spalte, daher bleibt die Seiten-477-Regel intakt: Aufzählungspunkte bei x = 312
  liegen weiterhin im Streifen links von einem Einrückungs-Kandidaten bei x = 342 und
  verhindern dessen Wahl.
- Die bisherigen Gates (`MIN_COLUMN_STARTS`, `leftOnly`, `crossing`, Mindestkorridor)
  bleiben unverändert. Das ist eine Geometrieregel, kein Seiten-Sonderfall.

### Tests

- Synthetischer Fixture-Test
  `keepsJustifiedErrorCodeColumnsAndFooterOutOfTheGutter`: zwei Fehlercode-Einträge mit
  gemeinsamen Grundlinien, rechter Spalte bei 312 (eine Zeile bei 311,99), Fußzeile bis
  x ≈ 310. Der alte Extraktor verschränkt beide Programmer-response-Texte zu
  `... to Correct the application program ... ensure that it does not attempt to
  execute an is identified ...`; der neue Code trennt beide Spalten und hält
  `ensure that it does not attempt ...` zusammen.
- Echter PDF-Test
  `splitsJustifiedErrorCodeColumnsOnRealCodesbookPage` (übersprungen, wenn
  `data/ibm/zos/db2z_12_codesbook.pdf` fehlt): extrahiert nur Seite 142 und prüft, dass
  `System action` nicht mehr mitten im Satz steht, der `-502`-Eintrag eine eigene Zeile
  beginnt und die Erklärungssätze vollständig sind.
- `keepsIndentedRightColumnParagraphOnRealCodesbookPage` (Seite 477) bleibt unverändert
  grün; `PdfTableMergerTest` und `PdfDocumentParserTest` bleiben unverändert.

### Lint

`suspicious_text` im Doctor zählt jetzt zusätzlich `labels=` (Muster
`fused_column_label`). Es meldet ein kleingeschriebenes Wort direkt vor
`System action`/`Programmer response` bzw. vor `Explanation` mit folgendem
Großbuchstaben. Zeilenanfänge und `Label:`-Überschriften bleiben still, ebenso
`System action System action` (doppelte Spalte) und legitime Prosa wie
`see the Explanation above` oder `each Explanation column`.

Bekannte Restfälle im IBM-Korpus, die der Lint weiterhin meldet: Seite 772
(`An alert ... System action`), Seiten mit doppelter Spalte (720, 826, 827, 866, 975,
1076, 1077; dort steht derselbe Text zweimal nebeneinander) sowie einzelne
Prosa-Treffer. Sie sind älter als dieser Fix und nicht Teil der Seiten-142-Klasse.

### Re-Ingest und Verifikation

Der Fix ändert den Parser. **`--kb.mode=rebuild-index` reicht nicht**, weil es
gespeicherte Chunks wiederverwendet. Pflicht (serve vorher stoppen):

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
```

Seite 142 deterministisch ohne Datenbank prüfen (Main-Checkout mit `data/`):

```bash
mvn -B -ntp -Dtest='PdfLayoutExtractorTest#splitsJustifiedErrorCodeColumnsOnRealCodesbookPage' test
```

Erwartung: 1 Test, 0 Fehler; der Test schlägt mit dem alten Extraktor fehl. Danach im
Live-Index `kb_get_document` für Doc 113 mit `lines=6272-6301` aufrufen und prüfen, dass
`ensure System action` nicht mehr vorkommt. Die Zeilennummern können sich durch das
Neu-Chunking verschieben; der Test auf Seite 142 bleibt die stabile Referenz.

## Dichte Zweispalterseiten (`db2z_12_codesbook.pdf`, Seite 223, 2026-10-30)

**Befund:** Doc 113 las Seite 223 zeilenweise statt spaltenweise. Der Live-Text
(L10926–L10938) lautete `18 An ARRAY SQLTYPE was specified in an SQLDA. • The
collection-id in the package list was not correct when the application 19 plan that is
identified by plan-name was Invalid program name. bound.` Beide Spalten teilen sich
viele Grundlinien; die Erklärung war für Leser und Agent unbrauchbar.

### Messung

- Linke Spalte: Textbeginn x = 71,01, rechtes Ende der Zeilen typisch x ≈ 310, maximal
  **x = 341,01** (ein zweiglyphiges Code-Label `02` steht bei x = 329,01–341,01).
- Rechte Spalte: Beginn **x = 346,02** (Aufzählungspunkte hängen bei x = 363,03,
  Absätze sind auf x = 371,53 eingerückt).
- Der Gutter ist damit **5,01 pt** breit – kein Tabellenfall, kein Einspruchsfall.

Die alte Messung verlor zwei Effekte:

1. `emptyRunLeft` rasterte Glyphen in 0,5-pt-Bins und startete den Korridor-Scan
   `COLUMN_START_EPSILON` (1 pt) links vom Kandidaten. Aus 5,01 pt wurden so **4,50 pt**,
   und das Gate `MIN_COLUMN_GUTTER_WIDTH = 6 pt` verwarf die Seite.
2. Dasselbe Gate war für die Seiten 142/477 auf 6 pt geeicht, weil dort der Gutter 28 pt
   breit ist. Ein 6-pt-Gate ist für Seiten, die die linke Spalte bis auf 5 pt an die
   rechte heran rechtfertigen, zu grob.

### Regel

`corridorWidth` misst den Korridor jetzt an **Glyphenkanten** statt an Bins:

- Der Korridor endet am rechtesten Glyphenende links vom Kandidaten. Damit zählt der
  echte, leere Abstand (5,01 pt), nicht ein quantisierter Näherungswert.
- Glyphen, die innerhalb von `COLUMN_EDGE_JITTER` (1 pt) links vom Kandidaten beginnen,
  gehören zur Kandidatenspalte selbst (PDFBox liefert 311,99 vs. 312,0) und schließen
  den Korridor nicht. Tinte, die über den Kandidaten hinwegreicht, schließt ihn.
- `MIN_COLUMN_GUTTER_WIDTH` sinkt auf **4 pt**. Ein Wortzwischenraum ist ≈ 2,4 pt breit
  und liegt damit weiter unter dem Gate; die übrigen Gates (`MIN_COLUMN_STARTS`,
  `leftOnly`, `crossing`, Mittelzone) bleiben unverändert.

Die Regel ist geometrisch und seitenunabhängig: Jede Seite, deren linke Spalte bis auf
4–6 pt an die rechte heranreicht, wird jetzt spaltenweise gelesen.

### Vorher/Nachher (Seite 223, Zeilen um y = 156–194)

Vorher (zeilenweise, eine Zeile trägt beide Spalten):

```
18
An ARRAY SQLTYPE was specified in an SQLDA.                • The collection-id in the package list
was not correct when the application
19
plan that is identified by plan-name was
Invalid program name.
bound.
```

Nachher (spaltenweise: linke Spalte von oben nach unten, dann rechte):

```
18
An ARRAY SQLTYPE was specified in an SQLDA.
19
Invalid program name.
BIND conditions
• The collection-id in the package list
was not correct when the application
plan that is identified by plan-name was
bound.
```

Der PROSE-Block enthielt vorher `An ARRAY SQLTYPE was specified in an SQLDA. • The
collection-id in the package list`; jetzt enthält er nur den linken Eintrag, und der
rechte Eintrag wird ein eigener LIST-Block
`- The collection-id in the package list was not correct when the application plan that
is identified by plan-name was bound.`

### Wirkung auf den Korpus

Vergleich aller Seiten der drei geprüften Handbücher (alter gegen neuen Extraktor,
Zeilenfolge pro Seite):

| Dokument | geänderte Seiten | Art |
|---|---|---|
| `db2z_12_codesbook.pdf` | 6 (185, 223, 259, 261, 351, 382) | dichte Zweispalterseiten, jetzt spaltenweise |
| `db2_commands_115.pdf` | 1 (692) | falscher Gutter schnitt ein Wort (`record`/`s from`) auf; entfällt |
| `zos_basics.pdf` | 1 (642) | Seite mit zwei freigestellten Abbildungen; alt und neu trennen dort, die neue Trennstelle hält die Prosa-Paare zusammen, ein Satz wird von den Abbildungs-Labels unterbrochen (bekannter Grenzfall) |

Seiten mit breitem Gutter (142, 477) und die Tabellen-/Syntaxdiagrammseiten bleiben
unverändert; die Gates `leftOnly`, `crossing` und die Mittelzone verhindern weiterhin,
dass Tabellenzellen oder Diagrammtoken als Spalten gelesen werden.

### Tests

- Synthetisch: `readsDenseTwoColumnPageWithNarrowGutterColumnWise` in
  `PdfLayoutExtractorTest` – linke Spalte endet 5 pt vor der rechten, ein `02`-Label
  liegt im Gutter; erwartet wird linke Spalte von oben nach unten, dann rechte Spalte.
  Der Test schlägt mit dem alten 6-pt-Gate fehl.
- Echter PDF-Audit (opt-in, übersprungen ohne `data/ibm`):
  `PdfColumnOrderAuditTest` prüft Seite 223 auf die Ankerphrasen
  `An ARRAY SQLTYPE was specified in an SQLDA.`, `Invalid program name.` und
  `• The collection-id in the package list`, auf genau einen Spaltenwechsel und darauf,
  dass keine mitten im Satz endende Zeile in die andere Spalte springt:

  ```bash
  mvn -B -ntp -Dtest='PdfColumnOrderAuditTest' -Dkb.audit.pdf=true test
  ```

- `PdfLayoutExtractorTest`, `PdfTableMergerTest` und `PdfDocumentParserTest` bleiben
  unverändert grün (891 Tests, 0 Fehler, 2 übersprungene Opt-in-Audits).

### Re-Ingest

Der Fix ändert den Parser; `--kb.mode=rebuild-index` genügt nicht:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
```

## JPX/JPEG2000-Rasterbilder (2026-11-03)

`zos_basics.pdf` (Doc 111) enthält **162 JPX-Bilder** auf 66 Seiten. Ohne
ImageIO-Plugin wirft `PDImageXObject.getImage()` eine
`MissingImageReaderException`; `PdfImageExtractor` überspringt das Bild, und
`PDFRenderer` lässt es in Seiten- und Diagramm-Rastern weg. PDFBox loggt dann
`Cannot read JPEG2000 image` (beim Full-Rescan 470 Wiederholungen).

Fix: `com.github.jai-imageio:jai-imageio-jpeg2000:1.4.0` (JJ2000/BSD) als
Runtime-Dependency. PDFBox nutzt den Plugin automatisch; keine Änderung an
`PdfImageExtractor` oder `RasterDiagramRenderer` nötig.

Verifikation:

- `JpxImageSupportTest` erzeugt ein JPX-Bild, bettet es als `JPXDecode`-XObject
  in ein PDF ein und prüft sowohl `PdfImageExtractor` als auch `PDFRenderer`
  auf rote und blaue Bildpixel.
- Nach Full-Rescan: Doc 111 hat zusätzliche `pdf/page-*`-Assets, das
  Rescan-Log enthält keine JPX-Decode-Errors, `doctor` bleibt exit 0.

## Layout-Unterüberschriften im Chunk (2026-11-04)

**Befund:** Im COMPUTE-Abschnitt von
`cobol_language_reference.pdf` (Doc 98, PDF-Seite 359) fehlten im Chunk-Text die
fett gesetzten Unterüberschriften `ROUNDED phrase`, `SIZE ERROR phrases` und
`END-COMPUTE phrase`. `PdfLayoutExtractor` hatte sie korrekt als
`PdfBlockKind.HEADING` erkannt, aber `StructureAwareChunker` verwarf **jedes**
`NormBlock.Heading`: Es sollte nur die Dublette des Outline-Sektions-Headings
vermeiden.

**Fix:** Der Chunker verwirft nur noch ein Heading, das dem Titel seiner Sektion
entspricht (normalisiert, inklusive Präfix-Varianten). Alle anderen Layout-Headings
bleiben als eigener Absatz im Chunk-Text, mit ihren Bold-Spans und einer Leerzeile
zum folgenden Body. Ein Heading am Budgetrand wird in den nächsten Chunk
verschoben, damit es nicht allein am Ende steht. Retrieval-Text, `chunk_hash` und
Embeddings ändern sich dadurch für betroffene PDF-Chunks.

**Beispiel nach dem Fix:**

```text
ROUNDED phrase

For a discussion of the ROUNDED phrase, see “ROUNDED phrase” on page 296.

SIZE ERROR phrases

For a discussion of the SIZE ERROR phrases, see “SIZE ERROR phrases” on page 296.
```

**Tests:** `keepsLayoutSubheadingsThatTheOutlineDoesNotName` und
`keepsALayoutHeadingWithItsBodyWhenTheBudgetIsExceeded` in
`StructureAwareChunkerTest`; die bestehenden
`PdfLayoutExtractorTest`/`PdfDocumentParserTest` bleiben unverändert grün.

**Re-Ingest:** Chunker-Änderung, also `--kb.full-rescan=true` (nicht
`rebuild-index`), danach `--kb.mode=rebuild-index` und `--kb.mode=doctor`.

## Tabellenqualität und Markdown-Zellen (2026-11-06)

**Problem:** Der Layout-Extraktor erkannte nur Tabellen mit mindestens drei
Zellen pro Zeile. Zweispaltige Parameter-, Typ- und Codetabellen blieben Prosa;
leere Zellen gingen im `\s{2,}`-Split verloren; der Reader fiel bei kurzen oder
headerlosen Tabellen auf `<pre class="table-block">` zurück.

**Umsetzung:**

- `PdfLine` trägt exakte Zellkanten (`PdfCell.startX/endX`) aus den
  Glyph-Gaps; `cells()` nutzt sie statt des Zeichenoffsets.
- **Seitenspalten-Lesereihenfolge:** `detectSideColumnGutter` läuft nur, wenn
  der Primär-Gutter `null` ist, und trennt schmale linke Randspalten vom
  Haupttext (Doc 111/Seite 271, DISP). Der Corpus-Audit
  `PdfSideColumnAuditTest` vergleicht vor/nach: 55 von 16 960 Seiten ändern
  sich, die negativen Seiten 236/268 bleiben identisch. Der Detektor ist
  kein Tabellenfix; die 82 verpassten Zweispalten-*Tabellen*läufe bleiben
  ein separates Tabellenerkennungs-Thema.

- `PdfLayoutExtractor.twoColumnTableEnd` erkennt Zweispalten-Tabellen aus
  stabilen Spaltenkanten, losem Zeilenabstand, kurzen Labelspalten und einem
  echten Gutter. Index/TOC, zweispaltige Prosa, Bullet-Listen und Running
  Footer werden abgewiesen; Symboltabellen mit verschiedenen Markern bleiben.
- `TABLE`-Blöcke werden als kanonisches Markdown serialisiert. Leere Zellen
  bleiben leer, die Spaltenzahl ist stabil; headerlose Tabellen bekommen eine
  leere Kopfzeile, die der Renderer als `<tbody>` ohne `<thead>` darstellt.
- `PdfTableMerger` parst Markdown-Zeilen, normalisiert Spaltenzahlen über
  Fragmentgrenzen und klebt keine mehrzeiligen Nicht-Tabellen-Blöcke in die
  letzte Zelle. Kurze umbrochene Zellfortsetzungen werden zusammengeführt.
- Der Renderer akzeptiert zwei Zeilen (ab drei Spalten), headerlose Tabellen,
  `//`-/numerische Kopfzellen, Trennlinien und behält Gitter-/Überlängen-Guards.

**Messung (IBM-Korpus, 24 PDFs / 16 960 Seiten, Audit 2026-11-06):**

| Metrik | vorher | nachher |
|---|---:|---:|
| `TABLE`-Blöcke | 2 852 | 3 904 |
| davon HTML-Tabelle | 1 340 | 3 895 (99,8 %) |
| `<pre>`-Fallback | 1 512 | 9 (Zeichenraster) |
| verpasste Zweispalten-Läufe | 507 | 82 |
| `EMPTY_CELL_SHIFT` / `UNEVEN_ROWS` | 21 / 77 | 0 / 0 |

Opt-in-Audit:
`mvn -B -ntp -Dtest=PdfTableQualityAuditTest -Dkb.audit.table=true test`
schreibt `target/table-audit/report.tsv` und `summary.md`.

**Re-Ingest:** Parser- und Präsentationsänderung, also
`--kb.full-rescan=true`; `rebuild-index` reicht nicht.

---
status: archived
updated: 2026-11-01
supersedes: []
---

# Review — PDF-Extraktion (`ingest/parse`), 2026-10-31

**Scope:** `src/main/java/org/example/kb/ingest/parse/Pdf*.java` +
`TextNormalizer.java` (2 983 Zeilen).
**Bezug:** [ARCHITECTURE.md](../../ARCHITECTURE.md) · [PDF-QUALITY.md](../../PDF-QUALITY.md) ·
[SOURCES.md](../../SOURCES.md).
**Status:** Review abgeschlossen. Fixes am 2026-11-01 umgesetzt und verifiziert
(11/11 Regressionstests grün, 1007 Tests ohne Failures, Audit grün, keine
Commits). R2 ist strikt paritätisch umgesetzt; kurze Fußnoten,
`See page 5` / `See note 7` / `See appendix 5` und führende Seitenzahl-Footer
sind behoben. Ein dokumentierter Randfall bleibt: R4 bei 6-pt-Fußnotenlabels.
Details in [Verifikation 2026-11-01](#verifikation-2026-11-01).

## Methode

- Gelesen: `PdfLayoutExtractor`, `PdfDocumentParser`, `PdfTableMerger`,
  `PdfOutlineParser`, `PdfPage`, `PdfLine`, `PdfBlock`, `TextNormalizer`.
- PDFBox-3.0.8-Verhalten geprüft, wo die Review-Aussage davon abhängt
  (`PDFTextStripper`, `LegacyPDFStreamEngine`, `TextPosition.getYDirAdj`) —
  per `javap` aus dem Jar in `~/.m2`.
- Drei Befunde empirisch belegt: kurze/gescannte Seiten im Layout-Modus,
  Fußnoten auf gemeinsamer Baseline, Superscript-Reihenfolge. Reproduktionen
  in [Anhang A](#anhang-a-reproduktionen).
- **Korpus-Scan** über alle 24 IBM-PDFs (16 988 Seiten): 0 Seiten mit
  Rotation, 0 Seiten mit `CropBox != MediaBox`, 0 Seiten mit 1–99
  Nicht-Whitespace-Zeichen. Keine entfernte Zeile mit eindeutigem Inhalt
  außer Front-Matter-Running-Footern. R2/R3/R5 haben damit **keinen**
  IBM-Anker und werden als Fixture-Tests abgedeckt.
- **Verifikation 2026-11-01:** die volle Suite ist gelaufen; Ergebnisse,
  Restfälle und der Arbeitsstand stehen in
  [Verifikation 2026-11-01](#verifikation-2026-11-01). Die Regressionstests
  waren bis zur Behebung bewusst rot und sind seit dem Fix grün.

## Zusammenfassung

| ID | Schwere | Ort | Befund | Status 2026-11-01 |
|---|---|---|---|---|
| R1 | 🔴 | `PdfDocumentParser.java:428`, `456-489` | Footer-Band löscht Fußnoten (nur y-basiert, ohne Textprüfung) | ✅ behoben |
| R2 | 🔴 | `PdfDocumentParser.java:157-179` vs. `201-212` | Scan-Guard `MIN_PAGE_CHARACTERS` fehlt im Default-Pfad (`pdf-layout=true`) | ✅ behoben (strikte Parität) |
| R3 | 🔴 | `PdfDocumentParser.java:468` | Fußband rechnet gegen `MediaBox`, PDFBox misst CropBox-relativ | ✅ behoben |
| R4 | 🟡 | `PdfLayoutExtractor.java:76`, `338-370` | Superscript/Subscript wird eigene Zeile und vor den Satz gezogen | ✅ behoben; ⚠️ 6-pt-Labels |
| R5 | 🟡 | `PdfDocumentParser.java:342` vs. `481` | Textlose Seiten verzerren den Nenner (Legacy-Pfad) | ✅ behoben |
| R6 | 🟡 | `PdfTableMerger.java:197-221` | Zwei unabhängige Tabellen ohne Caption werden verschmolzen | ✅ behoben |
| R7 | 🟡 | `PdfTableMerger.java:282-286` | Repeat-Header > 3 Zeilen leckt als Datensatz in die Folgetabelle | ✅ behoben |
| R8 | 🟡 | `PdfLayoutExtractor.java:663-686` | `dominantFontSize`/`dominantStyle` ohne Null-Guard auf `getUnicode()` | ✅ behoben |
| R9 | 🟡 | `PdfLayoutExtractor.java:1026-1066` | Zwei dicht gesetzte Bold-Headings können verschmelzen | ✅ behoben |
| R10 | 🔵 | `PdfDocumentParser.java:166-178` | O(k²)-Kopien je Seite; Out-of-range-Seiten werden still geklemmt | ✅ behoben |
| R11 | 🔵 | `PdfOutlineParser.java:190-202` | Unbeschränkte Regex auf ungekürztem Outline-Titel (CPU-DoS), Info-Titel ungekürzt | ✅ behoben (Security) |
| R12 | 🔵 | `PdfOutlineParser.java:113-134` | Rekursive Outline-Traversierung ohne Zyklus-/Tiefenschutz | ✅ behoben (Security) |
| R13 | 🔵 | `PdfLayoutExtractor.java:943-969` | Zell-x nur über Zeichenoffset approximiert; leere Zellen kollabieren | ✅ dokumentiert |

## Verifikation 2026-11-01

Alle Läufe aus dem Repo-Root. Working Tree ohne Commit (`HEAD` = `d47f224`).

| Prüfung | Ergebnis |
|---|---|
| `mvn -B -ntp -Dtest='PdfLayoutContractRegressionTest,PdfIbmExtractionRegressionTest' test` | **11/11 grün**, 0 Errors, **0 Skipped** (IBM-Korpus vorhanden, R4 lief) |
| `mvn -B -ntp -Dtest='PdfDocumentParserTest,PdfTableMergerTest,PdfLayoutExtractorTest,PdfOutlineParserTest' test` | **58/58 grün** (Summe der vier genannten Klassen) |
| `mvn -B -ntp test` | **1007 Tests, 0 Failures, 0 Errors, 4 Skipped**, BUILD SUCCESS |
| `mvn -Dtest=PdfFooterAuditTest -Dkb.audit.pdf=true test` | **1/1 grün**, 77,3 s (Nachprüfung) |
| Surefire-XML (`target/surefire-reports`) | nur erwartete opt-in-Skips: `kb.audit.pdf` (2×), `kb.train.answerability`, `kb.verify.probes` |

Zusätzliche Stichproben mit einem Wegwerf-Harness (danach entfernt):

- **R4:** `db2_built-in_routines_and_views_115.pdf` S. 60 →
  `enclose a character string.2 If you want ...`; `zos_basics.pdf` S. 29 →
  `... manage petabytes1 of data ...`. Der Marker bleibt im Host, nichts wird
  gelöscht. Beides ist inzwischen als Inhalts-Assertion automatisiert.
- **R11:** `normalizeTitle("Title " + ".".repeat(100_000))` → `Title` in **1 ms**;
  der Regressionstest hat ein 5-s-`@Timeout`.
- **R12:** größter IBM-Outline **1 151** Entries
  (`cobol_programming_guide.pdf`), Cap 10 000 → keine Truncation im Korpus;
  der Zyklusfall ist als Test abgedeckt.
- **R1:** `"1 See guide A"` (ohne Punkt) bleibt erhalten; auch
  `"1 See page 5"`, `"2 See note 7"`, `"4 See appendix 5"`,
  `"5 See clause 4"` und `"6 See rule 2"` bleiben stehen. Abgedeckt durch
  `keepsShortFootnotesWithoutSentencePunctuation`.
- **R2:** strikte Parität in beiden Pfaden; `"Page 1"` wird verworfen. Die
  betroffenen Bestands- und Regressions-Fixtures wurden auf ≥ 100
  Nicht-Whitespace-Zeichen erweitert, ohne Assertions zu ändern.

Arbeitsstand: `docs/SOURCES.md`, `PdfDocumentParser`, `PdfLayoutExtractor`,
`PdfOutlineParser`, `PdfTableMerger`, `PdfDocumentParserTest`,
`PdfLayoutExtractorTest`, `PdfOutlineParserTest`,
`PdfIbmExtractionRegressionTest` und `PdfLayoutContractRegressionTest` geändert
bzw. ergänzt; dieses Dokument ist neu/untracked. Keine Commits, keine Assertion
abgeschwächt.

## 🔴 Bugs

### R1 — Footer-Band entfernt Fußnoten

`PdfDocumentParser.java:428` (`nearAnyBand`), Entscheidung in `456-489`.

`detectFooterBands` sammelt alle Zeilen in der unteren 15 %-Zone und gruppiert
sie nur nach y. `removeRepeatedHeaderFooterLines` entfernt danach **jede**
Zeile auf einer solchen Baseline, unabhängig vom Text. Fußnoten stehen in
Handbüchern regelmäßig auf derselben Baseline, haben aber pro Seite anderen
Inhalt.

Reproduziert mit vier Seiten, Body-Text plus je einer eigenen Fußnote auf
derselben Baseline. Ergebnis: alle vier Fußnoten fehlen im `NormDoc`.

Fix: Band-Treffer zusätzlich an den Text koppeln — entweder Wiederholungszähler
für den normalisierten Text verlangen oder `isPageFurniture`-Kriterien
(Kürze, keine Satzzeichen, keine Satzstruktur) vor der Löschung prüfen.
Regressionstest: `keepsPerPageFootnotesOnASharedBaseline`
(`PdfLayoutContractRegressionTest`).

**Umsetzung 2026-11-01:** `nearAnyBand`-Treffer werden zusätzlich über
`isFooterFurniture` gegated; das Band bleibt aktiv. Mit Seitenzahl (leading oder
trailing) gelten ≤ 80 Zeichen / ≤ 8 Wörter als Furniture, ohne Seitenzahl nur
≤ 24 Zeichen / ≤ 2 Wörter. Eine führende Zahl zählt nur bei titelartigen Zeilen
(Key ≥ 4 Wörter) als Seitenzahl, damit Fußnotenmarker wie `1 See guide A`
erhalten bleiben. `REFERENCE_SUFFIX` erkennt Referenzendungen generisch
(`See page 5`, `See note 7`, `See appendix 5`, `See clause 4`, `See rule 2`);
`LEADING_FOOTNOTE_REFERENCE` schützt zusätzlich kurze Fußnoten, die mit einem
Marker und `See`/`Refer`/`Compare` beginnen. Damit bleiben kurze Fußnoten
erhalten, während `Confidential`, `Footer alpha`,
`Chapter 1. Review Notes  480` und
`18  IBM Db2 V11.5: Configuration Parameters` entfernt werden. Tests:
`keepsPerPageFootnotesOnASharedBaseline`,
`keepsShortFootnotesWithoutSentencePunctuation` und
`removesLeadingPageNumberFootersInLayoutMode`; alle Bestandstests grün.
Stichprobe `application-programming_pdf.pdf` (799 Seiten): 11
Leading-Number-Zeilen im unteren Band überleben, ausschließlich echte
Tabellen-/Code-Inhalte, keine Running Footer.

### R2 — Scan-Guard gilt nicht im Default-Pfad

`PdfDocumentParser.java:157-179` (`layoutPageBlocks`) gegen `201-212`
(`pageBlocks`, Legacy).

`MIN_PAGE_CHARACTERS = 100` (`:66`) wird nur im Legacy-Pfad geprüft. Da
`kb.ingest.pdf-layout` per Default `true` ist (`application.yml:135`), gilt die
Zusage aus Javadoc `:40-42` und `docs/SOURCES.md:216` („Scans mit < 100
Zeichen/Seite werden ohne OCR übersprungen“) für den Produktionspfad nicht.

Reproduziert mit zwei Seiten, die nur `Page 1` / `Page 2` enthalten:

```
legacy = REJECTED: PDF contains no extractable text (scanned?)
layout = 2 sections, [Page 1:[Prose[text=Page 1]], Page 2:[Prose[text=Page 2]]]
```

Damit wird ein gescannter Stempel-PDF als zwei Müll-Chunks indexiert. Fix: in
`layoutPageBlocks` pro Seite die Nicht-Whitespace-Zeichen zählen und Seiten
unter `MIN_PAGE_CHARACTERS` verwerfen — dann greift auch die
„scanned“-Ablehnung (`:116-118`) wieder. Achtung: `PdfDocumentParserTest`
nutzt überwiegend den No-arg-Konstruktor (Legacy), der Default-Pfad ist für
diesen Vertrag ungetestet.

**Umsetzung 2026-11-01:** Strikte Parität in beiden Pfaden: `layoutPageBlocks`
und `pageBlocks` verwerfen jede Seite mit `< 100` Nicht-Whitespace-Zeichen nach
der Header/Footer-Entfernung. `isUsablePage`/`MIN_PAGE_WORDS` und die
Satz-/Tabellen-Ausnahme wurden entfernt. `docs/SOURCES.md` und der
Parser-Javadoc beschreiben wieder den reinen 100-Zeichen-Vertrag.

Betroffene Fixtures wurden auf ≥ 100 Zeichen erweitert, ohne Assertions zu
ändern: `pdfWithNumberedAlternatingFooters` und `pdfWithMultiPageTable` in
`PdfDocumentParserTest` sowie die R1/R3/R5-Fixtures in
`PdfLayoutContractRegressionTest` (eine zusätzliche Body-Zeile). Die
R3-Fixtures hatten **vor** der Erweiterung nach Footer-Entfernung 94
Nicht-Whitespace-Zeichen (Rohseite 106/113); die frühere Annahme
„106/113 genügen“ war falsch. Nach der Erweiterung liegen sie über 100.
`rejectsNearEmptyPagesInLayoutMode` bleibt grün.

### R3 — Fußband gegen MediaBox statt CropBox

`PdfDocumentParser.java:468`:

```java
float height = pdf.getPage(page.page() - 1).getMediaBox().getHeight();
if (line.y() < height * 0.85f) continue;
```

PDFBox konstruiert `TextPosition` mit `pageSize = page.getCropBox()`
(`LegacyPDFStreamEngine.processPage`) und übersetzt Glyphen um deren
`lowerLeft`. `line.y()` (`getYDirAdj()`) ist damit **CropBox-relativ**; die
Schwelle hier MediaBox-basiert.

Folgen:

- `CropBox != MediaBox` (üblich bei Verlags-PDFs): Schwelle liegt außerhalb
  des Texts (Footer bleibt stehen) oder im Body (Body-Zeilen werden gelöscht).
- Abweichender `CropBox`-Ursprung (`lowerLeft != 0`): derselbe Effekt, auch
  bei gleicher Höhe.
- `getMediaBox()` kann bei defekten PDFs `null` liefern → NPE →
  `MalformedDocumentException` für den ganzen Doc.

Fix: `getCropBox()` mit `getMediaBox()`-Fallback und Null-Guard;
`PdfPageService:196` nutzt die CropBox bereits.

**Umsetzung 2026-11-01:** `getCropBox()` mit `getMediaBox()`-Fallback, beide
Rückgaben null-geprüft; keine Rotationsmathematik. Beide CropBox-Tests grün.

**Korrektur nach Verifikation:** Die frühere Zusatzannahme „`/Rotate 90|270`
verschiebt die Referenz auf die Seitenbreite“ gilt nicht für `/Rotate` allein.
Gemessen an einer A4-Seite mit `/Rotate 90` und Text bei `y = 300` liefert
`getYDirAdj()` 541.9, also `842 − 300` (MediaBox-Höhe). `getDir()` kommt aus
der Textmatrix, nicht aus der Seitenrotation; breitenbasiert wäre es nur bei
Text, der mit einer 90/270-Textmatrix gezeichnet ist. Kein IBM-PDF hat
Rotation oder derartigen Text, daher ist die Rotation kein eigener Befund.

## 🟡 Risiken

### R4 — Inline-Scripts brechen die Zeilenordnung

`PdfLayoutExtractor.java:76` (`LINE_Y_TOLERANCE = 2.0f`), Gruppierung
`338-370`.

Die Toleranz ist fontgrößenunabhängig. Ein Superscript bei 12 pt sitzt ~3-4 pt
über der Grundlinie und wird damit eine eigene Zeile. Da nach y sortiert wird,
landet sie **vor** dem Satz.

Reproduziert (`The DBCS` + Superscript `1` + Fortsetzung):

```
y=137.89 x=110.0 text=[1]
y=141.89 x=50.0  text=[The DBCS parameter controls double-byte character sets in the database.]
```

Der Marker ist vom Bezugswort getrennt und wird als eigener Mini-PROSE-Block
gechunkt. IBM-Anker (Korpus-Scan): 46 Seiten in `zos_basics.pdf`, u. a. S. 29
(`1` bei 7 pt, 3.96 pt über einer 9-pt-Zeile), und vier Seiten in
`db2_built-in_routines_and_views_115.pdf`, u. a. S. 60 (`2` bei 7 pt, 3.33 pt
über einer 10-pt-Zeile). Fix: Toleranz fontskaliert
(`max(1.5, 0.3 * size)`) oder Post-Pass, der Gruppen mit deutlich kleinerer
Schrift im 0.4-em-Band in die Nachbargruppe merged und nach x einsortiert. Die
globale Toleranz anzuheben ist riskant, weil sie bei kleinen Fußnotenschriften
echte Nachbarzeilen verschmelzen würde.

**Umsetzung 2026-11-01:** `mergeInlineScripts` merged numerische Gruppen
(≥ 1,5 pt kleiner, `dy ≤ 6`, x im Host) vor der Gutter-Erkennung; `baselineY`
nimmt die dominante Schrift, damit der Marker die Zeile nicht verschiebt. Beide
IBM-Tests grün; Glyph-Erhalt automatisiert bestätigt
(`string.2`, `petabytes1`).

**Restfall:** Auf `zos_basics.pdf` S. 29 bleiben 6-pt-Fußnotenlabels („1“, „2“)
eigene Zeilen. Sie stehen **links vor** dem 7-pt-Fußnotentext
(`x = 164.16` vs. `171.24`) und sind nur 1,0 pt kleiner; der Merge verlangt
Marker innerhalb der Host-Ausdehnung und ≥ 1,5 pt Größenabstand. Die Reihenfolge
ist korrekt, aber Label und Fußnotentext werden getrennt gechunkt.

### R5 — Inkonsistente Nenner bei Kopf/Fuß-Erkennung

`PdfDocumentParser.java:342` teilt durch `pageLines.size()`,
`detectFooterBands` (`:464`, `:481`) durch `pagesWithLines`.

**Präzisierung nach Verifikation:** Im Layout-Pfad sieht der Extractor
textlose Seiten gar nicht — PDFBox ruft für Seiten ohne Text kein
`startPage`/`endPage` auf (Fixture mit 8 Seiten, davon 5 leer → `pages=3`).
Die Verzerrung trifft daher den **Legacy-Pfad** (`kb.ingest.pdf-layout=false`,
`pageTexts` hat einen Eintrag pro Dokumentseite) sowie Seiten mit Resttext
unter der Scan-Schwelle, sobald sie im Layout-Pfad überleben (R2). Fix:
denselben Nenner (`pagesWithLines`) verwenden.

**Umsetzung 2026-11-01:** `detectRepeatedHeaderFooterLines` zählt
`pagesWithLines` und nutzt ihn als Nenner; Test grün.

### R6 — Unabhängige Tabellen werden verschmolzen

`PdfTableMerger.canContinue` (`:197-221`) akzeptiert eine Folgetabelle, wenn
`next.pageFrom() <= pageTo + 1` und die Zellenzahl gleich ist — ohne
Seitenwechsel, ohne wiederholte Kopfzeile, ohne `(continued)`-Caption und ohne
geometrische Lücke. Zwei direkt aufeinanderfolgende Tabellen ohne Caption
werden damit zu einer. Fix: Merge nur bei echtem Seitenwechsel, Repeat-Header,
akzeptierter Caption oder erkanntem Gap; sonst trennen.

**Umsetzung 2026-11-01:** `canContinue(next, hasGap)`; auf derselben Seite
merge nur noch `hasGap || captionAllowsContinuation`, zusätzlich muss die
Spaltenform (`dominantColumns`/`cellCount`) weiter passen. Auch der
Repeat-Header-Kurzschluss über Seitengrenzen verlangt jetzt einen passenden
Header-Prefix **und** übereinstimmende Spaltenzahl. Repeat-Header allein reicht
auf derselben Seite nicht mehr. Test und `PdfTableMergerTest` grün.

### R7 — Repeat-Header nur bis drei Zeilen

`PdfTableMerger.java:282-286` begrenzt das Überspringen auf `MAX_HEADER_ROWS`.
Ein vierzeiliger Wiederholungskopf bleibt als Datensatz in der Folgetabelle.
Entweder Limit erhöhen oder Header-Erkennung über alle führenden Zeilen laufen
lassen, die in `headerKeys` stehen.

**Umsetzung 2026-11-01:** `MAX_HEADER_ROWS = 8`; `repeatedHeaderPrefix`
vergleicht die führenden Zeilen **positionsbasiert** mit dem ersten Fragment,
begrenzt auf dieses Header-Fenster, und überspringt nur die zusammenhängende
Prefix-Sequenz. Datenzeilen werden nicht über eine Mengen-Suche verschluckt.
Test grün.

### R8 — Null-Guard fehlt in den Dominanz-Helfern

`PdfLayoutExtractor.java:663-686` ruft `glyph.getUnicode().length()` ohne
Prüfung. Aktuell sicher, weil `groupByBaseline` (`:344`) Null-Unis
herausfiltert — eine Invariante, die kein Compiler und kein Test absichert.
Fix: in `dominantFontSize`/`dominantStyle` `null` überspringen.

**Umsetzung 2026-11-01:** Beide Helfer überspringen Glyphen mit `null`-Unicode;
kein Test (nur per Reflection erreichbar), Code-Review bestätigt.

### R9 — Zwei Headings können verschmelzen

`headingEnd` (`:1026-1066`) merged Folgezeilen, solange `isHeading(next)`,
Fontgröße ±0.75 pt und Gap ≤ `1.6 * medianLineHeight`; `couldBeWrapped`
(`:1057`) verlangt nur ≥ 45 % der **Seiten**-Maximalbreite. Ein breites Heading,
direkt gefolgt von einem kurzen gleich großen Bold-Heading („Connecting to the
database“ / „Prerequisites“), wird zu einem Block. Fix: Textspaltenbreite statt
Seitenmaximalbreite, und Wrap nur ohne Satzende sowie wenn die Folgezeile nicht
wie ein neues Heading beginnt.

**Umsetzung 2026-11-01:** `bodyColumnWidth` (Body-Schrift ±1 pt, ohne
Tabellenzeilen) ersetzt die Seiten-Maximalbreite; `startsNewHeading` bricht den
Merge bei kurzen Folge-Headings (genau 1 Wort, ≤ 45 % Spaltenbreite,
Großbuchstaben-Start), außer die aktuelle Zeile endet mit einem
Fortsetzungssignal (Komma, Bindestrich, Konjunktion/Präposition). Zweiwort-
Folgezeilen wie `Setup Guide` werden dadurch als Umbruch gemergt. R9-Test,
`mergesWrappedHeadingWithTwoWordSecondLine` und
`mergesWrappedLargeBoldHeading` grün.

## 🔵 Nits

### R10 — Seitenliste wird pro Block kopiert

`PdfDocumentParser.java:166-178` liest `pages.get(page - 1)`, kopiert, fügt
einen Block hinzu und schreibt `List.copyOf` zurück — O(k²) je Seite mit k
Blöcken. Zusätzlich klemmt `Math.max(1, Math.min(pages.size(), block.pageFrom()))`
fehlerhafte Seitenbereiche still auf 1 bzw. die letzte Seite. Fix: mutable
Listen, einmal pro Seite kopieren; Out-of-range loggen statt klemmen.

**Umsetzung 2026-11-01:** Mutable Page-Listen, einmalige `List.copyOf`-Kopie am
Ende; Out-of-range-Blöcke werden per `log.debug` gemeldet und übersprungen.

### R11 — Unbeschränkte Regex und ungekürzte Titel (Security)

`PdfOutlineParser.normalizeTitle` (`:190-202`) wendet `LEADER_SUFFIX`
(`:70-71`, `[\s.·•…_-]*(?:\.{2,}|·{2,}|…)`) auf den **rohen**, noch nicht auf
`MAX_TITLE_LENGTH` gekürzten Outline-Titel an. Ein Titel aus sehr vielen
Punkten erzeugt quadratisches Backtracking — CPU-DoS über ein untrusted PDF,
bevor die Kürzung greift. `PdfDocumentParser.resolveTitle` (`:288-297`)
übernimmt zusätzlich den Info-Titel ungekürzt in Index und Chunks. Fix: Länge
vor der Regex kappen (z. B. 4 KiB), Muster atomar/possessiv formulieren, Titel
anschließend auf 300/512 Zeichen begrenzen.

**Umsetzung 2026-11-01:** `LEADER_SUFFIX` entfernt; `stripLeaderSuffix` scannt
einmal von rechts nach links (linear). Raw-Titel werden vor dem Scan auf 512
Zeichen gekappt, Info-Titel ebenfalls begrenzt; beide Kürzungen laufen über
Code-Points (`truncateToCodePoints`), damit keine Surrogatpaare zerteilt werden.
Neuer Regressionstest
`PdfOutlineParserTest#boundsHostileLeaderRunTitlesWithoutBacktracking`
(100 000 Punkte → `Title`, gemessen 1 ms) mit 5-s-`@Timeout`, damit eine
Rückkehr zu quadratischem Verhalten die Suite rot statt hängend macht.

### R12 — Outline-Traversierung ohne Zyklus-/Tiefenschutz (Security)

`PdfOutlineParser.collect` (`:113-134`) läuft rekursiv über `PDOutlineItem`
ohne `visited`-Set und ohne Tiefenlimit. Ein zyklischer oder extrem tiefer
Outline führt zu Endlosrekursion/`StackOverflowError`. `PdfDocumentParser.parse`
(`:134-138`) fängt nur `IOException | RuntimeException`; ein `Error` entkommt
und reißt den Batch-Step statt nur den einen Dokument-Kandidaten. Fix: iterative
Traversierung mit `Set<COSObject>` und Tiefencap.

**Umsetzung 2026-11-01:** Iterativ mit `IdentityHashMap`-Visited-Set,
`MAX_TRAVERSAL_DEPTH = 32`, `MAX_OUTLINE_ENTRIES = 10_000` und
`MAX_OUTLINE_ITEMS = 20_000`; `RuntimeException` beim Traversieren wird
abgefangen (Fallback auf gelesene Entries). Der Zyklusfall ist als
`PdfOutlineParserTest#stopsAtCyclicOutlineAndKeepsCollectedEntries` (5-s-
`@Timeout`) abgedeckt. Größter IBM-Outline: 1 151 Entries, also keine
Truncation im Korpus.

### R13 — Zell-x nur approximiert

`PdfLayoutExtractor.cellStartX` (`:943-949`) schätzt Zellpositionen über den
Zeichenoffset, und `cells` (`:951-969`) lässt leere Zellen in `\s{2,}`
kollabieren, wodurch sich Spaltenindizes verschieben. Für die
Alignment-Heuristik akzeptabel, aber als Limit im Javadoc nennen (Beispiel:
Tabelle mit leerer Mittelspalte).

**Umsetzung 2026-11-01:** Als Limitierung in `cellStartX`/`cells` dokumentiert;
kein Verhaltensfix nötig.

## Weitere Doku-Abweichungen

- `PdfLayoutExtractor.java:36-38` und `PdfLine.java:11-13` („leading
  indentation is preserved“): `toLine` beginnt mit dem ersten Glyph; Einzug
  bleibt nur erhalten, wenn das PDF echte Space-Glyphen liefert. Relevant, weil
  `isCodeLine` (`:1080`) `leadingSpaces >= 2` verlangt.
- `PdfDocumentParser`-Javadoc und `docs/SOURCES.md` beschreiben wieder den
  strikten 100-Zeichen-Guard; die zwischenzeitliche Satz-/Tabellenheuristik ist
  entfernt. ✅
- `PdfLayoutExtractor.java:56-57` („more than two columns ...“): am
  2026-11-01 präzisiert (Mittel- und Rechtsspalte werden bei drei Spalten
  zeilenweise verschränkt). ✅

## Stärken

- Gutter-Erkennung ist sauber begründet: Korridorbreite statt häufigstem
  Indent, mit `leftOnly`/`crossing`-Guards; die IBM-Fehlfälle sind im Javadoc
  dokumentiert.
- `attachBlockPages` über `IdentityHashMap` ist korrekt (Records mit
  Value-Equality, geteilte Instanzen) und löst „Section-Range vs. Block-Seite“
  ohne Umbau des Assemblers.
- Tabellen-Erkennung hat eine implizite, fontgrößenunabhängige Invariante:
  `spaceWidth = 0.5 em` plus Rundung ⇒ `\s{2,}` entspricht einem Gap ≥ ~0.75 em.
  Genau deshalb wird Fließtext nicht als Tabelle fehlklassifiziert. Sollte als
  Kommentar dokumentiert werden.
- `PdfTableMerger`, `PdfOutlineParser`, `PdfLayoutExtractor` sind zustandslos
  bzw. package-private gekapselt; Determinismus und Thread-Sicherheit sind
  eingehalten.

## Regressionstests

Zwei neue Testklassen. Sie waren bis zur Behebung **rot** und sind seit dem
2026-11-01 **grün** (11/11, IBM-Tests liefen). Die Fixtures der R1/R3/R5-Fälle
wurden nach der strikten R2-Entscheidung um eine zweite Body-Zeile ergänzt,
damit sie die 100-Zeichen-Schwelle nach der Footer-Entfernung sicher
überschreiten; Assertions blieben unverändert.

- `src/test/java/org/example/kb/ingest/parse/PdfLayoutContractRegressionTest.java`
  — Fixtures und Unit-Tests für R1, R2, R3, R5, R6, R7, R9.
- `src/test/java/org/example/kb/ingest/parse/PdfIbmExtractionRegressionTest.java`
  — IBM-verankert für R4, mit `assumeTrue` auf `data/ibm`.

| Test | Befund | Anker |
|---|---|---|
| `keepsPerPageFootnotesOnASharedBaseline` | R1 | Fixture |
| `keepsShortFootnotesWithoutSentencePunctuation` | R1 | Fixture |
| `rejectsNearEmptyPagesInLayoutMode` | R2 | Fixture |
| `removesFooterOnPageWithSmallerCropBox` | R3 | Fixture |
| `removesFooterOnCropBoxWithOffsetOrigin` | R3 | Fixture |
| `detectsHeaderWhenBlankPagesOutnumberTextPages` | R5 | Fixture (Legacy-Pfad) |
| `doesNotMergeTwoIndependentTablesOnTheSamePage` | R6 | Unit (`PdfTableMerger.merge`) |
| `dropsARepeatedFourRowHeaderOnPageContinuation` | R7 | Unit (`PdfTableMerger.merge`) |
| `keepsTwoAdjacentBoldHeadingsSeparate` | R9 | Unit (`PdfLayoutExtractor.classify`) |
| `keepsInlineFootnoteMarkerOnDb2BuiltInRoutinesPage60` | R4 | `db2_built-in_routines_and_views_115.pdf` S. 60 |
| `keepsInlineFootnoteMarkerOnZosBasicsPage29` | R4 | `zos_basics.pdf` S. 29 |

```bash
mvn -B -ntp -Dtest='PdfLayoutContractRegressionTest,PdfIbmExtractionRegressionTest' test
```

Ergebnis am 2026-11-01: **11 Tests, 11 grün, 0 Errors, 0 Skipped** (IBM-Korpus
vorhanden; R4 lief). Der ursprüngliche Rot-Stand war
`10 Tests, 10 Failures, 0 Errors, 0 Skipped` (vor dem zusätzlichen R1-Test) und
ist als TDD-Nachweis im
[Verifikationsabschnitt](#verifikation-2026-11-01) festgehalten. Die
R4-Assertion ist strukturell (kein numerisches Fragment mit kleiner Schrift
darf als eigene Zeile überleben, wenn es horizontal in einer größeren Zeile
liegt); zusätzlich prüfen beide IBM-Tests den Glyph-Erhalt als
Inhalts-Assertion (`string.2`, `petabytes1`).

Die Zuordnung Test → Fix (Sollverhalten, Fallstricke, Abnahme) steht im
[Umsetzungsplan](#umsetzungsplan-für-den-fix-agenten).

**Nicht abgedeckt:** R8 (nur per Reflection erreichbar, heute nicht
auslösbar), R10 (Performance), R13 (dokumentierte Limitierung). R11 und R12
sind durch die neuen `@Timeout`-Regressionstests abgedeckt.

## Offene Punkte

- **R4-Restfall:** 6-pt-Fußnotenlabels auf `zos_basics.pdf` S. 29 bleiben eigene
  Zeilen: Sie stehen links vor dem 7-pt-Fußnotentext (`x = 164.16` vs.
  `171.24`) und sind nur 1,0 pt kleiner; der Merge verlangt Marker innerhalb der
  Host-Ausdehnung und ≥ 1,5 pt Größenabstand. Die Reihenfolge ist korrekt, Label
  und Text werden aber getrennt gechunkt.
- `PdfFooterAuditTest` ist opt-in (`-Dkb.audit.pdf=true`) und deckt die
  Band-Fälle aus R1/R3 nicht ab; die Layout-Pfad-Tests in
  `PdfDocumentParserTest` nutzen `new PdfDocumentParser(true)` nur für
  vorhandene Positivfälle.
- Der Korpus-Scan (24 PDFs, 16 988 Seiten) sollte nach jedem Parser-Fix
  wiederholt werden; er ist als Wegwerf-Harness gebaut worden und nicht Teil
  der Suite.

## Umsetzungsplan für den Fix-Agenten

**Stand:** 2026-11-01. Der Plan wurde umgesetzt; die Regressionstests sind
grün (11/11, IBM-Korpus vorhanden), die betroffenen Bestandstests sind
58/58 grün, die volle Suite ist grün (1007 Tests). Der ursprüngliche Rot-Stand
war `Tests run: 10, Failures: 10, Errors: 0, Skipped: 0`, exit 1. Verifikation
und der verbleibende R4-Restfall stehen in
[Verifikation 2026-11-01](#verifikation-2026-11-01); R2 ist wie geplant strikt
paritätisch umgesetzt. Die Befundbeschreibungen stehen oben und werden hier
nicht wiederholt.

### Arbeitsreihenfolge

| Block | Befunde | Begründung |
|---|---|---|
| 1 🔴 | R3 → R1 → R2 | Datenverlust und gebrochener Contract im Produktionspfad (`pdf-layout=true`): R3 kann den ganzen Dokument-Parse per NPE verlieren, R1 löscht echten Inhalt, R2 indexiert Scan-Müll. R3 zuerst, weil R1 und R3 dieselbe Methode (`removeRepeatedHeaderFooterLines`/`detectFooterBands`) anfassen. |
| 2 🟡 | R4, R5, R6, R7, R9 | Sichtbare Qualitätsfehler (Zeilenordnung, Nenner, Tabellen-Verschmelzung, Header-Leck, Heading-Merge), aber kein Datenverlust. R4 ist IBM-verankert und braucht `data/ibm`; die übrigen sind Fixture-/Unit-Tests. |
| 3 optional 🔵 | R8, R10–R13 | Robustheit/Nits/Security ohne roten Test. Nur mit separater Begründung und eigenem Review anfassen. |

Nach jedem Block die gezielten Tests und mindestens `PdfDocumentParserTest`,
`PdfTableMergerTest`, `PdfLayoutExtractorTest` laufen lassen, nicht erst am Ende.

### R1 — Footer-Band darf keine Fußnoten löschen

- **Schwere/Ort:** 🔴, `PdfDocumentParser.java:428` (`nearAnyBand`-Treffer in
  `removeRepeatedHeaderFooterLines`), Band-Erkennung `:456-489`.
- **Ursache:** `detectFooterBands` gruppiert nur nach y. Die Löschung bei `:428`
  prüft deshalb keinen Text und trifft jede Zeile auf der Baseline, auch eine
  pro Seite wechselnde Fußnote.
- **Sollverhalten:** Ein Band-Treffer entfernt nur laufende Seiten-Furniture.
  Fußnoten mit anderem Text pro Seite bleiben erhalten, auch auf gemeinsamer
  Baseline. Echte, pro Seite wechselnde Running-Footer werden weiter entfernt.
- **Test:** `PdfLayoutContractRegressionTest#keepsPerPageFootnotesOnASharedBaseline`.
- **Fix-Ansatz:** Band weiterhin erkennen, aber die Löschung bei `:428`
  zusätzlich textbasiert gaten:
  `repeated.contains(footerLineKey(text)) || isFooterFurniture(text)`. Als
  Furniture gelten kurze Zeilen ohne Satzende (kein `.`/`!`/`?` am Ende): mit
  Seitenzahl (leading oder trailing) ≤ 80 Zeichen / ≤ 8 Wörter, ohne Seitenzahl
  nur ≤ 24 Zeichen / ≤ 2 Wörter. Eine führende Zahl zählt bei titelartigen
  Zeilen (Key ≥ 4 Wörter) als Seitenzahl; kurze Fußnoten wie `1 See guide A`
  bleiben damit stehen.
- **Fallstricke:**
  - **Kein reiner Wiederholungszähler.** `PdfDocumentParserTest#removesNumberedAlternatingFootersInLayoutMode`
    baut Footer der Form `Chapter N. Review Notes  480`; die sind pro Seite
    textverschieden und werden heute nur über das Band entfernt. Ein
    Repetitions-Gate allein macht diesen Test rot.
  - Band nicht abschalten und `nearAnyBand`-Toleranz (`LINE_Y_TOLERANCE`, 2 pt)
    nicht ändern.
  - `PdfLayoutExtractor.isTableRow`-Ausnahme bei `:424` und die
    Tabellenzeilen im unteren Rand (`keepsRecurringTableRowsInBottomMarginWhileRemovingFooter`)
    erhalten.
  - Im Zweifel Inhalt behalten: ein stehengebliebener Footer ist kosmetisch,
    eine gelöschte Fußnote ist Datenverlust.
- **Abnahme:** R1-Tests `keepsPerPageFootnotesOnASharedBaseline`,
  `keepsShortFootnotesWithoutSentencePunctuation` und
  `removesLeadingPageNumberFootersInLayoutMode` grün;
  `removesRunningHeadersAndFooters`,
  `removesRunningHeadersAndFootersInLayoutMode`,
  `removesNumberedAlternatingFootersInLayoutMode`,
  `keepsRecurringTableRowsInBottomMarginWhileRemovingFooter` bleiben grün.

### R2 — Scan-Guard im Layout-Pfad

- **Schwere/Ort:** 🔴, `PdfDocumentParser.java:157-179` (`layoutPageBlocks`)
  gegen `:201-212` (`pageBlocks`, Legacy); Konstante `MIN_PAGE_CHARACTERS`
  `:66`, Default `application.yml:135`.
- **Ursache:** Die 100-Zeichen-Prüfung läuft nur im Legacy-Pfad. Im
  Produktionspfad werden Seiten mit `Page 1`/`Page 2` als Prosa indexiert.
- **Sollverhalten:** Beide Pfade verwerfen Seiten mit weniger als
  `MIN_PAGE_CHARACTERS` Nicht-Whitespace-Zeichen. Bleibt keine nutzbare Seite
  übrig, wirft `parse` `MalformedDocumentException` mit
  `PDF contains no extractable text (scanned?)` (`:116-118`).
  **Umgesetzt:** strikte Parität in `layoutPageBlocks` und `pageBlocks`; keine
  Wort-/Satzheuristik. Siehe [Verifikation](#verifikation-2026-11-01).
- **Test:** `PdfLayoutContractRegressionTest#rejectsNearEmptyPagesInLayoutMode`.
  Der Test ist grün; die betroffenen Bestands- und Regressions-Fixtures wurden
  auf ≥ 100 Zeichen erweitert, ohne Assertions zu ändern.
- **Fix-Ansatz:** In `layoutPageBlocks` nach
  `removeRepeatedHeaderFooterLines(extractor.extract(pdf), pdf)` und vor
  `extractor.classify(...)` pro `PdfPage` die Nicht-Whitespace-Zeichen der
  Zeilentexte zählen (Hilfsmethode, die `countNonWhitespace` wiederverwendet)
  und Seiten unter der Schwelle aus der Klassifikation nehmen. Die
  `pages`-Liste muss weiterhin `pdf.getNumberOfPages()` Einträge behalten
  (leere Liste für verworfene Seiten), damit `pageSections`/Outline die
  Seitennummern nicht verschieben.
- **Fallstricke:**
  - Guard **nach** der Header/Footer-Entfernung anwenden, wie im Legacy-Pfad;
    sonst zählen entfernte Footer-Zeichen mit.
  - Chapter-Divider-Seiten mit < 100 Zeichen werden verworfen, samt Heading.
    Das entspricht dem Contract (`docs/SOURCES.md:216`).
  - Nicht vor `detectFooterBands` filtern: sonst ändert sich der Nenner aus R5
    unkontrolliert.
  - `PdfTableMerger` bekommt weiterhin echte Seitennummern; ein Merge über eine
    verworfene Seite scheitert ohnehin an `doesNotMergeAcrossASkippedPage`.
- **Abnahme:** R2-Test grün; `rejectsPdfWithoutExtractableText`,
  `assignsTextAfterBlankPagesToTheCorrectOutlineSection`,
  `parsesEveryPageAsSectionWithPageNumbers` bleiben grün. Der Korpus hat laut
  Scan keine Seite mit 1–99 Zeichen, also keine IBM-Regression.

### R3 — CropBox statt MediaBox

- **Schwere/Ort:** 🔴, `PdfDocumentParser.java:468`.
- **Ursache:** `line.y()` ist CropBox-relativ, die Schwelle nutzt aber
  `getMediaBox().getHeight()`. Bei abweichender CropBox landet die Schwelle
  außerhalb des Texts (Footer bleibt) oder im Body; fehlende MediaBox kann
  eine NPE auslösen, die den ganzen Dokument-Parse abbricht.
- **Sollverhalten:** Die 15-%-Schwelle nutzt die Höhe der effektiven Box
  (CropBox, sonst MediaBox). Beide CropBox-Fixtures verlieren ihre Footer; ein
  PDF ohne beide Boxen verliert nicht den ganzen Parse.
- **Tests:** `PdfLayoutContractRegressionTest#removesFooterOnPageWithSmallerCropBox`
  und `#removesFooterOnCropBoxWithOffsetOrigin`.
- **Fix-Ansatz:** `PDRectangle box = pdPage.getCropBox();` wenn `null`, dann
  `pdPage.getMediaBox();` wenn beides `null`, Seite überspringen (debug-loggen)
  statt NPE. `height = box.getHeight()`; keine Rotationsmathematik.
  Referenz für CropBox-Nutzung: `PdfPageService:196`.
- **Fallstricke:**
  - `/Rotate 90` allein ist **kein** eigener Fall: `getYDirAdj()` bleibt
    höhenbasiert (gemessen 541.9 = 842 − 300). Keine width-basierte Sonderlogik.
  - Höhe und Ursprung aus derselben Box ableiten; keine getrennte Rechnung
    gegen den MediaBox-Ursprung. Die Offset-Fixture ist der Nachweis, dass die
    CropBox-Messung vollständig ist.
  - `getCropBox()` kann intern auf die MediaBox zurückfallen; trotzdem beide
    Rückgaben null-prüfen.
- **Abnahme:** beide R3-Tests grün; R1- und Footer-/Tabellen-Tests aus
  `PdfDocumentParserTest` bleiben grün. `PdfFooterAuditTest` deckt R3 nicht ab
  (siehe Offene Punkte).

### R4 — Inline-Marker in die Host-Zeile mergen

- **Schwere/Ort:** 🟡, `PdfLayoutExtractor.java:76` (`LINE_Y_TOLERANCE = 2.0f`),
  Gruppierung `:338-370`; Merge-Punkt ist `toLines` `:322-335`.
- **Ursache:** Die baseline-Toleranz ist fontgrößenunabhängig. Ein 7-pt-Marker
  3.3–4.0 pt über einer 9/10-pt-Zeile wird eine eigene Zeile und landet nach
  y-Sortierung vor dem Satz.
- **Sollverhalten:** Ein numerischer Inline-Marker bleibt Bestandteil der
  Host-Zeile. Keine eigenständige Zeile mit kleinerer Schrift, die horizontal
  in einer größeren Zeile liegt. Der Marker wird **gemergt, nicht gelöscht**.
- **Tests:** `PdfIbmExtractionRegressionTest#keepsInlineFootnoteMarkerOnDb2BuiltInRoutinesPage60`
  (`db2_built-in_routines_and_views_115.pdf` S. 60, `2`, 7 pt, dy 3.33) und
  `#keepsInlineFootnoteMarkerOnZosBasicsPage29` (`zos_basics.pdf` S. 29, `1`,
  7 pt, dy 3.96). Beide haben `assumeTrue` auf `data/ibm`; fehlt der Korpus,
  werden sie übersprungen und dürfen nicht als „grün“ gemeldet werden.
- **Fix-Ansatz:** Nach `groupByBaseline` und vor `detectColumnGutter` einen
  Post-Pass `mergeInlineScripts(groups)` einfügen. Eine Gruppe ist Marker, wenn
  ihr Text `^\d{1,3}$` entspricht, ihre dominante Schrift mindestens 1.5 pt
  kleiner als die Host-Schrift ist, `|yMarker − yHost| ≤ 6` gilt und
  `host.x − 1 ≤ marker.x ≤ host.x + host.width + 1`. Dann die
  `TextPosition`s der Marker-Gruppe in die Host-Gruppe übernehmen, die
  Marker-Gruppe entfernen und die Host-Gruppe neu nach x sortieren. `toLine`
  baut daraus die Zeile; der Marker steht an seiner x-Position im Satz.
- **Fallstricke:**
  - **Globale Toleranz nicht anheben.** Das würde bei kleinen Fußnotenschriften
    echte Nachbarzeilen verschmelzen.
  - Nur eindeutig kleine, rein numerische Gruppen mergen; keine gleichen
    Schriftgrößen und keine Gruppen außerhalb der Host-Ausdehnung.
  - Den Merge vor der Spaltenzuweisung machen, damit der Marker keinen Gutter
    verschiebt.
  - Die strukturelle Assertion erlaubt formal das Löschen des Markers. Der Fix
    muss den Glyph behalten. Optional (nicht Teil des Minimal-Fixes) später
    eine Inhalts-Assertion ergänzen, z. B. dass der Host-Text den Marker
    enthält; die bestehende Assertion nicht abschwächen.
- **Abnahme:** beide R4-Tests grün (wenn `data/ibm` vorhanden); alle Tests in
  `PdfLayoutExtractorTest` bleiben grün, insbesondere
  `splitsTwoColumnPageIntoReadingOrder`,
  `keepsIndentedRightColumnParagraphOutOfTheLeftColumn` und
  `keepsJustifiedErrorCodeColumnsAndFooterOutOfTheGutter`.

### R5 — Gemeinsamer Nenner `pagesWithLines`

- **Schwere/Ort:** 🟡, `PdfDocumentParser.java:342` gegen `:464`/`:481`.
- **Ursache:** `detectRepeatedHeaderFooterLines` teilt durch alle
  `pageLines`-Einträge, `detectFooterBands` durch Seiten mit Zeilen. Im
  Legacy-Pfad enthält `pageTexts` auch textlose Seiten; ein Header auf 3 von 8
  Seiten erreicht die Hälfte nie.
- **Sollverhalten:** Beide Erkennungen verwenden denselben Nenner: Seiten mit
  mindestens einer nicht-blanken Zeile. 3 Header-Seiten bei 8 Gesamtseiten
  (5 leer) werden erkannt.
- **Test:** `PdfLayoutContractRegressionTest#detectsHeaderWhenBlankPagesOutnumberTextPages`
  (Legacy-Pfad, `new PdfDocumentParser(false)`).
- **Fix-Ansatz:** In `detectRepeatedHeaderFooterLines` einmal
  `pagesWithLines` zählen (Liste mit nicht-blankem Eintrag), bei 0 früh
  zurückgeben und `entry.getValue() * 2 >= pagesWithLines` verwenden.
  `MIN_OCCURRENCES_FOR_HEADER_DETECTION` (3) bleibt.
- **Fallstricke:** Nicht `pdf.getNumberOfPages()` verwenden; im Layout-Pfad
  fehlen textlose Seiten bereits in `pages`. Die bestehenden
  Header/Footer-Tests mit 3 von 3 Seiten dürfen unverändert grün bleiben.
- **Abnahme:** R5-Test grün; `removesRunningHeadersAndFooters`,
  `removesRunningHeadersAndFootersInLayoutMode` und
  `PdfLayoutExtractorTest#keepsPageNumbersWhenPdfBoxSkipsBlankPages` grün.

### R6 — Gleiche Seite ist kein Merge-Signal

- **Schwere/Ort:** 🟡, `PdfTableMerger.java:197-221` (`canContinue`).
- **Ursache:** `canContinue` akzeptiert gleiche Zellenzahl (oder einen
  wiederholten Header) ohne Seitenwechsel, Caption oder geometrische Lücke.
  Zwei unabhängige Tabellen auf derselben Seite werden verschmolzen.
- **Sollverhalten:** Zwei Tabellen auf derselben Seite bleiben getrennt, auch
  wenn die zweite dieselbe Kopfzeile wiederholt. Ein echter Seitenwechsel
  (bestehende Regeln), eine akzeptierte Caption oder eine erkannte Lücke
  zwischen Fragmenten erlauben weiterhin den Merge.
- **Test:** `PdfLayoutContractRegressionTest#doesNotMergeTwoIndependentTablesOnTheSamePage`.
- **Fix-Ansatz:** `canContinue` bekommt die Information, ob seit dem letzten
  Fragment eine erkannte Lücke lag (im `merge`-Loop ist das `!gaps.isEmpty()`;
  als Feld/Parameter in `TableBuilder` durchreichen). Regeln:
  - `next.pageFrom() > pageTo`: bisherige Logik (Repeat-Header, gleiche
    Zellenzahl, Caption) unverändert.
  - `next.pageFrom() <= pageTo` (gleiche Seite, nach dem bestehenden
    `next.pageFrom() < pageFrom`-Guard): Merge nur bei
    `hasGap || captionAllowsContinuation`. **Repeat-Header allein reicht auf
    derselben Seite nicht** — die R6-Fixture wiederholt `Name Type Value`.
- **Fallstricke:**
  - `PdfTableMergerTest#absorbsPageNumberAndWrappedCellFragmentsBetweenFragments`
    merged die zweite und dritte Tabelle auf derselben Seite über die
    erkannte Seitennummer-Lücke `230`. Diese Lücke muss als `gap` zählen.
  - `doesNotMergeAcrossASkippedPage` (1 → 3) und
    `keepsDifferentTablesSeparate` (andere Caption) nicht aufweichen.
  - `resume`/`gaps.clear()`-Logik im Loop beachten; eine Lücke gilt nur
    zwischen tatsächlich gemergten Fragmenten.
- **Abnahme:** R6-Test grün; alle Tests in `PdfTableMergerTest`;
  `PdfDocumentParserTest#parsesMultiPageTableAsOneBlockAndOneTableChunk`;
  `PdfLayoutExtractorTest#mergesTableAcrossPageBreakAndRemovesRepeatedHeaderAndContinuedCaption`.

### R7 — Repeat-Header über alle führenden Kopfzeilen

- **Schwere/Ort:** 🟡, `PdfTableMerger.java:282-286` (Skip-Limit),
  `:324-328` (`rememberHeaders`).
- **Ursache:** `rememberHeaders` merkt nur die ersten `MAX_HEADER_ROWS = 3`
  Zeilen, und `append` überspringt höchstens 3. Eine vierte Kopfzeile bleibt
  als Datensatz in der Folgetabelle.
- **Sollverhalten:** Alle führenden Wiederholungskopfzeilen werden übersprungen;
  die Kopfzeile erscheint genau einmal, Datenzeilen bleiben erhalten.
- **Test:** `PdfLayoutContractRegressionTest#dropsARepeatedFourRowHeaderOnPageContinuation`.
- **Fix-Ansatz:** Beide Stellen müssen dieselbe Obergrenze verwenden.
  Entweder `MAX_HEADER_ROWS` auf die tatsächliche Kopfzeilenzahl anheben
  (Fixture: 4) und in `rememberHeaders` **und** `append` nutzen, oder
  `rememberHeaders` über alle Zeilen laufen lassen und in `append` alle
  führenden Zeilen mit `isRepeatedHeader(...)` überspringen, bis die erste
  Nicht-Header-Zeile kommt.
- **Fallstricke:** Nur das Skip-Limit zu erhöhen reicht nicht, solange
  `rememberHeaders` die vierte Zeile nicht kennt. Umgekehrt kann ein zu
  weiter `headerKeys`-Vorrat eine echte Datenzeile am Anfang der Folgetabelle
  schlucken; deshalb nur **führende** Treffer überspringen und beim ersten
  Nicht-Treffer stoppen.
- **Abnahme:** R7-Test grün; `PdfTableMergerTest#mergesFragmentsAcrossPagesAndRemovesRepeatedHeaderAndCaption`
  (Header genau einmal), `#dropsRepeatedHeaderThatWasClassifiedAsProse`,
  `PdfDocumentParserTest#parsesMultiPageTableAsOneBlockAndOneTableChunk`
  (`Parameter`-Zeile genau einmal).

### R9 — Zwei Bold-Headings nicht verschmelzen

- **Schwere/Ort:** 🟡, `PdfLayoutExtractor.java:1026-1066` (`headingEnd`,
  `couldBeWrapped`), Breite aus `Stats.maxWidth` (`:1336-1340`).
- **Ursache:** `couldBeWrapped` vergleicht mit der Seiten-Maximalbreite. Ein
  breites Heading (hier 280 von 300) gilt als umbrechend und schluckt das
  folgende kurze Bold-Heading (`Prerequisites`, Breite 90).
- **Sollverhalten:** Zwei direkt aufeinanderfolgende, gleich große Bold-Headings
  bleiben getrennt; ein echter Zeilenumbruch eines Headings wird weiterhin
  gemergt.
- **Test:** `PdfLayoutContractRegressionTest#keepsTwoAdjacentBoldHeadingsSeparate`.
- **Fix-Ansatz:** Zwei Änderungen kombinieren:
  1. Spaltenbreite statt Seiten-Maximalbreite: eine `columnWidth`-Statistik aus
     Body-Zeilen (bodyFontSize ± Toleranz, keine Tabellenzeilen) verwenden.
  2. Heading-Start-Heuristik in `headingEnd`: die Folgezeile nicht mergen, wenn
     sie wie ein eigenes Heading beginnt — kurz relativ zur Spaltenbreite
     (z. B. ≤ 45 %), genau 1 Wort, Großbuchstaben-Start, und die
     aktuelle Zeile endet nicht mit einem Fortsetzungssignal (Komma,
     Bindestrich, Konjunktion/Präposition).
- **Fallstricke:**
  - **Die Spaltenbreite allein löst den Test nicht.** In der Fixture sind die
    Body-Zeilen 300 breit, das erste Heading 280; 280 ≥ 45 % von 300 bleibt
    wahr. Die Heuristik ist der entscheidende Teil.
  - `PdfLayoutExtractorTest#mergesWrappedLargeBoldHeading` darf nicht brechen:
    dessen Folgezeile `Two Visual Lines` startet ebenfalls groß, hat aber drei
    Wörter. Deshalb Wortzahl/Breite kombinieren, nicht nur Großschreibung.
  - `HEADING_SIZE_TOLERANCE`, `TOC_LIKE` und die Gap-Grenze
    (`HEADING_MERGE_GAP_FACTOR`) unverändert lassen.
- **Abnahme:** R9-Test und `mergesWrappedLargeBoldHeading` grün; die
  IBM-Heading-Audits/Evals zeigen keine neue Verschmelzung. Keine Gold-Daten
  ändern.

### Optionale Befunde (kein roter Test)

| ID | Ort | Ein-Zeilen-Begründung |
|---|---|---|
| R8 | `PdfLayoutExtractor.java:663-686` | `getUnicode()` ist heute durch den Filter in `groupByBaseline` (`:344`) nie `null`; nur per Reflection auslösbar. Fix: `null`-Glyphen in `dominantFontSize`/`dominantStyle` überspringen. |
| R10 | `PdfDocumentParser.java:166-178` | Reine Performance/Klemm-Semantik, kein Korrektheitsvertrag und kein Test. Optional mutable Listen und Logging für Out-of-range-Seiten. |
| R11 | `PdfOutlineParser.java:190-202`, Muster `:70-71` | Regex-DoS braucht eine Zeit-Assertion, die in der Default-Suite flaky ist. Längen-Cap vor der Regex und possessives Muster sind ein eigener Security-Change. |
| R12 | `PdfOutlineParser.java:113-134` | Zyklus/Tiefe führt zu SOE/Hänger; als Default-Test ungeeignet. Iterativ mit `visited`-Set und Tiefencap, separat absichern. |
| R13 | `PdfLayoutExtractor.java:943-969` | Dokumentierte Limitierung der Zell-x-Approximation; nur Javadoc/Kommentar, kein Verhaltensfix nötig. |

### Definition of Done

- [x] `mvn -B -ntp -Dtest='PdfLayoutContractRegressionTest,PdfIbmExtractionRegressionTest' test`
      ist grün: **11/11**, 0 Skipped (IBM-Korpus vorhanden). Verifiziert am
      2026-11-01.
- [x] `mvn -B -ntp -Dtest='PdfDocumentParserTest,PdfTableMergerTest,PdfLayoutExtractorTest,PdfOutlineParserTest' test`
      ist grün: **58/58**.
- [x] `mvn -B -ntp test` ist grün: **1007 Tests, 0 Failures, 0 Errors,
      4 Skipped**, BUILD SUCCESS.
- [x] Optional: `mvn -Dtest=PdfFooterAuditTest -Dkb.audit.pdf=true test` ist
      grün (**1/1**, 77,3 s); das Audit deckt R1/R3 nicht ab.
- [x] Keine Test-Assertion abgeschwächt, gelöscht, geskippt oder mit
      `assumeTrue` entschärft; keine IBM-Anker entfernt.
- [x] Keine Änderung an unrelated Parsern, Chunkern, Store-, Web- oder
      MCP-Code.
- [x] Keine Commits, keine generierten Dateien, kein `target/`-Inhalt im Diff.
- [x] `target/surefire-reports/*.txt` bzw. `TEST-*.xml` auf Failures/Errors
      geprüft; nur erwartete opt-in-Skips.
- [x] Betriebshinweis dokumentiert (nicht Test): Parser-/Chunker-Änderungen
      brauchen `--kb.full-rescan=true`; `rebuild-index` nutzt gespeicherte
      Chunks und reicht nicht (AGENTS.md, `docs/SOURCES.md:486-487`).
- [x] **R2-Entscheidung** getroffen: strikte Parität, Fixtures erweitert.
- [x] **R1-Restfall** behoben: kurze Fußnoten ohne Satzende,
      `See page 5` / `See appendix 5` / `See clause 4` / `See rule 2` und
      führende Seitenzahl-Footer werden korrekt behandelt.

### Hinweise für den Fix-Agenten

- Die Regressionstests waren bis zur Behebung rot und sind seit dem
  2026-11-01 grün. Für Folgeänderungen: Tests nicht löschen, nicht
  `@Disabled`, nicht abschwächen.
- Die R4-Assertion ist strukturell und prüft zusätzlich den Glyph-Erhalt als
  Inhalts-Assertion (`string.2`, `petabytes1`).
- R2 ist strikt paritätisch: Fixtures, die den Vertrag testen, müssen nach der
  Footer-Entfernung ≥ 100 Nicht-Whitespace-Zeichen pro Seite behalten.
- Fehlt `data/ibm`, werden die R4-Tests per `assumeTrue` übersprungen. Das ist
  kein Grün und darf nicht durch Entfernen der Annahme „behoben“ werden.
- Nach R3/R4 kann sich die IBM-Extraktion leicht ändern. `PdfFooterAuditTest`
  und die Evals optional prüfen, aber keine Gold-/Eval-Daten ändern.
- Parser-/Chunker-Änderungen wirken erst nach einem Full-Rescan
  (`--kb.full-rescan=true`). `rebuild-index` allein genügt nicht.
- Alle Befehle aus dem Repo-Root ausführen; Eval-/Config-Pfade sind
  filesystem-relativ.

### Repo-Kommandos

```bash
# Gezielte Regressionstests
mvn -B -ntp -Dtest='PdfLayoutContractRegressionTest,PdfIbmExtractionRegressionTest' test

# Betroffene Bestandstests
mvn -B -ntp -Dtest='PdfDocumentParserTest,PdfTableMergerTest,PdfLayoutExtractorTest,PdfOutlineParserTest' test

# Volle Suite
mvn -B -ntp test

# Opt-in-Audit (kein Ersatz für die Regressionstests)
mvn -Dtest=PdfFooterAuditTest -Dkb.audit.pdf=true test
```

Ergebnisse stehen in `target/surefire-reports/` (`*.txt`, `TEST-*.xml`); dort
auch die Zahl der tatsächlich gelaufenen und übersprungenen Tests prüfen.

## Anhang A: Reproduktionen

Alle drei Fixtures wurden mit `PDDocument`/`PDPageContentStream` gebaut und über
`PdfDocumentParser(true)` bzw. `PdfLayoutExtractor` ausgeführt; die temporäre
Testklasse wurde nach dem Lauf entfernt.

**R2 — kurze Seite**

```java
for (int i = 1; i <= 2; i++) {
    PDPage page = new PDPage(PDRectangle.A4);
    document.addPage(page);
    try (PDPageContentStream c = new PDPageContentStream(document, page)) {
        c.beginText();
        c.setFont(font, 12f);
        c.newLineAtOffset(50, 800);
        c.showText("Page " + i);
        c.endText();
    }
}
```

**R1 — Fußnote auf gemeinsamer Baseline**

```java
write(content, font, "Body paragraph on page " + (i + 1) + " ...", 50, 700);
write(content, font, notes[i], 50, 40);   // pro Seite anderer Text
```

**R4 — Superscript**

```java
showText("The DBCS");                 // 12 pt, y = 700
showText("1");                        //  7 pt, y = 704
showText(" parameter controls ...");  // 12 pt, y = 700
```

## Änderungsprotokoll

| Datum | Änderung |
|---|---|
| 2026-10-31 | Review R1–R13, Korpus-Scan, Regressionstests (rot), Umsetzungsplan. |
| 2026-11-01 | Fixes umgesetzt und verifiziert: 11/11 Regressionstests, 58/58 Bestandstests, 1007 Tests ohne Failures (4 opt-in Skips), Audit 1/1. R2 strikt paritätisch, R1 inkl. kurzer Fußnoten, generischer Referenznomen und führender Seitenzahl-Footer behoben; R4-6-pt-Labels dokumentiert. |

## Übergabehinweis

Für den nächsten Agenten: offener Fachpunkt ist nur noch der R4-Restfall bei
6-pt-Fußnotenlabels ([Offene Punkte](#offene-punkte)); R2 ist strikt
paritätisch umgesetzt, die R1-Restfälle sind behoben. Keine Test-Assertions
abschwächen, keine Commits.

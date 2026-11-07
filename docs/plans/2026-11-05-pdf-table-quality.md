---
status: active
updated: 2026-11-05
supersedes: []
---

# PDF-Tabellenqualität

Ziel: Tabellen aus textbasierten PDFs sollen im Reader als echte HTML-Tabellen
mit korrekten Spalten erscheinen, statt als `<pre>`-Block oder als Prosa. Die
Verbesserung wird am realen IBM-Korpus gemessen, nicht an Einzelbeispielen.

## Ausgangslage (2026-11-05, Worktree `pdf-table-quality`)

Opt-in-Audit: `mvn -B -ntp -Dtest=PdfTableQualityAuditTest -Dkb.audit.table=true test`
schreibt `target/table-audit/report.tsv` und `summary.md`.

| Metrik | Wert |
|---|---:|
| PDFs / Seiten | 24 / 16 960 |
| als `TABLE` klassifizierte Blöcke | 2 852 |
| davon HTML-Tabelle | 1 340 (47 %) |
| davon `<pre>`-Fallback | 1 512 (53 %) |
| verpasste Zweispalten-Tabellen (Läufe) | 507 |
| ausgeschlossene Index-/TOC-Läufe | 78 |

Fallback-Ursachen: 1 360 Blöcke mit nur 1–2 Zeilen (Renderer verlangt ≥ 3),
144 Blöcke mit ≥ 3 Zeilen ohne erkannten Header (erste Zelle numerisch, `//`,
leer oder ohne Buchstaben), 8 sonstige.

## Defektklassen (belegt am Korpus)

1. **Renderer-Mindestgröße:** `ChunkBodyRenderer.pdfTable` verlangt ≥ 3 Zeilen;
   Header + eine Datenzeile ist eine gültige Tabelle.
2. **Header-Heuristik:** `looksLikeHeader` verlangt einen Buchstaben in Zelle 1.
   `//`, numerische IDs oder eine leere erste Spalte sind legitime Header.
3. **Zweispalten-Tabellen sind unsichtbar:** `PdfLayoutExtractor.isTableRow`
   verlangt ≥ 3 Zellen. 507 Läufe (Parameter, Codes, Bereiche, Hex-Werte)
   landen als Prosa im Reader.
4. **Leere Zellen gehen verloren:** `cells()` verwirft leere Zellen; spätere
   Spalten rutschen unter den falschen Header (`EMPTY_CELL_SHIFT`).
5. **Umbrochene Zellen beenden die Tabelle:** eine einspaltige Fortsetzung
   (`VARCHAR(12` / `8)`) wird nicht als Tabellenzeile erkannt; der Block endet
   zu früh, die Fortsetzung wird Prosa.
6. **Trennlinien werden zu Datenzeilen** (`-----  -----  -----`).
7. **Falsch positive Gitter:** Zeichencharts, EBCDIC-Tabellen und
   Bildschirmmasken werden als 15–25-spaltige „Tabellen“ erkannt.
8. **Nicht-IBM-Tabellen verlieren ihre Struktur,** weil der Chunker sie in
   PROSE-Chunks mergt und `renderProse` keine PDF-Spalten erkennt.

## Lösungsansatz

Die Phasen sind einzeln testbar; jede Phase beginnt mit einem roten Unit-Test.

### P1 — Renderer härten (kein Parser-Eingriff)

- Mindestzeilen: `mode >= 3` erlaubt 2 Zeilen, `mode == 2` verlangt ≥ 3 Zeilen.
- Header optional: `TableBlock` trägt `header`; ohne Header rendert der Reader
  `<tbody>` ohne `<thead>` statt eine Datenzeile fälschlich zu bolden.
- Header-Signale: Buchstaben in beliebigen Zellen, Trennlinie direkt darunter,
  keine Mehrheit rein numerischer Zellen.
- Trennlinien-Zeilen verwerfen; Zellen mit Überlänge oder Gitter-Muster
  (≥ 10 Spalten und ≥ 60 % Ein-Zeichen-Zellen) nicht als Datentabelle rendern.
- Tests: `ChunkBodyRendererTest` (2-Zeilen, headerlos, `//`-Header,
  Trennlinie, Gitter, leere Zelle).

### P2 — Zweispalten-Tabellen erkennen (Parser)

- `PdfLine` trägt exakte Zellgrenzen aus den Glyph-Gaps (`startX`, `endX`,
  Text). `cells()` nutzt sie, statt x aus dem Zeichenoffset zu schätzen.
- Neuer Lauf-Detektor für genau zwei Zellen: ≥ 3 Zeilen, beide Spaltenkanten
  über den Lauf stabil, kein Prosa-/TOC-Muster (Dot-Leader, Seitenzahlenspalte,
  satzartige linke Zelle).
- `isTableRow` bleibt für die Footer-Schutzlogik bei ≥ 3 Zellen; der neue
  Detektor läuft davor und liefert `TABLE`.
- Tests: synthetische PDFs (Parameter-/Hex-/Code-Tabelle, TOC-Abgrenzung,
  Prosa-Abgrenzung) plus reale Seiten aus CICS/DB2.

### P3 — Struktur bis zur Präsentation tragen (leere Zellen, Umbrüche)

- Zellstruktur (`List<List<String>>`) reist von `PdfBlock` über
  `NormBlock.Table` und `ChunkDraft` zur Präsentation; der Retrieval-Text
  bleibt unverändert.
- Fortsetzungszeilen mit einer Zelle werden über die exakte x-Position der
  vorherigen Zelle zugeordnet und angehängt.
- Leere Zellen bleiben als leere `<td>` erhalten; Spaltenzahlen bleiben stabil.
- Fallback für alte Zeilen ohne Struktur: bisherige Text-Heuristik.

### P4 — Restfehler und Abdeckung

- Falsch positive Gitter aus `TABLE` herausnehmen oder als `<pre>` belassen.
- Nicht-IBM-PDF-Tabellen: entweder standalone lassen oder in `renderProse`
  einen eng begrenzten PDF-Spaltenblock erkennen.
- Erneuter Vollkorpus-Audit; Zielwerte unten.

## Messung und Exit-Kriterien

Der Audit wird nach jeder Phase erneut gefahren; die Zahlen kommen in die
Iterationstabelle. Vergleich nur auf demselben Korpus.

| Kriterium | Ziel |
|---|---|
| HTML-Tabellenquote echter Tabellen | ≥ 90 % (heute 47 %) |
| Verpasste Zweispalten-Läufe | ≤ 150 (heute 507) |
| `EMPTY_CELL_SHIFT` / `UNEVEN_ROWS` | 0 bei erkannten Tabellen |
| Falsch positive Gitter als Datentabelle | 0 |
| Unit-Tests | `mvn -B -ntp test` grün |
| Regressionen | keine neuen Fallbacks bei bisherigen HTML-Tabellen |

## Ergebnis (2026-11-06)

Alle Exit-Kriterien sind auf dem IBM-Korpus erfüllt:

| Kriterium | Ziel | Ergebnis |
|---|---|---|
| HTML-Tabellenquote | ≥ 90 % | **3 895 / 3 904 = 99,8 %** |
| `<pre>`-Fallback | ≤ 10 % | **9** (Zeichenraster/EBCDIC) |
| Verpasste Zweispalten-Läufe | ≤ 150 | **82** |
| `EMPTY_CELL_SHIFT` / `UNEVEN_ROWS` | 0 | **0 / 0** |
| Falsch positive Gitter als Datentabelle | 0 | **0** (Gitter- und Bullet-Guards) |
| Unit-Tests | grün | **1 404 Tests, 0 Fehler** |

Umgesetzt:

- **Renderer:** 2-Zeilen-Tabellen mit ≥ 3 Spalten, headerlose Tabellen,
  `//`/numerische Header, Trennlinien, Gitter- und Überlängen-Guards.
- **Extraktion:** exakte Zellkanten aus Glyph-Gaps (`PdfCell`); Zweispalten-
  Erkennung mit Spaltenkanten, losem Zeilenabstand, Footer-/Index-/Prosa- und
  Bullet-Abgrenzung; Symboltabellen mit verschiedenen Markern.
- **Serialisierung:** `TABLE`-Blöcke werden als kanonisches Markdown mit
  expliziten leeren Zellen erzeugt. Der Renderer erkennt eine leere Kopfzeile
  als „headerlos“. Dadurch bleiben Spalten stabil und der `<pre>`-Fallback
  entfällt für neue Scans.
- **Mehrseitig:** `PdfTableMerger` parst Markdown-Zeilen, normalisiert
  Spaltenzahlen über Fragmentgrenzen und klebt keine mehrzeiligen
  Nicht-Tabellen-Blöcke in die letzte Zelle.
- **Umbrüche:** kurze Fortsetzungszellen (`xs:nonNegativeInteg` / `er`) werden
  wieder zu einer Zelle zusammengeführt.

**Re-Ingest:** Parser- und Präsentationsänderung, daher
`--kb.full-rescan=true` (nicht `rebuild-index`). Dev-Lauf am 2026-11-06:
38 100 Chunks, 207 Dokumente, `doctor` exit 0 (`embedding: ready`,
Coverage 1.0, keine verwaisten Embeddings). Produktion/Deployment offen.

## Iterationen

| Datum | Phase | Ergebnis | HTML | Fallback | 2-col verpasst |
|---|---|---|---|---:|---:|---:|
| 2026-11-05 | P0 Audit | Ausgangslage | 1 340 | 1 512 | 507 |
| 2026-11-05 | P1 | Renderer-Guards | 2 757 | 95 | 507 |
| 2026-11-06 | P2 | Zweispalten-Erkennung | 3 326 | 129 | 283 |
| 2026-11-06 | P3 | Markdown-Zellen + Merge-Härtung | 3 904 | 0 | 82 |
| 2026-11-07 | P4 | Markdown-Gitter-Guard | 3 895 | 9 | 82 |

Die 2-col-Zahl ab P3 nutzt die geschärfte Index-/TOC-Abgrenzung; P0–P2 wurden
mit der älteren Zählung gemessen. Die HTML-/Fallback-Zahlen sind über alle
Phasen mit demselben Renderer-Audit gemessen.

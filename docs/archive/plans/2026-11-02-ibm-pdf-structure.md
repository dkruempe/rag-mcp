---
status: archived
updated: 2026-11-02
supersedes: []
---

# IBM-PDF: Struktur in Suchtreffern und Leser

**Stand:** 2026-11-02
**Status:** Umgesetzt; Schema unverändert (nutzt `chunk.presentation`).
**Ziel:** Dieselbe Strukturerhaltung wie bei Spring-AsciiDoc für IBM-PDFs:
Code-Einrückung, Tabellenspalten, Listen und Absätze in Suchtreffern und im Reader.
Der vorhandene seitenweise PDF-Viewer bleibt für Original, Grafiken und Vektoren
zuständig.

## Entscheidung

PDF-Chunks haben keine Quellzeilen, aber ihr `kind` und Text tragen die extrahierte
Struktur. `ChunkBodyRenderer` rendert daraus beim Ingest ein sicheres HTML-Fragment:

- `CODE` → `<pre>` mit exakter Einrückung,
- `TABLE` → Markdown-Tabelle oder konservativer PDF-Spalten-Heuristik, sonst `<pre>`,
- `LIST` → echte `<ul>`,
- `PROSE` → Absätze, eingebettete Tabellen, Listen und eingerückte Codeblöcke.

`PdfChunkPresentationRenderer` ist der Ingest-Einstieg; `DocumentIngestProcessor`
schreibt das Ergebnis in `chunk.presentation`. Suche und Reader nutzen bereits die
vorhandene Präsentationsspalte. Alte Zeilen bleiben `NULL` und fallen auf den
bisherigen Reader/Snippet-Pfad zurück.

## Abgrenzung

- Keine neue PDF-Bilder-Extraktion. Grafiken bleiben über
  `/document/{id}/pdf/view?page=N` und `/document/{id}/pdf/page/N/image` sichtbar.
- Keine Änderung an Chunk-Text, Chunk-Hash, Embeddings oder Lucene-Analyse.
- Kein Schema-Upgrade: `chunk.presentation` existiert seit Schema v5.

## Betrieb

Die Präsentation entsteht beim Parsen. Für bestehende PDF-Dokumente ist einmalig
`--kb.full-rescan=true` nötig; `rebuild-index` allein reicht nicht.

## Verifikation

- `mvn -B -ntp test`: **1209 Tests, 0 Fehler, 16 übersprungen**.
- Neue Tests: `ChunkBodyRendererTest`, `PdfChunkPresentationRendererTest`, ein
  PDF-Ingest-Test in `DocumentIngestProcessorTest`; bestehende Reader-/Suche-Tests
  bleiben grün.
- `scripts/check-docs.sh`: siehe Dokumentations-Hub.

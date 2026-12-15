# 07 — PDF-Persistenz und Outline (W4-4)

## Schema v11

| Objekt | Definition |
|---|---|
| `document.page_count INT` | physische Seitenzahl, nullable für Altbestand/Nicht-PDF |
| `document_outline` | `doc_id`, `ordinal`, `level`, `title VARCHAR(512)`, `page INT`, PK `(doc_id, ordinal)` |

`CURRENT_SCHEMA_VERSION=11`; Migration 11 ist additiv und idempotent (Spalten-/Tabellen-
Check). Das Rollback-Konzept ist das übliche: Migrationen sind vorwärts-only; ein
Downgrade braucht ein Backup-Restore (dokumentiert in `UPGRADING.md`). Die neue Tabelle
und Spalte sind rein additiv, ein älterer Lesecode ignoriert sie.

## Ingest

`DocumentIngestProcessor` liest für PDFs zusätzlich Seitenzahl und aufgelöste Bookmarks
(`PdfOutlineParser.readEntries`) und hängt `DocumentPageInfo` an `ChangedDocument`.
`DocumentIngestWriter` ruft `documents.updatePageInfo(docId, pageCount, outline)` in
derselben Transaktion auf. Ein kaputtes PDF oder eine unauflösbare Destination führt zu
`null`/leerer Outline, nie zu einem Ingest-Fehler.

## API und UI

- `GET /api/documents/{id}/pdf`: `pageCount` bevorzugt den gespeicherten Wert, dann den
  Live-Parse, dann den maximalen Chunk-Seitenbereich.
- `GET /api/documents/{id}/pdf/outline`: Live-Parse, solange der Raw-Blob da ist; fehlt
  `raw/` (partieller Restore), liefert der persistierte Outline weiter Navigation.
- Der React-PDF-Reader nutzt diese Endpunkte bereits; die Persistenz ist für ihn
  transparent (kein neuer Vertrag, kein Layout-Umbau).

## Tests

| Test | Inhalt |
|---|---|
| `DatabaseBootstrapTest.migratesV10ToV11…` | Downgrade auf v10, Re-Bootstrap, Spalte/Tabelle, Insert |
| `DocumentIngestProcessorTest.pdfIngestCarriesThePageCount…` | echte 2-Seiten-PDF mit Bookmark → `pageCount=2`, 1 Entry auf Seite 1 |
| `…aBrokenOutlineStillPersistsThePageCount` | unauflösbare Destination → Outline leer, Seitenzahl bleibt |
| `DocumentIngestWriterTest.persistsPageCountAndOutline…` | Writer ruft `updatePageInfo` mit den Werten |
| `JdbcDocumentRepositoryTest.persistsAndReadsPageCountAndOutline` | DB-Roundtrip, Ersetzen statt Anhängen |
| `DocumentApiControllerTest` | Persistierter Fallback für Outline/Seitenzahl, Altbestand leer |

## Rescan-Runbook (nicht produktiv ausgeführt)

Der vollständige Rescan ist ein Parser-/Metadaten-Change und braucht
`--kb.full-rescan=true`, nicht `rebuild-index`. Runbook in `docs/PDF-QUALITY.md`
(Abschnitt „Persisted page count and outline“): Backup, isolierte Kopie, Full-Rescan,
Coverage-Checks (`page_count IS NULL` nur für Nicht-PDF, Outline-Zeilen je PDF-Produkt),
Eval-Baseline, erst dann Produktion im Wartungsfenster.

**Nicht ausgeführt:** Ein vollständiger Rescan über 11.700 Raw-Dateien/24 PDFs im
Produktivbestand. `./data` wurde nicht geöffnet; die Audit-Kopie enthält kein `raw/`.
Der Code ist implementiert und auf isolierten Test-PDFs bewiesen, die
Produktionsdaten-Migration bleibt ein freizugebender Wartungslauf.

## Status: **PARTIAL** — Code/Migration/Tests PASS; produktiver Rescan bewusst offen.

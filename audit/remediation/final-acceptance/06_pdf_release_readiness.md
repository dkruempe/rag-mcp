# 06 — PDF-Produktivübernahme und Rescan-Readiness

## 1. Verifizierter Datenstand

| Prüfung | Ergebnis |
|---|---|
| Audit-Kopie `schema_version` | **11** |
| `document.page_count` vorhanden | ja |
| `document_outline` vorhanden | ja, PK `(doc_id, ordinal)` |
| Dokumente gesamt | 6.243 |
| PDF-Dokumente (`mime` enthält `pdf`) | 32 |
| davon `page_count` gesetzt | **0** |
| davon `page_count` NULL | **32** |
| `document_outline`-Zeilen | **0** |
| Produktiver Rescan | **nicht ausgeführt** |

Damit ist die Migration angekommen, der **Altbestand aber noch nicht mit Seitenzahlen und
Bookmarks befüllt**. Das ist kein Codefehler: `--kb.full-rescan=true` ist für Parser-/
Metadatenänderungen erforderlich; `rebuild-index` re-parst nicht. Die Audit-Kopie enthält
außerdem kein `raw/`, sodass ein echter PDF-Rescan dort nicht möglich wäre.

## 2. Implementierung und Tests

### Schema und Ingest

- `DatabaseBootstrap.CURRENT_SCHEMA_VERSION = 11`; Migration v10→v11 ist additiv und
  idempotent.
- `DatabaseBootstrapTest.migratesV10ToV11WithPageCountAndOutlineTable` prüft Spalte,
  Tabelle und Insert nach einem simulierten Downgrade.
- `DocumentIngestProcessor` liest für PDFs Seitenzahl und aufgelöste Bookmarks
  (`PdfOutlineParser.readEntries`). Kaputte PDFs/Outline-Ziele werden zu `null`/leerer
  Outline, nicht zu einem Ingest-Abbruch.
- `DocumentIngestWriter` ruft `updatePageInfo(docId, pageCount, outline)` in derselben
  Transaktion auf; `JdbcDocumentRepository` ersetzt die Outline statt sie anzuhängen.

### API

- `GET /api/documents/{id}/pdf` bevorzugt die persistierte `page_count`, dann Live-Parse,
  dann den maximalen Chunk-Seitenbereich.
- `GET /api/documents/{id}/pdf/outline` bevorzugt jetzt **immer** die persistierten Werte,
  sobald `page_count` oder eine nichtleere Outline vorhanden ist. Das verhindert, dass ein
  1.000-Seiten-PDF beim Öffnen des Readers erneut geparst wird.
- Nur Altbestände mit `pageCount=null` und leerer Outline fallen auf Live-Parse zurück;
  bei fehlendem/unlesbarem Raw-Bestand bleibt der persistierte Stand verfügbar.
- Ein PDF ohne Bookmarks liefert `available=true`, `pageCount`, `entries=[]`, nicht
  fälschlich „nicht verfügbar“.
- Ein kaputtes PDF ohne persistierten Stand liefert `available=false`.

### Tests in dieser Runde

| Test | Inhalt |
|---|---|
| `DatabaseBootstrapTest.migratesV10ToV11…` | Schema-Migration |
| `DocumentIngestProcessorTest.pdfIngestCarriesThePageCountAndTheResolvedOutline` | Neue PDF: 2 Seiten, 1 Bookmark Seite 1 |
| `…aBrokenOutlineStillPersistsThePageCount` | Unauflösbares Ziel: Outline leer, Seitenzahl bleibt |
| `DocumentIngestWriterTest.persistsPageCountAndOutline…` | Writer-Transaktion |
| `JdbcDocumentRepositoryTest.persistsAndReadsPageCountAndOutline` | DB-Roundtrip/Ersetzen |
| `DocumentApiControllerTest` (4 neue Fälle) | Persistiert bevorzugt, leere Outline, Altbestand-Live-Fallback, kaputtes PDF |
| `PdfOutlineParserTest`, `PdfPageServiceTest`, `PdfDocumentParserTest` | Outline-/Seiten-Parsing, vorhandene Parser-Suite |

UI: `DocumentPage` und `PdfViewerPage` nutzen `/api/documents/{id}/pdf/outline`; leere
Bookmarks werden erklärt, die Seitensteuerung bleibt verfügbar. Die UI wurde im
Playwright-Lauf (siehe `08`) ohne Konsolenfehler geladen.

## 3. Reproduzierbarer Rescan-Plan

### Voraussetzungen

1. **Freigabe** für einen Wartungslauf; keine Ausführung in dieser Runde.
2. **Vollbackup** mit Manifest und `verify-backup`:
   ```bash
   KB_HOME=./data scripts/kb-backup.sh
   KB_HOME=./data KB_BACKUP_ROOT=/home/dominik/kb-backups \
     java -jar target/kb.jar --kb.mode=doctor
   ```
   Das in der Vorrunde geprüfte Bundle lag extern (`/home/dominik/kb-backups`,
   ca. 2,1 GB, `format=kb-full-backup/v1`, 6.243 Dokumente, 11.700 Raw-Dateien).
3. **Serve stoppen.** Es gilt „one process per KB_HOME“; Full-Rescan nie parallel zu
   `serve`, Batch, Eval oder Retention starten.
4. **Isolierte Kopie** der Home ohne Schreibzugriff auf `./data`; dort zuerst
   `--kb.full-rescan=true` üben und die Nachkontrollen fahren.
5. Embedding-/Index-Grenzen einhalten: `--kb.embedding.threads=2
   --kb.embedding.batch-size=8`; keinen harten Timeout um Batch/Rebuild legen.

### Lauf

```bash
# Auf der isolierten Kopie, nicht auf ./data
KB_HOME=/pfad/zur/kopie java -jar target/kb.jar \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

KB_HOME=/pfad/zur/kopie java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=/pfad/zur/kopie java -jar target/kb.jar --kb.mode=doctor
```

Erwartete Änderungen:

- Derby: `document.page_count` wird für PDFs gesetzt; `document_outline` erhält die
  Bookmarks; `rev`/`updated_at` der neu geschriebenen Dokumente ändern sich.
- Lucene: neue Generation; Chunks können sich durch Parser-/Präsentationsänderungen
  ändern. Der Full-Rescan ist kein reiner `rebuild-index`.
- `raw/` bleibt content-addressed; keine neuen Rohformate.
- Speicherbedarf: Audit-Kopie ca. 1,3 GB Derby + ca. 0,5 GB Lucene; das verifizierte
  Vollbackup ist ca. 2,1 GB groß. Während des Rescans kommen temporärer Index-/
  Queue-Speicher und Modell-RAM hinzu; auf dem getesteten Host stehen ca. 9 GB RAM
  zur Verfügung. Laufzeit und Speicher sind **nicht** aus dieser Runde belegbar; ein
  konservatives Wartungsfenster und Monitoring sind Pflicht. Keine erfundene
  Minutenangabe.

Mögliche Fehlerbilder und Erwartung:

| Fehlerbild | Erwartetes Verhalten |
|---|---|
| Kaputte/verschlüsselte PDF | Dokument wird als fehlerhaft/skipped gemeldet; `pageInfo=null`; kein Teil-Commit |
| Outline mit unauflösbarem Ziel | Seitenzahl bleibt, Outline-Eintrag wird verworfen |
| Riesige/zyklische Outline | Parser limits greifen, Ingest bleibt erfolgreich |
| ONNX/Embedding-Absturz | Prozess endet; `rebuild-index` (Embedding-Cache) + `doctor`; kein SIGKILL-Timeout |
| Platte voll / Rechtefehler | Batch bricht ab; Backup-Restore und Neustart im Wartungsfenster |
| Restore ohne `raw/` | Persistierte Outline/PageCount bleibt lesbar; PDF-Bytes liefern 404 |

### Nachkontrollen

```sql
-- In der isolierten Kopie:
SELECT COUNT(*) FROM document WHERE lower(mime) LIKE '%pdf%' AND page_count IS NULL;
SELECT COUNT(*) FROM document_outline;
SELECT COUNT(DISTINCT doc_id) FROM document_outline;
```

Erwartung: `page_count IS NULL` nur für Nicht-PDFs bzw. bewusst unlesbare PDFs; jede
PDF mit Bookmarks hat Outline-Zeilen; die Outline-Seiten liegen im
`1..page_count`-Bereich. Danach:

- `status`/`doctor` READY, Fingerprint notieren.
- Eval-Baseline (IBM scoped/unscoped, Spring) auf der Kopie; keine Freigabe bei
  unbeabsichtigter Retrieval-Regression.
- Reader/PDF-Viewer an einem alten und einem neuen PDF prüfen (Outline, leere Outline,
  Seitenwechsel, kaputtes PDF).

### Abbruch und Rollback

- **Abbruch:** Prozess kontrolliert beenden, Home-Lock prüfen, Logs
  (`$KB_HOME/logs/kb.log`, `hs_err_pid*.log`) sichern.
- **Rollback:** Produktiv-Home aus dem verifizierten Backup restaurieren
  (`--kb.mode=restore`), danach `--kb.mode=rebuild-index`. Lucene ist derived und wird
  nicht aus dem Backup zurückgespielt. Raw-Blobs müssen im Bundle enthalten sein
  (`raw/`); ein Restore ohne `raw/` lässt PDF-Endpunkte 404 liefern.
- Kein Downgrade der Schema-Version; die Migration ist vorwärts-only.

## 4. Status

- **Code/Migration/API/Tests: PASS.**
- **Produktiver Rescan: BLOCKED / nicht Teil dieser Runde.** Ohne Full-Rescan bleiben
  die 32 PDF-Dokumente im Altbestand ohne persistierte Seitenzahl/Outline; der
  API-Fallback funktioniert, aber die Persistenz ist für sie noch nicht aktiv.

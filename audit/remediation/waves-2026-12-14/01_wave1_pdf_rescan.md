# Wave 1 — PDF Full-Rescan (isoliert)

**Datum:** 2026-12-14 (UTC 2026-12-14T22:07Z–22:12Z)
**Home:** `/tmp/opencode/wave-pdf` → `/home/dominik/kb-wave-pdf` (isolierte Kopie; `./data` unberührt)
**Jar:** zuerst `target/kb.jar` mit Batch-Metadata-Fix (`28481c98…`), danach neu gebaut mit den opt-in Wave-3-Schaltern (Default unverändert, `7c477eba…`)
**Ergebnis: PARTIAL** — Ziel-Metadaten vollständig befüllt, aber **unerwartete Retrieval-Regression > 0,01 Recall**; Produktiv-Rescan **NEIN** (Stopp-Regel).

> **Wichtiger Blocker/Code-Fix:** Der erste Rescan-Versuch scheiterte mit
> `Table/View 'BATCH_JOB_INSTANCE_SEQ' does not exist`. Ursache: Die Legacy-Erkennung
> in `BatchRepositoryConfiguration` prüfte `JOB_SEQ` statt `BATCH_JOB_SEQ`; die
> Audit-/Bestandsdatenbank hat die Legacy-Tabelle `BATCH_JOB_SEQ`. Minimal behoben
> (`hasIncrementer(dataSource, "BATCH_JOB_SEQ")`), Regressionstest
> `BatchRepositoryConfigurationTest` (frisch + Legacy-Derby) ergänzt; fokussierte Tests
> 2/2 grün, Jar neu gebaut. Danach lief der Rescan fehlerfrei.

---

## 1. Vorbereitung

- `doctor` vor dem Rescan: **Status READY**, `backup-current` (externes Backup
  `/home/dominik/kb-backups`, 1 Tag alt), keine Findings.
- PDF-Quellen zeigten teils auf `./data/ibm` bzw. `./documents`. Für vollständige
  Isolation wurden die Quellordner nach `/home/dominik/kb-wave-pdf/sources/` kopiert
  (46 Dateien, 115 MiB) und **nur in der Kopie-DB** die `source.base_uri` der sechs
  PDF-Quellen (`ibm-db2`, `ibm-cobol`, `ibm-cics`, `ibm-zos`, `ibm-hlasm`, `clean-code`)
  auf diese isolierten Pfade gesetzt.
- Keine nicht-PDF-Quelle wurde neu geladen/verändert (kept network/remote drift out).

## 2. Full-Rescan (6 PDF-Quellen, `fullRescan=true`)

Kommando je Quelle:

```bash
KB_HOME=/tmp/opencode/wave-pdf java -jar target/kb.jar \
  --kb.mode=batch --kb.source=<name> --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8
```

Alle sechs Läufe Exit 0, Job-Status `COMPLETED`:

| Quelle | Kandidaten | changed | failed/skipped | Chunks |
|---|---:|---:|---:|---:|
| ibm-db2 | 9 | 9 | 0/0 | 17.251 |
| ibm-cobol | 2 | 2 | 0/0 | 3.717 |
| ibm-cics | 8 | 8 | 0/0 | 7.875 |
| ibm-zos | 6 | 6 | 0/0 | 8.521 |
| ibm-hlasm | 4 | 4 | 0/0 | 3.600 |
| clean-code | 1 | 1 | 0/0 | 782 |

Danach:

- `rebuild-index`: Exit 0, **96.943 Chunks** (vorher 97.313 aktive Chunks; **−370**).
- `doctor` mit `KB_BACKUP_ROOT=/home/dominik/kb-backups`: Exit 0, **Status READY**,
  `embedding: ready`, `failed_documents: 0`, `orphaned_embeddings: 0`,
  `embedded_coverage: 96943/96943`, `documents: 6243`, `backup-current`.
- Neuer Fingerprint: `96943:6243:24751:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`
  (vorher `97313:6243:24178:a20a…ff464a`; Rev/Chunk-Zahl ändern sich durch den Rescan).
- Dauer (gemessen, kein Timeout): 6 Batches zusammen ca. 15 min (größte Quelle ibm-db2
  ingest 3m50s, index 26s; rebuild-index ca. 5m24s).

## 3. SQL-Nachkontrollen

| Prüfung | Ergebnis |
|---|---|
| PDF-Dokumente gesamt | 32 (30 ACTIVE, 2 DELETED) |
| ACTIVE-PDFs `page_count IS NULL` | **0** (alle 30 gesetzt) |
| ACTIVE-PDFs `page_count IS NOT NULL` | **30** |
| DELETED-PDFs `page_count IS NULL` | 2 (bewusst nicht neu ingestet; inaktiver Altbestand) |
| `document_outline`-Zeilen | **14.417** |
| Dokumente mit Outline | **30** (alle 30 aktiven PDFs; 0 aktive PDFs ohne Outline) |
| Outline-Seiten außerhalb `1..page_count` | **0** |
| Outline-Seiten `NULL` | **0** |
| Outline-Einträge mit leerem Titel | **0** |
| Outline-Orphans | 0 |
| Max. `page_count` | 2.286 (Outline-Maximum 2.284, innerhalb der Grenze) |
| Nicht-PDF ACTIVE `page_count IS NULL` | 5.995 (= 6.025 ACTIVE − 30 PDFs) |

Produktverteilung der ACTIVE-PDFs: cics 8, clean-code 1, cobol 2, db2-luw 9, db2-zos 1,
hlasm 4, zos 5 — jeweils 0 ohne `page_count`.

Damit sind die Metadaten-Exit-Kriterien erfüllt: Seitenzahl für alle lesbaren aktiven
PDFs gesetzt, Outline vorhanden/korrekt, keine ungültigen Seiten; die zwei gelöschten
PDF-Zeilen bleiben ohne Seitenzahl (nicht Teil des aktiven Bestands).

## 4. Retrieval vorher/nachher (gleiche Jar-Konfiguration, hybrid top-10)

**Vorher** auf der Kopie (`/tmp/opencode/wave-pdf`, Fingerprint `97313:6243:24178:a20a…`):

| Set | Recall@10 | MRR@10 |
|---|---:|---:|
| IBM 162 unscoped | 0,7901 | 0,6321 |
| IBM 162 scoped | 0,9691 | 0,8523 |
| Spring Boot 33 unscoped | 0,8788 | 0,6969 |

**Nachher** (Fingerprint `96943:6243:24751:a20a…`):

| Set | Recall@10 | MRR@10 | Delta R / M |
|---|---:|---:|---:|
| IBM 162 unscoped | 0,7901 | **0,6442** | 0,000 / **+0,012** |
| IBM 162 scoped | **0,9753** | **0,8614** | **+0,006 / +0,009** |
| **Spring Boot 33 unscoped** | **0,8182** | **0,6869** | **−0,061 / −0,010** |

**Stopp-Regel ausgelöst:** Die Spring-Boot-Regression überschreitet die Schwelle
> 0,01 Recall deutlich (2 von 33 Fragen verlieren den Top-10-Treffer:
`de-placeholders` Rang 4 → Miss, `de-devtools-restart` Rang 4 → Miss; zugleich
`spring-nl-profiles` Rang 3 → 1 und `kafka-template` Rang 1 → 2). Die IBM-Metriken sind
gleich oder besser, aber die globale Index-/Chunk-Änderung (370 Chunks weniger in den
PDFs, neuer Index/neue ANN-Graph-Generation) verändert offenbar auch produktfremde
Ränge. Die Ursache ist noch nicht endgültig isoliert; das ist ein echter, gemessener
Regressionsbefund, kein Rauschwert (identischer Fingerprint innerhalb der Vorher- bzw.
Nachher-Gruppe, deterministische Ein-Antwort-Evals).

## 5. Exit-Kriterien und Empfehlung

| Kriterium | Status |
|---|---|
| `page_count` für alle lesbaren aktiven PDFs gesetzt | **ERFÜLLT** (30/30; 2 DELETED bewusst NULL) |
| Outline korrekt oder bewusst leer | **ERFÜLLT** (14.417 Zeilen, 30/30, 0 ungültige Seiten) |
| Keine unerwartete Retrieval-Regression | **NICHT ERFÜLLT** — Spring Boot −0,061 Recall |
| Klare Empfehlung Produktiv-Rescan | **NEIN** |

**Empfehlung „Produktiv-Rescan freigeben? NEIN“** — zuerst die Spring-Boot-Regression
(Ursache: Chunk-Differenz/ANN-Index-Verschiebung durch Rescan bzw. Parser-Delta) klären
und einen erneuten isolierten Nachweis mit akzeptabler Regressionsgrenze führen; erst
dann einen Produktiv-Rescan im Wartungsfenster freigeben. Die Isolationskopie
`/tmp/opencode/wave-pdf` bleibt für eine weitere Analyse erhalten.

**Wave 1 abgeschlossen (PARTIAL, Regression gestoppt) — weiter zu Wave 3.**

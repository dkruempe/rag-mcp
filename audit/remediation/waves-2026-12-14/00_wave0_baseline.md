# Wave 0 — Vorbereitung & Baseline-Sicherung

**Datum:** 2026-12-14 (UTC 2026-12-14T21:39Z)
**Repository:** `/home/dominik/rag-mcp`, Branch `feat/gui-ux-overhaul`, HEAD `2b92c9ccff32d5fbd7d3144e73a493d80f04f12e`
**Jar:** `target/kb.jar`, Version `0.2.0`, SHA-256 `bd8856588f9c2635e22eaee279d93dacfa01bc95292d28444a828d7250f89d52`, Build-SHA `2b92c9c`
**Umgebung:** Java 21.0.12 (Zulu), 4 CPU-Kerne, 31 GiB RAM (ca. 10 GiB verfügbar), kein GPU, `/tmp` ist tmpfs (16 GiB, ca. 3,5 GiB frei).

**Ergebnis dieser Wave: PARTIAL** — alle fachlichen Exit-Kriterien sind erfüllt, aber die globale Sicherheitsregel Nr. 1 wurde durch einen unbeabsichtigten `--help`-Aufruf auf `./data` verletzt (siehe Abschnitt 6). Kein Commit, kein Push, keine Systemrechte-Änderung, kein Docker-Zugriff.

---

## 1. Git-Status (nur gelesen)

| Kennzahl | Wert |
|---|---:|
| Branch | `feat/gui-ux-overhaul` (Tracking `github/feat/gui-ux-overhaul`) |
| HEAD | `2b92c9ccff32d5fbd7d3144e73a493d80f04f12e` |
| Modifizierte, nachverfolgte Dateien | 96 |
| Untracked-Dateien/-Verzeichnisse | 41 |
| Gesamtzeilen `git status --porcelain` | 137 |

Der Arbeitsbaum enthält die uncommitteten Änderungen der laufenden Remediation (u. a. `ProductEvidence`, `RetentionService`, `DocumentOutline`, React-UI, Eval-Sets, neue Tests). Es wurde nichts verworfen, gestaged, committet oder gepusht. Vollständige Ausgabe: `/tmp/opencode/wave0-meta/git-status.txt`.

---

## 2. Audit-Kopie und externes Backup (verifiziert)

### Audit-Kopie `/home/dominik/kb-audit-home`

| Prüfung | Ergebnis |
|---|---|
| Größe | ca. 2,6 GiB (Derby ~1,3 GiB, Lucene ~497 MiB, Modelle ~856 MiB) |
| `raw/` | **leer** (0 Dateien) — wie im Abschlussbericht dokumentiert; Raw-Retention dort nicht beobachtbar |
| Schema | `schema_version` = **11** (Versionen 1..11 vorhanden) |
| Dokumente gesamt | 6.243 (ACTIVE 6.025, DELETED 218) |
| Quellen | 22 |
| Sektionen | 63.798 |
| Chunk-Zeilen in Derby | 98.640 (davon ACTIVE 97.313) |
| Embeddings | 243.861 |
| PDF-Dokumente (`LOWER(mime) LIKE '%pdf%'`) | **32** gesamt; davon 30 ACTIVE / 2 DELETED |
| PDFs mit `page_count IS NULL` | **32 von 32** (0 mit Seitenzahl; auch 30 aktive PDFs alle NULL) |
| `document_outline`-Zeilen | **0** (0 Dokumente) |
| `query_log`-Zeilen vor dieser Runde | 135.027 |
| Korpus-Fingerprint (status/eval) | `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a` |

PDF-Verteilung (alle Status): db2-luw 9, cics 8, zos 5, hlasm 4, cobol 2, junit 2, clean-code 1, db2-zos 1.

### Externes Backup `/home/dominik/kb-backups/kb-2026-12-13T212111Z`

| Prüfung | Ergebnis |
|---|---|
| `verify-backup` | **OK**, Exit 0 |
| Format | `kb-full-backup/v1`, App 0.2.0, Schema 10, dbProduct `derby` |
| Erstellt | 2026-12-13T21:21:36.973782854Z |
| Größe | ca. 2,1 GiB (DB ~1,3 GiB, raw ~860 MiB) |
| Manifest-Counts | 6.243 Dokumente, 98.640 Chunks, 63.798 Sektionen, 243.861 Embeddings, 22 Quellen |
| Raw | 11.700 Dateien im Bundle (Manifest `rawFiles`, `rawDigest`); 11.700 Dateien unter `raw/` vorhanden |

Verifikationskommando:

```bash
KB_HOME=/tmp/opencode/wave0-meta java -jar target/kb.jar \
  --kb.mode=verify-backup \
  --kb.restore-from=/home/dominik/kb-backups/kb-2026-12-13T212111Z
# verify-backup: format=kb-full-backup/v1 version=0.2.0 schema=10 database=derby documents=6243 rawFiles=11700
# verify-backup: OK
```

---

## 3. Isolierte Homes

### `/tmp/opencode/wave-retention/`

| Eigenschaft | Wert |
|---|---|
| Pfad | `/tmp/opencode/wave-retention` (echtes Verzeichnis auf tmpfs) |
| Initialisierung | `KB_HOME=/tmp/opencode/wave-retention java -jar target/kb.jar --kb.mode=status` |
| Zustand | frisches Home, Schema 11 (v1..v11), `Status: READY` |
| Inhalt | leere `raw/`, `backup/`, `import/`, `repos/`, `logs/`, `lucene/`; keine Dokumente, keine Query-Log-Zeilen |

Die kontrollierten alten/neuen Daten und das Backup-Manifest werden in Wave 2 in dieses Home eingespielt. `./data` bleibt für Wave 2 unberührt.

### `/tmp/opencode/wave-pdf/`

**Hinweis zur Ablage:** `/tmp` ist ein 16-GiB-tmpfs mit nur ca. 3,5 GiB frei; eine vollständige PDF-Home benötigt ca. 2,6 GiB plus Rescan-/Lucene-Puffer. Deshalb liegt das echte Verzeichnis auf dem ext4-Dateisystem unter `/home/dominik/kb-wave-pdf` und `/tmp/opencode/wave-pdf` ist ein Symlink darauf (der geforderte Pfad funktioniert vollständig, die Daten sind isoliert und nicht im Repo/`./data`).

| Eigenschaft | Wert |
|---|---|
| Pfad | `/tmp/opencode/wave-pdf` → `/home/dominik/kb-wave-pdf` |
| Derby/Lucene | Kopie aus `/home/dominik/kb-audit-home` (nach den Baseline-Evals) |
| Rohdaten | `raw/` aus dem verifizierten Backup kopiert: **11.700 Dateien**, 860 MiB |
| Raw-Pfad-Abdeckung | 6.095 referenzierte `document.raw_path`-Werte, **0 fehlend** in `raw/` |
| Modelle | `models` als Symlink auf `/home/dominik/kb-audit-home/models` (nur gelesen; spart ~856 MiB) |
| `status` | **READY**, Fingerprint `97313:6243:24178:a20a203e…ff464a`, 6.243 Dokumente / 97.313 Chunks, `derby: up`, `orphaned_embeddings: 0` |
| Größe | ca. 2,6 GiB (ohne Modell-Duplikat) |

Damit ist die Voraussetzung für Wave 1 („`raw/` muss vorhanden sein“) nachweislich erfüllt.

---

## 4. Baseline-Evals (auf der Audit-Kopie, unverändert)

Alle Läufe: Modus `hybrid`, `top-k=10`, identischer Fingerprint
`97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`.
Skript: `/tmp/opencode/wave0-meta/run-baseline.sh`; Reports unter `/tmp/opencode/wave0-meta/baseline/<name>/eval-report.{json,md}`.

| Set | Befehl (Auszug) | Fragen (gültig) | Recall@10 | MRR@10 | p95 | Bekannter Wert | Abweichung |
|---|---|---:|---:|---:|---:|---|---|
| IBM 162 unscoped | `questions-ibm.yaml --kb.eval.ignore-product=true` | 162 (162) | **0,7901** | **0,6321** | 238 ms | 0,790 / 0,632 | 0,000 / 0,000 |
| IBM 162 scoped | `questions-ibm.yaml` | 162 (162) | **0,9691** | **0,8523** | 132 ms | 0,969 / 0,852 | 0,000 / 0,000 |
| Holdout 240 unscoped | `holdout/questions-holdout.yaml --kb.eval.ignore-product=true` | 240 (240) | **0,7583** | **0,6029** | 143 ms | 0,758 / 0,603 | 0,000 / 0,000 |
| Spring Boot 33 unscoped | `questions.yaml --kb.eval.ignore-product=true` | 33 (33) | **0,8788** | **0,6969** | 143 ms | 0,879 / 0,697 | 0,000 / 0,000 |

Alle vier Läufe endeten mit Exit 0, 0 ungültigen Fragen, identischem Fingerprint und ohne Abweichung von den bekannten Werten. Die p95-Werte sind Einzelmessungen (ONNX-Warmup/Cache) und nicht als Vorher/Nachher-Latenz zu lesen.

Holdout-Integrität: `questions-holdout.yaml` SHA-256 `a7b26905ee359854ef7ecdfebf35de5ed1ba542587814415f9868ca57827e57a` (240 Fragen); `questions-ibm.yaml` SHA-256 `0362f90bee7a82c67152cffb56e98c609e796a4aed799f509682aea0f0e5ebc5`.

---

## 5. Exit-Kriterien

| Kriterium | Status | Beleg |
|---|---|---|
| Isolierte Homes existieren | **ERFÜLLT** | `/tmp/opencode/wave-retention` (READY, Schema 11) und `/tmp/opencode/wave-pdf` (READY, raw 11.700 Dateien, 0 fehlende Referenzen) |
| Audit-Kopie + Backup verifiziert | **ERFÜLLT** | SQL-Zählungen + `verify-backup: OK` |
| Fingerprint/Schema/PDF-Lücken dokumentiert | **ERFÜLLT** | Abschnitte 2 und 4 |
| Baseline bestätigt, keine Abweichung | **ERFÜLLT** | 4/4 Sets exakt auf bekannten Werten, gleicher Fingerprint |
| Globale Regel Nr. 1 (`./data` niemals schreiben) | **VERLETZT** | siehe Abschnitt 6 |

---

## 6. Zwischenfall: unbeabsichtigter Start gegen `./data`

Beim Prüfen der Jar-CLI wurde folgendes Kommando ausgeführt:

```bash
java -jar target/kb.jar --kb.mode=version   # korrekt: 0.2.0, Exit 0
java -jar target/kb.jar --help              # KEIN Help-Modus: startete serve mit Default-Home ./data
```

`--help` ist kein unterstützter Modus; der Prozess startete im Default-Modus `serve` mit `./data`, nahm den Lock, öffnete Derby/Lucene und lief ca. 2 Minuten, bis er per `SIGTERM` gestoppt wurde. Der Prozess ist beendet, `./data/.kb.lock` ist frei, es läuft kein `kb.jar` gegen `./data`.

**Nachweislich erfolgte Änderungen an `./data` (laut Log `./data/logs/kb.log`):**

| Bereich | Änderung |
|---|---|
| Derby-Schema | additive Migration v10 → v11: `ALTER TABLE document ADD page_count`, `CREATE TABLE document_outline`, Eintrag `schema_version=11` |
| Glossar-Seed | `Applying German/English query glossary seeds`: idempotenter Seed-Lauf; dabei wurde der alte Alias `gesperrt → locked` entfernt und `gesperrt → lock` neu gesetzt (entsprechend dem aktuellen `seed-term-alias.sql`) |
| Lucene | Index geöffnet; `IndexCatchUpRunner: Startup index reconciliation complete (0 chunks indexed)`; `segments_e`-mtime blieb unverändert (2026-12-08) |
| Sonstiges | Log-Einträge in `./data/logs/kb.log`; keine Suche ausgeführt, kein Batch, kein Rescan, keine Retention, kein Backup/Restore |

**Nicht betroffen:** Dokumente, Chunks, Embeddings, Sektionen, Quellen und `raw/` wurden nicht neu geschrieben (kein Ingest/Rescan; Startup-Reconciliation 0 Chunks). Der Korpus-Fingerprint ist unverändert.

**Bewertung:** Das war ein Bedienfehler meinerseits und verletzt Regel Nr. 1. Die Änderung ist additiv und entspricht der ohnehin vorgesehenen Vorwärtsmigration, aber sie war nicht freigegeben. Das verifizierte Backup vom 2026-12-13 (Schema 10, 11.700 Raw-Dateien) liegt extern vor. Ein Restore auf `./data` wurde **nicht** durchgeführt, weil er destruktiv ist und eine ausdrückliche Freigabe braucht.

**Empfohlene nächste Entscheidung (nicht ausgeführt):** Entweder den Stand als akzeptierte Vorwärtsmigration (Schema 11 + korrigiertes Glossar) dokumentiert übernehmen und vor Wave 1 ein frisches Backup von `./data` ziehen; oder nach ausdrücklicher Freigabe das verifizierte Schema-10-Backup per `--kb.mode=restore` + `rebuild-index` wiederherstellen. Bis zur Entscheidung werden **keine** weiteren Befehle ohne expliziten `--kb.home`/`KB_HOME` ausgeführt.

**Nachtrag 2026-12-15:** Der vorwärtsmigrierte Stand wurde akzeptiert. `./data` meldete
`Status: READY` (6.243 Dokumente, 97.313 Chunks, unveränderter Fingerprint
`97313:6243:24178:a20a203e…ff464a`); fresh backup erstellt und verifiziert:
`/home/dominik/kb-backups/kb-2026-12-15T154928Z` (`schema=11`, 6.243 Dokumente,
11.700 Raw-Dateien, `verify-backup: OK`).

---

## 7. Arbeitsstände für die nächsten Waves

- `/tmp/opencode/wave-pdf/` ist bereit für Wave 1 (`doctor` mit `KB_BACKUP_ROOT`, Full-Rescan, `rebuild-index`, SQL-Nachkontrollen, Evals).
- `/tmp/opencode/wave-retention/` ist bereit für Wave 2 (Seed alter/neuer Daten, Manifest-Bundle, Dry-Run/Apply/Guards).
- Ollama ist auf diesem Host nicht erreichbar (`127.0.0.1:11434` Connection refused, kein `ollama`-Binary) — relevant für Wave 4.
- Audit-Kopie hat durch die Baseline-Läufe weitere `query_log`-Zeilen erhalten; der Fingerprint bleibt unverändert.

**Wave 0 abgeschlossen — weiter zu Wave 1?** (Bitte auch die Entscheidung zu Abschnitt 6, `./data`-Stand, bestätigen.)

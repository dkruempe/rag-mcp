# 05 – Datenqualität und Betrieb

**Korpus:** 22 Quellen, 6.243 Dokumente, 97.313 Chunks, 63.798 Sektionen,
Fingerprint `97313:6243:24178:a20a203e…ff464a`
**Status:** READY, Coverage 1,0, 0 failed, 0 unresolved skips, 0 orphaned embeddings,
ANN-Self-Recall 1,0 (200 Samples), Lucene-Generation 548, Derby-Rev 24178.
**Lesende Prüfungen:** `status`, `doctor`, `verify-backup`, `kb_list_sources`,
`kb_list_documents`, `kb_get_document`, `kb_search`. Keine Schreiboperation gegen
`./data`; mutierende Drills des Vor-Audits wurden nicht wiederholt.

---

## 1. Korpusinventar

| Quelle | Dokumente | Chunks | Version | Anmerkung |
|---|---:|---:|---|---|
| `home-assistant-docs` | 3.608 | 25.462 | current | größte Einzelquelle |
| `postgresql` | 1.155 | 9.886 | current | |
| `gradle` | 339 | 9.089 | current | |
| `docker-docs` | 303 | 4.086 | current | |
| `kubernetes` | 189 | 2.784 | current | |
| `junit` | 175 | 530 | 6.1.3 | |
| `maven` | 136 | 1.097 | current | |
| `spring-boot-docs` | 89 | 839 | 4.0 | |
| `home-assistant-core` | 88 | 1.327 | – | **Duplikatquelle** zu `home-assistant-docs` |
| `spring-batch-docs` | 65 | 437 | 6.0 | |
| `typescript-handbook` | 37 | 564 | current | |
| `spring-boot-howto` | 28 | 221 | 4.0 | |
| `ibm-db2` | 9 | 17.251 | 11.5 | davon **nur 1 Dokument** `db2-zos` (Codes, 3.415) |
| `ibm-cics` | 8 | 7.887 | 5.6 | |
| `ibm-zos` | 6 | 8.658 | 12/3.1/3.2 | |
| `ibm-hlasm` | 4 | 3.634 | 1.6 | |
| `ibm-cobol` | 2 | 3.904 | 6.4 | |
| `spring-boot-appendix` | 1 | 202 | 4.0 | |
| `clean-code` | 1 | 782 | 1 | lokale PDF |
| `ha-docs-probe` | **0** | 0 | – | leere Testquelle |
| `maven-probe` | **0** | 0 | – | leere Testquelle |
| `maven-probe-root` | **0** | 0 | – | leere Testquelle |

**DATA-01 (VERIFIED, mittlere Schwere):** Drei leere Probe-Quellen liegen im
Produktivhaus. Sie sind funktional harmlos, aber sie verfälschen Quellenzahlen,
`kb_list_sources` und Betriebsdiagnosen. **Empfehlung:** deaktivieren oder löschen
(Admin-Quellenverwaltung), nicht per Datenbankeingriff.

**DATA-02 (VERIFIED, hohe Schwere):** `db2-zos` ist mit **einem** Dokument (SQL-Codes)
nicht das, was der Produktfilter verspricht. Jede z/OS-Frage außerhalb der Codes wird
entweder falsch (Codes-Buch) oder gar nicht beantwortet. Das ist eine
**Korpusentscheidung**, keine Suchschwäche: entweder die z/OS-Administration/Commands-
Manuals ingestieren oder `db2-zos` als „Codes only“ kennzeichnen. Dieselbe Frage
betrifft `cobol` (2 Dokumente: Language Reference, Programming Guide) – dort ist die
Abdeckung bewusst schmal, aber ausreichend für die geprüften Fragen.

---

## 2. Parser- und Chunking-Qualität

### 2.1 Was belegt gut ist

| Prüfung | Ergebnis | Kategorie |
|---|---|---|
| Schema/Derby/Lucene konsistent | READY, 97.313 = 97.313, Coverage 1,0 | VERIFIED |
| Fehlgeschlagene Dokumente | 0 | VERIFIED |
| Unaufgelöste Skips | 0 | VERIFIED |
| Orphaned Embeddings | 0 | VERIFIED |
| ANN-Self-Recall | 1,0 (200 Samples, CI 0,981–1,0) | VERIFIED |
| Chunk-Invarianten | Katalog-Einträge nicht titel-only, Codes erreichbar (Audit-Tests vorhanden) | VERIFIED (Code/Test) |
| Seitenbereiche | Chunks tragen `page_from/page_to` aus den Blöcken | VERIFIED (Doku/Code) |
| Quellzeilen/Presentation | AsciiDoc/Markdown mit `source_line_*` und `presentation` | VERIFIED (Doku/Code) |
| PDF-Layout | Zwei-Spalten-Erkennung, Multi-Heading-Split, Tabellen-Merge | VERIFIED (Doku/Tests) |
| Boilerplate | IBM Contents/Notices/Index/Preface/About this book/Bibliography entfernt | VERIFIED (Code) |

### 2.2 Was noch Altbestand ist

**DATA-03 (VERIFIED, mittlere Schwere):** `doctor`-Textlint über 50.000 Chunks:
**63 duplicated function words**, `fused=0`, `labels=0`, Laufzeit **163 s**.
Beispiele: „does not pass it on on the EXEC CICS LINK“, „in the the counter-at-limit
condition“, „in the the grouping“. Das sind Parser-Artefakte aus Ingests vor den
Layout-Fixes. Sie sind einzeln selten, aber sie belegen, dass der Altbestand nicht
vollständig dem heutigen Parser entspricht.

Die früher beobachteten `xref:`-Reste konnte ich in einer Stichprobe nicht
reproduzieren (`"xref:"` findet nur legitime HLASM-XREF-Optionen). Das ist **kein
Beweis**, dass sie überall weg sind: Der Textlint detektiert sie nicht, und ein
vollständiger Rescan wurde nicht ausgeführt. **Kategorie: NOT_TESTED für die
Vollständigkeit, VERIFIED für die 63 Duplikate.**

**DATA-04 (VERIFIED, mittlere Schwere):** Der Boilerplate-Filter deckt
„About this information“ und „Glossary“ nicht ab. Diese Sektionen erscheinen bei
Vergleichsfragen in den Top-5 (RET-05) und verwässern die Evidenz. **Empfehlung:**
Liste produktscoped erweitern, danach Rescan und Doctor-Lint.

**DATA-05 (VERIFIED, hohe Schwere):** Der Korpus enthält **164 Duplikatgruppen mit
360 Dokumenten und 84 Paaren mit identischem First-Chunk** (`data/eval/duplicate-report.md`,
2026-12-05). Die größte Gruppe ist Home Assistant: `home-assistant-docs` und
`home-assistant-core` enthalten dieselben Seiten mit identischem First-Chunk-Hash.
Weitere Gruppen sind versionierte Spring-/Doku-Seiten (legitim) und einzelne
Titelkollisionen (zu prüfen).

Wirkung: doppelte Dokumente konkurrieren im Retrieval, verfälschen Dokumentzahlen und
können die Evidenzvielfalt (MMR/Cap) verringern. Ein direkter Qualitätsverlust ist
nicht bewiesen (HYPOTHESIS), aber die Datenhygiene ist eindeutig verbesserbar.
**Empfehlung:** Duplikatquelle deaktivieren, `duplicate-report` erneut laufen lassen,
legitime Versionspaare behalten, echte Duplikate löschen (nach Review, mit Backup).

### 2.3 Dokumentversionen

- Spring Boot 4.0, Spring Batch 6.0, JUnit 6.1.3, Db2 LUW 11.5, CICS 5.6, COBOL 6.4,
  HLASM 1.6, z/OS 12/3.1/3.2, andere `current`.
- `version` ist ein Filter; `db2` alias umfasst 11.5 und 12.
- Ein `unknown_version`-Fehler nennt die tatsächlich indexierten Versionen (gut).
- **DATA-06 (HYPOTHESIS):** Die Quellen-Zusammenfassung zeigt keine Produktverteilung;
  bei gemischten Quellen ist unklar, welche Produkte/Versionen enthalten sind. Das
  erschwert Betrieb und Agenten-Discovery.

---

## 3. Ingest-Fehlerbehandlung

| Mechanismus | Verhalten | Kategorie |
|---|---|---|
| Skip-tolerant | Fehler → `FAILED` + `skipped_item`, Lauf läuft weiter | VERIFIED (Code/Tests) |
| `retry-failed` | `FAILED` → `PENDING`, optional je Quelle | VERIFIED (Code) |
| Inkrementell | SHA-256-Skip, HTTP 304; `full-rescan` umgeht Hash, nicht 304 | VERIFIED (Code/Doku) |
| Discovery-Löschung | nur bei vollständiger Discovery oder ID-Sweep | VERIFIED (Code/Doku) |
| Unvollständige Discovery | keine Löschung (sicher) | VERIFIED |
| Transaktion | Dokument+Sektionen+Chunks in einer Transaktion | VERIFIED (Code) |
| Index-Catch-up | PENDING-Replay beim Start, Wasserzeichen ist nicht lückenlos | VERIFIED (Doku/Code) |

Nicht erneut ausgeführt: ein mutierender Ingest gegen `./data`. Die E2E- und
CLI-Drills des Vor-Audits (isolierte Homes) bleiben die Referenz; sie sind hier nicht
wiederholt.

---

## 4. Backup und Restore

### 4.1 Design (gut)

Ein Vollbackup enthält Derby/H2 + `raw/` + `manifest.json` mit SHA-256 je Datei;
Lucene ist abgeleitet und wird nach dem Restore neu gebaut. Restore kopiert den
aktuellen Stand nach `backup/pre-restore-<UTC>`, tauscht, löscht Lucene und verlangt
`rebuild-index`. `verify-backup` prüft Manifest, Schema, Checksummen und Raw-Baum;
`restore-deep-verify` rehasht jede Raw-Datei. Das ist ein solides, nachvollziehbares
Design.

### 4.2 Ist-Zustand (kritisch)

**DATA-07 (VERIFIED, hohe Schwere):** Im Produktivhaus liegen **nur zwei
Legacy-Bundles** (2026-10-25, 2026-11-10) **ohne `manifest.json`** und ohne
`database/`/`raw/`-Struktur im aktuellen Format. `verify-backup` bricht ab:

```
verify-backup: backup is not usable:
  - [manifest] not a full backup bundle: manifest.json is missing in …/kb-2026-11-10-211229
```

Der letzte Ingestschritt war 2026-12-08; der jüngste Backup-Stand ist **28 Tage
älter**. Es gibt damit **kein aktuelles, verifizierbares Vollbackup**. Die
Wiederherstellung wäre auf die alten Bundles oder auf `raw/` (861 MB) angewiesen; die
PDF-/Source-Endpunkte würden nach einem Restore ohne Raw teilweise 404 liefern.

**Empfehlung (P0):** tägliches/wöchentliches Vollbackup mit `verify-backup` und
`restore`-Drill in einem temporären Home; Backup-Alter im `doctor` als Warnung, wenn
> 7 Tage; Backup nicht im selben Verzeichnis wie der Korpus (heute `data/backup`).

### 4.3 Restore-Drill

Der Vor-Audit hat den Drill auf einem temporären Home erfolgreich ausgeführt
(`scripts/kb-verify-restore.sh`, READY nach Rebuild). In dieser Runde **nicht
wiederholt** (NOT_TESTED), weil kein aktuelles Bundle existiert und der Produktiv-
korpus nicht angefasst werden darf. Das Design ist belegt, der Ist-Zustand nicht.

---

## 5. Index-Konsistenz und Doctor

- `db.commit` → Lucene-Catch-up → `index_state`; kein XA. Der Wahrheitsbegriff für
  Replay ist `status='PENDING'`, nicht `rev > watermark`. Das ist dokumentiert und
  korrekt.
- `rebuild-index` schreibt in ein neues Verzeichnis und tauscht per Rename; atomar.
- `status`/`doctor` exit 0/1/2; `doctor` prüft Konfiguration (MCP-Exposure, Tokenlänge,
  Klartextpasswort, Home-Rechte, H2/Derby-Mix), Textlint und ANN.
- **DATA-08 (VERIFIED):** `doctor` ist nicht billig: 7,8 s Start + 163 s Textlint;
  es nimmt das Lock, `serve` ist so lange blockiert. Die Doku nennt es „read-only“,
  nicht „langlaufend“. Empfehlung: Textlint opt-in/Stichprobe (PERF-05).
- **DATA-09 (VERIFIED):** Retention ist **nicht implementiert**. `AGENTS.md`
  beschreibt sie als vorhanden; `docs/OPERATIONS.md`/`docs/USAGE.md` sagen „nicht
  implementiert“; der Code hat keine `--kb.retention.*`-Properties. `query_log` hat
  111.738 Zeilen, keine Löschung. Das ist ein Dokumentations- und Betriebsrisiko.

---

## 6. Telemetrie und Job-Historie

- `query_log`: 111.738 Zeilen, letzte 20.000 für Perzentile; `answerable_rate` 57,5 %,
  `zero_hit_rate` 0,02 %, p50/p95 54/171 ms (gemischte Population).
- **DATA-10 (VERIFIED):** `zero_hit_rate` ist auffällig niedrig. Das kann korrekt sein
  (viele Treffer, wenige echte Nullen), aber die Definition „zero_hit / queries“ und
  die gemischte Population (alte Rows ohne Verdict, viele Wiederholungen) machen die
  Zahl schwer interpretierbar. Für Betriebsentscheidungen sind Stage-Perzentile und
  das Negativset aussagekräftiger.
- **DATA-11 (VERIFIED):** Zwei Job-Welten: `admin_job` (OPTIMIZE/Backup/Eval) und
  Spring-Batch-Executions (Ingest). Die UI erklärt den Unterschied, vereinheitlicht
  ihn aber nicht. Eine gemeinsame Historie wäre eine Schema-/API-Änderung; der Nutzen
  ist mittel, das Risiko niedrig. Empfehlung: eine read-only Aggregat-View, kein
  neues Job-Modell.
- **DATA-12 (HYPOTHESIS):** Der Query-Log wird synchron im Suchpfad geschrieben; bei
  hoher Last ist das ein potenzieller Bottleneck (siehe PERF-11).

---

## 7. Sichere Rescan-Strategie

Ein Rescan ist **die** Maßnahme, um Parser-/Chunker-Fixes in den Altbestand zu
bringen. Er darf niemals ungeprüft gegen den Produktivkorpus laufen.

### 7.1 Voraussetzungen

1. **Vollbackup + `verify-backup`** (aktuell nicht vorhanden – zuerst DATA-07 lösen).
2. **Freier Speicher** für ein zweites Home (Derby 1,3 GB + Lucene 0,5 GB + Raw
   0,9 GB + Modelle 0,9 GB ≈ 3,6 GB; plus Wachstum).
3. **Wartungsfenster**; `serve` gestoppt; ein Prozess pro Home.
4. **ONNX-Sicherheit:** `--kb.embedding.threads=2 --kb.embedding.batch-size=8`;
   **kein Timeout-Wrapper**, kein SIGKILL während `OrtSession.run`.
5. **Fingerprint notieren** (`status`), Eval-Baseline mit identischem Fingerprint.
6. **Progress-Server** (`--kb.progress-port`) für Sichtbarkeit, Log-Monitoring.

### 7.2 Ablauf (empfohlen)

```
1. Backup + verify + restore-Drill (temporär)        [P0, vor allem anderen]
2. Kopie des Produktivhomes nach $MAINT (oder frisches Home + Quellen)
3. Teil-Rescan einer Quelle (z. B. ibm-db2) im $MAINT
   → doctor, rebuild-index, eval IBM-Teilset, Stichproben (doc 102/113)
4. Voll-Rescan aller Quellen im $MAINT
   → doctor, rebuild-index, alle Eval-Sets, Negativset, Latenz
5. Vergleich gegen Baseline (gleicher Fingerprint? nein – neuer Fingerprint;
   Gates mit --allow-corpus-drift nur bewusst)
6. Freigabe: $MAINT als neues Produktivhome (Stop serve, Swap, Start)
7. Altstand als Backup behalten; Lucene bleibt abgeleitet
```

### 7.3 Kostenmodell

- 97.313 Chunks, 6.243 Dokumente, e5-base auf 4 Kernen, 2 Threads/Batch 8.
- Der Engpass ist Embedding + PDF-Parsing, nicht Derby.
- Eine belastbare Dauer liegt **nicht** vor (kein Voll-Rescan ausgeführt). Aus dem
  Ingest-Verhalten und der Chunkzahl ist ein Bereich von **1,5–4 Stunden** plausibel
  (HYPOTHESIS). Vor dem Produktivlauf im `$MAINT` messen und hochrechnen.
- Nach einem Crash: `rebuild-index` (Embeddings aus dem Cache) und `doctor`; nie
  einfach neu starten.

### 7.4 Rollback

`restore` aus dem zuvor verifizierten Vollbackup, danach `rebuild-index`, `doctor`,
`status`. Kein manuelles Löschen von Lucene ohne Rebuild.

---

## 8. Priorisierte Empfehlungen

| ID | Maßnahme | Aufwand | Wirkung |
|---|---|---|---|
| DATA-R1 | Aktuelles Vollbackup + Verify + Drill, Backup-Alter im Doctor | S–M | Disaster Recovery |
| DATA-R2 | Duplikatquelle HA deaktivieren, Report erneut, echte Duplikate entfernen | S–M | Korpusqualität |
| DATA-R3 | Leere Probe-Quellen entfernen | S | Hygiene |
| DATA-R4 | Negativset/Produktabdeckung neu labeln | M | Messvalidität |
| DATA-R5 | Boilerplate „About this information“/„Glossary“ | S | Evidenz |
| DATA-R6 | Rescan im Wartungshome, Teil dann voll, mit Gates | L | Altbestand |
| DATA-R7 | Retention implementieren oder Doku korrigieren | M | Wachstum |
| DATA-R8 | Doctor-Textlint opt-in/Stichprobe | S | Betrieb |
| DATA-R9 | Einheitliche Job-View (read-only Aggregat) | M | Betriebstransparenz |
| DATA-R10 | `db2-zos`-Korpus entscheiden oder kennzeichnen | M | Produktversprechen |

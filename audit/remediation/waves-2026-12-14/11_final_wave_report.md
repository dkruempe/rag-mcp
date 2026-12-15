# 11 — Konsolidierter Abschlussbericht (Waves 0–5)

**Datum:** 2026-12-14 (UTC 2026-12-14)
**Repository:** `/home/dominik/rag-mcp`, Branch `feat/gui-ux-overhaul`, HEAD `2b92c9ccff32d5fbd7d3144e73a493d80f04f12e` (uncommitted Arbeitsbaum; **keine Commits, keine Pushes**)
**Jar:** `target/kb.jar` 0.2.0, SHA-256 `405204e1742299bc994243d5fcbf8725c43625416171c2f185891ddb882a28e8`
**Teststand:** `mvn -B -ntp test` → **2041 Tests, 0 Failures, 0 Errors, 13 Skipped, BUILD SUCCESS**; `mvn -B -ntp -DskipTests pmd:check` → BUILD SUCCESS (PMD 7.17.0); Docs-/Anchor-/Test-Count-Checks OK (`check-docs.sh`: 177 Dateien).
**Produktivdaten `./data`:** siehe Zwischenfall in Wave 0 — nicht weiter geöffnet; alle Experimente/Mutationen liefen auf isolierten Kopien.

---

## 1. Wave-Ergebnisse auf einen Blick

| Wave | Ergebnis | Kurzbegründung | Report |
|---|---|---|---|
| **0 Vorbereitung & Baseline** | **PARTIAL** | Exit-Kriterien erfüllt (Homes, Backup verifiziert, 4/4 Baseline exakt), aber globale Regel Nr. 1 durch unbeabsichtigten `--help`-Start auf `./data` verletzt | `00_wave0_baseline.md` |
| **1 PDF Full-Rescan** | **PARTIAL / Produktiv NEIN** | 30/30 aktive PDFs mit `page_count` + 14.417 Outline-Zeilen, 0 ungültige Seiten; aber Spring-Boot-Recall 0,879 → 0,818 (−0,061) = Stopp-Regel | `01_wave1_pdf_rescan.md` |
| **2 Retention** | **PASS** (isoliert), Produktiv-Apply **NEIN** | Dry-Run mit/ohne Backup, Apply, Idempotenz, Backup-/Job-/Fraktions-/Referenz-/Symlink-Guards verifiziert | `02_wave2_retention.md` |
| **3 IBM Retrieval** | **PASS** (Experimente), Ziel **nicht erreicht** | A (Soft-Boost 0.50 Top-2) netto positiv inkl. Holdout (0,758/0,603 → 0,767/0,618) und als Default aktiviert; B/C verworfen; Ziel 0,90/0,75 weiter offen | `03_wave3_retrieval_experiments.md` + `03_retrieval_errors_after_A.csv` |
| **4 Answer Synthesis** | **BLOCKED** | Kein Ollama/Listener/GPU; Harness endet bei fehlendem Provider korrekt mit Exit 2 und schreibt nichts; Setup in Docs aktualisiert | `04_wave4_answer_synthesis.md` |
| **5 Konsolidierung** | **PASS** | Dieser entscheidungsfähige Bericht | `11_final_wave_report.md` |

---

## 2. Prüffeld-/Status-Tabelle

| Prüffeld | Status | Beleg / Einschränkung |
|---|---|---|
| Git-Bestandsaufnahme | **PASS** | HEAD `2b92c9c`, 96 mod + 41 untracked; nichts gestaged/committet/gepusht |
| Externes Backup | **PASS** | `verify-backup` OK: `kb-full-backup/v1`, Schema 10, 6.243 Docs, 11.700 Raw-Dateien, 2,1 GiB |
| Audit-Kopie | **PASS** | Schema 11, 6.243 Docs (6.025 ACTIVE), 97.313 aktive Chunks, 32 PDFs (30 ACTIVE), 0 Outline-Zeilen vor Rescan |
| Isolierte Homes | **PASS** | `/tmp/opencode/wave-retention`; `/tmp/opencode/wave-pdf` → `/home/dominik/kb-wave-pdf` (tmpfs-Platz; raw 11.700 Dateien, 6.095 Referenzen, 0 fehlend) |
| Baseline-Evals | **PASS** | IBM unscoped 0,790/0,632; IBM scoped 0,969/0,852; Holdout 0,758/0,603; Spring Boot 0,879/0,697; identischer Fingerprint |
| `./data`-Sicherheit | **PARTIAL / INCIDENT** | Unbeabsichtigter `serve`-Start mit `./data` führte additive Schema-Migration v10→v11 + Glossar-Alias-Korrektur aus (Details unten); keine Inhalte/Chunks/Raw neu geschrieben |
| PDF-Metadaten nach Rescan | **PASS** | 30/30 aktive PDFs `page_count` gesetzt; 14.417 Outline-Zeilen, 30/30 Docs, 0 Seiten außerhalb `1..page_count`, 0 leere Titel; 2 DELETED-PDFs bewusst NULL |
| PDF-Retrieval-Nachweis | **PARTIAL / STOPP** | IBM unscoped 0,790/0,644 (+MRR), scoped 0,975/0,861; **Spring Boot 0,879/0,697 → 0,818/0,687 (−0,061 Recall)** |
| Retention Dry-Run/Apply/Guards | **PASS** | Alle Szenarien isoliert grün (siehe `02`) |
| Produktiver Retention-Apply | **BLOCKED / nicht freigegeben** | Voraussetzungen: `./data`-Entscheidung, frisches Backup, Produktiv-Dry-Run, gestoppter `serve`, Betriebsfreigabe |
| IBM-Experimente | **PASS** | A/B/C auf 6 Dev-Sets + Holdout für A; Entscheidungsmatrix vollständig |
| Neuer Default Soft-Boost A | **PASS** | Default 0.50/top-2 in `KbProperties.Search` + `application.yml`; Default-Lauf IBM 0,8025/0,6509 bestätigt; per Env abschaltbar |
| Dokumentations-/Anchor-/Test-Count-Gates | **PASS** | `check-docs.sh` 177 Dateien OK, `check-anchors.sh` 430 Anchors OK, `check-test-count.sh` 2041 OK, `pmd:check` BUILD SUCCESS |
| Answer-Synthesis-Messung | **BLOCKED** | Kein lokaler Provider; `kb_answer` bleibt aus |
| Produktiver `./data`-PDF-Rescan | **NICHT FREIGEGEBEN** | Wegen Regression in Wave 1; Ursache noch zu klären |

---

## 3. Was in dieser Runde am Code geändert wurde

1. **Batch-Legacy-Fix (Blocker aus Wave 1):**
   `BatchRepositoryConfiguration` prüft jetzt `BATCH_JOB_SEQ` statt `JOB_SEQ`, sodass
   Bestands-Datenbanken mit Legacy-Batch-5-Tabellen unter Spring Batch 6 funktionieren.
   Regressionstest `BatchRepositoryConfigurationTest` (frisch + Legacy, Derby).
2. **Wave-3-Experimentier-/Defaults:**
   - `KbProperties.Search` + `application.yml`: `evidence-soft-boost-weight` Default
     **0.50**, `evidence-soft-boost-top-n` Default **2**; `product-evidence-heading-weight`
     Default 0.0 (B, verworfen); `heading-token-boost` Default 1.0,
     `heading-token-leaf-only` Default false (C, verworfen).
   - `SearchIndex`/`LuceneSearchIndex`: optionale Title/Heading-Termstatistik und
     Soft-Boost für unbeschränkte WEAK/AMBIGUOUS-Evidenz (nur opt-in aktiv, Default A an).
   - `ProductEvidence`: optionale Heading-Gewichtung (Default 0 = unverändert).
   - `HeadingTokenRerank`: konfigurierbarer Koeffizient + Leaf-Only-Modus (Default aus).
3. **Tests/Docs:** 4 neue Tests (2041 gesamt), README/AGENTS Testzahl 2037→2041,
   `docs/ANSWER-SYNTHESIS.md` mit gemessenem Host-Status 2026-12-14 aktualisiert.

---

## 4. Risiko- und Stopp-Register

| ID | Risiko / Befund | Schwere | Status / Maßnahme |
|---|---|---|---|
| R1 | **`./data` wurde unbeabsichtigt geöffnet und additiv migriert** (Schema v11, `document.page_count`, `document_outline`, `schema_version=11`; Glossar `gesperrt→locked` entfernt, `gesperrt→lock` gesetzt; 0 Chunks reindexiert). Backup vom 2026-12-13 ist Schema 10 | **Hoch** | Entscheidung offen: Vorwärtsmigration akzeptieren (dann sofort frisches verifiziertes Backup) **oder** Restore aus Schema-10-Backup (destruktiv, nur mit ausdrücklicher Freigabe). Bis dahin `./data` nicht weiter öffnen. |
| R2 | **PDF-Rescan-Regression:** Spring Boot Recall −0,061 trotz korrekter PDF-Metadaten; Chunk-Zahl 97.313→96.943 | **Hoch** | **Stopp:** kein Produktiv-Rescan. Ursache (Chunk-Delta/ANN/BM25/Former-Parserstand) auf isolierter Kopie eingrenzen; erneuter Regressionsnachweis nötig. |
| R3 | **Produktiv-Retention-Apply** könnte falsche Kandidaten löschen | **Hoch** | Bleibt deaktiviert; nur mit frischem Backup, Dry-Run-Review, gestopptem `serve` und Betriebsfreigabe. |
| R4 | **Answer Synthesis** nicht gemessen; LLM-Prompt-Injection/Abstention ungeprüft | **Hoch** | `kb_answer` bleibt aus; `provider=none`; erst 50-Antworten-Messung auf Host mit lokalem Ollama, unabhängige Bewertung, Gate CP ≥ 0,90 / Unsupported ≤ 0,05. |
| R5 | **IBM-Ziel 0,90/0,75 weiter offen** (jetzt 0,802/0,651); verbleibende Fehler v. a. Produktneutralität/Section-Mapping/NONE-Fälle | **Mittel** | Weiter als Forschungs-/Produktentscheidung führen; keine weiteren Regex-Tunings ohne Messung. |
| R6 | **Spring-Boot-MRR-Trade-off durch Default A:** −0,018 MRR (Recall unverändert, 2 Rangwechsel) | **Niedrig/Mittel** | Dokumentiert; `KB_SEARCH_EVIDENCE_SOFT_BOOST_WEIGHT=0` schaltet A jederzeit ab; Monitoring nach Deployment. |
| R7 | **`db2-zos` Korpus ist nur „Codes“** (1 Dokument) | **Mittel** | Produkt-/Lizenzentscheidung für weitere Handbücher; als Datenlücke dokumentiert. |
| R8 | **EvidenceClusters-Konfliktprecision** nicht auf gelabeltem Set gemessen | **Mittel** | Offene fachliche Schuld; kein Default-Risiko, da nur Kennzeichnung. |
| R9 | **Doku-Metriken:** `docs/SEARCH.md` um den neuen Default-A-Absatz ergänzt; ältere historische Tabellen bleiben als datierte Messungen stehen | **Niedrig** | Default-A-Werte und Holdout 0,767/0,618 sind in `docs/SEARCH.md` dokumentiert; Wave-3-Report ist die Detailquelle. |
| R10 | **Nicht gelaufen:** vollständiges `mvn verify`/Frontend-/E2E-Läufe, Docker; keine Systemrechte geändert | **Niedrig** | PMD-Gate (`pmd:check`) und Testsuite (2041) sind grün; vollständiges `mvn verify`/`quality-check.py standard` bei Freigabe-/Release-Schritt nachholen. |

---

## 5. Konkrete nächste Produktiv-Schritte (Reihenfolge & Freigabevoraussetzungen)

1. **`./data`-Entscheidung (R1) herbeiführen.**
   - Option A (empfohlen, wenn Vorwärtsmigration akzeptiert): Stand dokumentieren, `serve`
     stoppen, **sofort** frisches Backup `KB_HOME=./data scripts/kb-backup.sh` nach
     externem `KB_BACKUP_ROOT`, `verify-backup` + Restore-Drill, dann mit neuem Jar
     (Batch-Fix + Wave-3-Default) weiterarbeiten.
   - Option B: Restore aus verifiziertem Schema-10-Bundle (`--kb.mode=restore` +
     `rebuild-index`) nur nach ausdrücklicher Freigabe und mit frischem Pre-Restore-Copy.
2. **Neues Jar deployen/verifizieren:** `mvn -B -ntp verify` (inkl. PMD) und ggf.
   Frontend/E2E auf freigegebenem Stand; Jar-Checksumme notieren.
3. **PDF-Rescan-Ursache klären (R2), bevor Produktion:** auf `/tmp/opencode/wave-pdf`
   Chunk-Delta (97.313→96.943) und Spring-Boot-Rangwechsel reproduzieren; Regression
   beseitigen oder bewusst akzeptieren; erst danach Produktiv-Rescan im Wartungsfenster
   mit `--kb.full-rescan=true --kb.embedding.threads=2 --kb.embedding.batch-size=8`
   freigeben.
4. **Retention nur nach Dry-Run-Abnahme:** mit frischem Backup und gestopptem `serve`:
   `KB_HOME=./data KB_BACKUP_ROOT=/home/dominik/kb-backups java -jar target/kb.jar --kb.mode=retention`
   prüfen; Apply nur bei plausiblen Zahlen und expliziter Freigabe.
5. **Answer Synthesis optional:** Ollama lokal installieren, `qwen2.5:3b` laden,
   `/api/tags` prüfen, 50-Fragen-Review (`temperature=0`) auf isolierter Kopie/freigegebenem
   Home erzeugen, unabhängig bewerten; erst bei Gate-Erfüllung `kb_answer` freigeben.
6. **Fachliche Schuld priorisieren:** IBM-Restfehler (32 Misses/36 Rangverluste nach A),
   `db2-zos`-Korpus, EvidenceClusters-Precision, Doku-Metrikupdate (`docs/SEARCH.md`).

---

## 6. Offene fachliche Schuld (explizit)

- **IBM unscoped:** 0,802/0,651 nach Default A; 32 Recall-Misses, 36 Rang-Verluste; 5
  `NONE`-Fälle (keine informativen Terme), 13 Section-/Doku-Zuordnungen, 15
  Produkt-/Versionsambiguitäten (Stand vor A; nach A sind 3 Misses gefixt, 1 neuer Miss
  `db2-sql-rename`). Ziel 0,90/0,75 bleibt unerreicht.
- **Spring Boot:** Recall bleibt 0,879 unter A, MRR sinkt auf 0,679 (Δ −0,018, zwei
  Rangwechsel); kein stiller Verlust, aber Trade-off dokumentiert.
- **`db2-zos`:** nur das Codes-Buch (1 Dokument, 3.415 Chunks); keine Vollständigkeitsaussage.
- **EvidenceClusters / Konfliktprecision:** Stufe-2-Erkennung implementiert/getestet, aber
  keine Precision-Messung auf gelabeltem Set.
- **PDF-Rescan:** Metadaten-Erfolg belegt, Retrieval-Regression offen (R2).
- **Retention:** Service/Guards stabil, produktiver Apply bewusst nicht freigegeben.
- **Answer Synthesis:** Architektur/Verifier/Harness fertig, reale Messung blockiert (kein
  Provider).
- **Dokumentation:** `docs/SEARCH.md` enthält den neuen Default-A-Absatz; die
  historischen Baseline-Tabellen bleiben bewusst als datierte Vergleichswerte stehen (R9).

---

## 7. Artefakte

- `audit/remediation/waves-2026-12-14/00_wave0_baseline.md`
- `audit/remediation/waves-2026-12-14/01_wave1_pdf_rescan.md`
- `audit/remediation/waves-2026-12-14/02_wave2_retention.md`
- `audit/remediation/waves-2026-12-14/03_wave3_retrieval_experiments.md`
- `audit/remediation/waves-2026-12-14/03_retrieval_errors_after_A.csv`
- `audit/remediation/waves-2026-12-14/04_wave4_answer_synthesis.md`
- `audit/remediation/waves-2026-12-14/11_final_wave_report.md`

**Abschluss:** Die Waves 0–5 sind bearbeitet. Freigabefähig sind der Batch-Metadata-Fix
und der gemessene Retrieval-Default A; PDF-Produktiv-Rescan (Regressionsblocker),
Retention-Apply (Betriebsfreigabe) und Answer Synthesis (kein Provider) bleiben bewusst
gestoppt bzw. blockiert. **Keine Commits, keine Pushes, keine Systemrechte-Änderungen.**

---

## 8. Nachtrag 2026-12-15: Entscheidung zu `./data` umgesetzt

Der vorwärtsmigrierte `./data`-Stand (Schema 11) wurde akzeptiert. Umsetzung:

- Vorprüfung: kein `data/instance.json`, kein laufender `kb`-Prozess gegen `./data`;
  `KB_HOME=/home/dominik/rag-mcp/data … --kb.mode=status` → **Status: READY**, 6.243
  Dokumente, 97.313 Chunks, Fingerprint
  `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`,
  `orphaned_embeddings: 0`.
- Frisches Vollbackup erstellt:
  `KB_HOME=/home/dominik/rag-mcp/data KB_BACKUP_ROOT=/home/dominik/kb-backups scripts/kb-backup.sh`
  → **`/home/dominik/kb-backups/kb-2026-12-15T154928Z`** (2,1 GiB).
- Verifikation durch das Skript: `verify-backup: format=kb-full-backup/v1 version=0.2.0
  schema=11 database=derby documents=6243 rawFiles=11700` → **OK**.
- Damit sind R1/R2-Voraussetzung (frisches verifiziertes Backup auf Schema 11) erfüllt;
  die übrigen Stopp-Punkte (PDF-Produktiv-Rescan wegen Regression, Retention-Apply,
  Answer Synthesis) bleiben unverändert freigabepflichtig.

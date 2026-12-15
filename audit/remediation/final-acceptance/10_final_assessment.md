# 10 — Abschlussbewertung

**Technischer Stand:** grün und belegt.
**Produktivfreigabe:** **nicht pauschal erteilt.** Die verbleibenden Freigaben sind unten
getrennt von der technischen Fertigstellung benannt.

Legende: **PASS** implementiert + getestet + belegt · **PARTIAL** implementiert, ein
belegbarer Teil offen · **BLOCKED** externe Voraussetzung fehlt · **NOT IMPLEMENTED**
nicht umgesetzt.

## 1. Status je Prüffeld

| Prüffeld | Status | Beleg / Grenze |
|---|---|---|
| Build, Tests, PMD | **PASS** | `mvn verify`: 2.037 Tests, 0 Failures, 13 skipped, PMD 7.17 grün, BUILD SUCCESS |
| MCP-Contract | **PASS** | 6 Default-Tools, Annotation-Hints, `mcp-tools.json` deckungsgleich |
| Dokumentations-/Holdout-Gates | **PASS** | `check-docs`, `check-anchors`, `check-eval-fixtures` (39 Sets), `check-holdout` OK |
| React-UI | **PASS** | Typecheck, Lint, 10 Vitest-Tests, Vite-Build, 43/43 Playwright |
| Dashboard Operations | **PASS** | Live-API und Browser zeigen echte Werte: Backup 0 Tage/1 Bundle, Retention 0/134.957, echte Fehlerjobs |
| Einheitliche Job-Historie | **PASS** | API + UI nutzen `/api/admin/jobs/history`; alte „nicht implementiert“-Aussage entfernt |
| Produkt-Evidenz / Identifier | **PASS** | Analyzer-Normalisierung + MinScore-/Cache-Fix; Audit 109/112 korrekt, gelabelt 109/110 |
| Multi-Query/RRF/Dedupe | **PASS** (opt-in) | implementiert, getestet; Default aus wegen gemessenem Negativbefund; Anchor-Cap-Fix |
| EvidenceClusters/Konflikte | **PARTIAL** | additive Konflikte + Tests; Precision/Recall auf gelabeltem Set nicht gemessen |
| Follow-ups / MultiProductEvidence | **PASS** | Vertrag + Tests; kein eigener Multi-Produkt-Metriksatz |
| Retention-Service | **PASS** (Service) | Dry-Run-Breakdown, Backup-/Referenz-/Job-/Fraktions-Guards, Audit, Idempotenz; isolierter Apply belegt |
| Produktiver Retention-Apply | **BLOCKED** | bewusst nicht ausgeführt; Backup/Freigabe nötig |
| Backup-Status/Doctor/Dashboard | **PASS** | eine `BackupStatus`-Interpretation; kaputtes Manifest nicht nutzbar; externes Bundle wird mit `KB_BACKUP_ROOT` korrekt erkannt |
| PDF-Code/Schema v11/API | **PASS** | Migration, Ingest, Writer, DB-Roundtrip, API-Fallback und UI-Tests grün |
| Produktiver PDF-Rescan | **BLOCKED** | 32 PDFs im Altbestand ohne `page_count`/Outline; Rescan-Runbook vorbereitet, nicht ausgeführt |
| AnswerProvider/Verifier | **PASS** (Technik) | Erreichbarkeitsprüfung, `temperature: 0`, Abstention bei nicht-answerable/leerer Evidenz |
| 50-Antworten-Review | **PASS** (Vorbereitung) | 50er-Set, Classpath-Load, JSONL/Markdown-Harness, 50/50-Harness-Test |
| Reale Answer-Synthesis-Qualität | **BLOCKED** | kein Ollama, kein Docker-Zugriff; keine Citation-Precision-Zahlen |
| IBM unscoped Ziel 0,90/0,75 | **PARTIAL / nicht erreicht** | 0,790/0,632; 15 Ambiguitäts-, 13 Mapping-, 6 Ranking-Misses |
| Holdout-Integrität | **PASS** | SHA/Fingerprint unverändert; einmalige Bestätigung 0,758/0,603 |
| Answerability-Gate | **PASS** | FPR 1,65 % (0,71–3,80 %), TPR 93,63 % (88,67–96,50 %), 303 Probes |
| `db2-zos`-Abdeckung | **PARTIAL** | Codes-only sichtbar; Korpusanreicherung ist eine Produkt-/Lizenzentscheidung |
| Metrics-/Reportintegrität | **PASS** | Nenner, CIs, Fingerprints, Holdout-Disziplin korrigiert/dokumentiert |

## 2. Technische Fertigstellung vs. Produktivfreigabe

### Technisch fertig

- Deterministic Retrieval, MCP-Vertrag, Health/Shutdown, Backup-/Doctor-/Dashboard-Pfade.
- Produkt-Evidenz mit belegter, messbarer Verbesserung und ohne neue Fehlzuordnung.
- Retention-Service und isolierter Apply.
- Einheitliche Job-Historie und echte Operations-Karte.
- PDF-Schema/API/UI-Code inklusive Fallbacks für Altbestand, leere und kaputte Outlines.
- Answer-Synthesis-Sicherheitsarchitektur, 50-Fragen-Harness und reproduzierbare
  Voraussetzungen; `kb_answer` bleibt abwesend.

### Ausdrücklich nicht freigegeben

1. **Produktiver PDF-Full-Rescan** über 6.243 Dokumente / 11.700 Raw-Dateien. Er ist der
   einzige Weg, die 32 PDF-Altbestände mit `page_count`/Outline zu befüllen; Runbook,
   Backup- und Rollback-Pfad liegen vor, die Ausführung braucht ein Wartungsfenster.
2. **Produktiver Retention-Apply.** Der Dry-Run ist belegt; Apply löscht Daten
   irreversibel und braucht ein verifiziertes Manifest-Backup, `KB_BACKUP_ROOT` und eine
   ausdrückliche Freigabe.
3. **`kb_answer`/Answer Synthesis.** Ohne reale 50-Antworten-Messung keine Freigabe.
   Das ist eine Qualitätsentscheidung, keine offene Code-Arbeit.
4. **Db2-z/OS-Korpusanreicherung.** Produkt-/Lizenzentscheidung; bis dahin bleibt
   `db2-zos` „Codes only“.

## 3. Verbleibende fachliche Schuld

- **IBM unscoped 0,790/0,632** liegt unter dem ursprünglichen Ziel 0,90/0,75. Die
  Fehleranalyse ist vollständig: 34 Recall-Misses, dominiert von Produkt-/Versions-
  ambiguität (15) und Dokument-/Section-Zuordnung (13), sechs reine Ranking-Cuts.
  Ein weiterer Default-Hebel wurde in dieser Runde nicht aktiviert, weil die
  belastbare Messung fehlt.
- **Produkt-Evidenz** ist konservativ: 105 `AMBIGUOUS`, 57 `WEAK`, 14 `NONE`, 0 Konflikte.
  Das ist Absicht („lieber unscoped als geraten“), kostet aber Recall.
- **EvidenceClusters-Wertkonflikte** sind eine Heuristik auf Snippets; die Precision ist
  nicht gegen ein gelabeltes Set gemessen.
- **Multi-Query** bleibt opt-in; die vorhandene Variante erweitert den Kandidatensatz
  nicht und war in der Messung negativ.
- **Answerability-FPR** ist im aktuellen Lauf besser als im älteren Referenzlauf, aber
  weiterhin nicht durch eine unabhängige Zweitannotation abgesichert; κ bleibt offen.
- **`db2-zos`** enthält nur ein Codes-Buch; generische Db2-Fragen bleiben deshalb
  plattformambig.

## 4. Risiko- und Stopp-Register

| Risiko | Kontrolle |
|---|---|
| Falsche Produktzuordnung | konservative `CLEAR`-Regel, Audit 109/112; keine Schwelle ohne Messung gesenkt |
| Irreversibler Retention-Apply | Dry-Run/Backup/Fraktions-/Job-Guards, Audit, kein Default-Apply |
| PDF-Rescan beschädigt Altbestand | Backup + isolierte Kopie + Nachkontrollen + Restore/Rebuild-Rollback |
| ONNX-Crash bei Rescan | threads 2 / batch 8, kein harter Timeout, `rebuild-index` + `doctor` danach |
| Answer-Halluzination | Verifier, Abstention, `kb_answer` aus; 50-Antworten-Gate vor Freigabe |
| UI/API-Drift | gemeinsame API-Typen, Contract-/E2E-Tests, Live-Dashboard-Abgleich |
| Backup-Status falsch interpretiert | eine `BackupStatus`-Quelle, Manifest-Formatprüfung, `unreadable` sichtbar |

## 5. Abschlussurteil

Das System ist **technisch überprüft und für den deterministischen Retrieval-Betrieb
freigabefähig**, sofern die bestehenden Betriebsgrenzen (Backup, ein Prozess pro Home,
PDF-/Retention-Freigaben) eingehalten werden. Es ist **nicht** „vollständig
produktionsfreigegeben“ im Sinne aller optionalen Funktionen: PDF-Altbestand, produktive
Retention und Answer Synthesis bleiben bewusst kontrollierte, separat freizugebende
Schritte.

Der zentrale fachliche Fortschritt dieser Runde ist nicht eine neue Feature-Roadmap,
sondern die belegte Korrektur der Identifier-/Produkt-Evidenz, die vollständige
IBM-Fehlerklassifikation, die konsistente Backup-/Retention-/Dashboard-Interpretation,
die einheitliche Job-Historie und ein sauberer, reproduzierbarer E2E-Nachweis. Die
verbleibenden Einschränkungen sind konkret benannt und mit Stopp-/Rollback-Kriterien
versehen.

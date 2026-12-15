# 12 — Abschlussbewertung

Legende: **PASS** implementiert + getestet + belegt · **PARTIAL** implementiert, ein
belegbarer Teil offen · **BLOCKED** externe Voraussetzung fehlt · **NOT IMPLEMENTED**
nicht umgesetzt.

| ID | Status | Beleg |
|---|---|---|
| W0-1 … W0-6 | **PASS** | unverändert aus der Vorrunde; Vertrags-/Backup-/Health-Gates erneut grün |
| W1-1 Produktprior | **PASS** | `ProductEvidence`, Holdout 0,700/0,524 → **0,758/0,603**, 9 Segmente besser, 0 schlechter |
| W1-2 Db2/z/OS | **PARTIAL** | Label „codes only“, `coverage`-Feld, Doku; Korpusanreicherung = offene Lizenzentscheidung |
| W1-3 Deutsch | **PASS** | unverändert (Alias-Tests grün) |
| W1-4 Mehrprodukt | **PASS** | `MultiProductEvidence` + Vertragstests; `multi_product_complete`/`missing_sub_questions` |
| W1-5 Duplikate | **PASS** | Report + Review-Plan + Content-Hash-Gruppen + isolierte Simulation (1 Drop, 0 Metrikänderung) |
| W1-6 Holdout | **PASS** | 240 Fragen, SHA-256, `check-holdout.sh`, `HoldoutFreezeTest` |
| W2-1 Planer | **PASS** | unverändert |
| W2-2 Multi-Query | **PASS** | Varianten + RRF + Provenienz + Anker; gemessen, bewusst opt-in (Default aus) |
| W2-3 Konflikte | **PARTIAL** | Stufe 2 implementiert/getestet (Wert/Version/Produkt, keine Wahrheitsentscheidung); Precision auf gelabeltem Set nicht gemessen |
| W2-4 Follow-ups | **PASS** | `FollowUps`, Dedupe, `follow_ups[]`, Tests |
| W2-5 Sektionen | **PASS** | `also_in`, `neighbour_sections`, Reader-Text, Tests |
| W3-1 Provider | **PASS** | Architektur + HTTP-Adapter-Test |
| W3-2 Verifier | **PASS** | deterministisch, 7 Tests |
| W3-3 `kb_answer` | **BLOCKED** | kein lokaler Provider auf diesem Host; Tool bleibt abwesend |
| W3-4 Synthesis-Eval | **BLOCKED** | Review-Harness vorhanden, 50-Antworten-Messung ohne Runtime nicht möglich |
| W4-1 Backpressure | **PASS** | unverändert (429-Tests) |
| W4-2 Retention | **PASS** | Dry-Run, Grace, Reference/Backup/Job/Fraction-Guards, Audit, Idempotenz; Apply deaktiviert |
| W4-3 Doctor | **PASS** | Textlint default aus |
| W4-4 PDF-Persistenz | **PARTIAL** | Schema v11, Ingest, API-Fallback, 6 Tests; produktiver Rescan bewusst nicht ausgeführt |
| W4-5 Job-Historie | **PASS** | `JobHistoryService` + ADMIN-Endpunkt + 5 Tests |
| W4-6 Dashboard | **PASS** | Backup/Health/Retention/Jobs im API + UI; Backend-/Frontend-Tests + Playwright-Smoke 3/3 |

## Qualitätsurteil

Der größte fachliche Gewinn ist die Produkt-Evidenz: Sie verbessert **jedes** gemessene
Set, hält den scoped IBM-Pfad unverändert und ist auf dem eingefrorenen Holdout bestätigt.
Der ursprüngliche Zielwert 0,90/0,75 für IBM unscoped bleibt mit 0,784/0,626 offen; die
Ursache ist gemessen (produktneutrale Fragen, Korpuslücken), nicht wegdefiniert.

Multi-Query ist vollständig und transparent, aber ein gemessener Negativbefund für den
Default; die Implementierung bleibt als opt-in für eine künftige Variante, die den
Kandidatensatz wirklich erweitert. Evidenz-/Follow-up-/Sektionsarbeit ist nutzbar und
getestet; die Konfliktgenauigkeit ist noch nicht gegen ein gelabeltes Set gemessen.

Betriebsseitig sind Retention, Job-Historie und Dashboard real implementiert, aber
bewusst konservativ: Retention löscht im Default nichts, das Dashboard zeigt echte
Zustände, und der PDF-Rescan bleibt ein freizugebender Wartungslauf. Answer Synthesis
bleibt deaktiviert, weil die Umgebung keine belastbare Messung erlaubt.

**Keine Erfolgsmeldung ohne Beleg:** Jede PASS-Zeile hat einen Test oder eine Messung in
`10_test_report.md`/`11_metrics_comparison.md`. BLOCKED/PARTIAL sind ausdrücklich so
benannt.

## Grenzen dieser Runde

- `./data` wurde nicht verändert; es gab keine Commits oder Pushes.
- Kein Produktiv-Rescan, keine Retention-Löschung, kein Ollama-Lauf, kein vollständiger
  Playwright-Suite-Lauf.
- Die Audit-Kopie enthält kein `raw/`, daher ist die Raw-Retention nur über
  Unit-Tests mit künstlichen Zeitstempeln belegt.

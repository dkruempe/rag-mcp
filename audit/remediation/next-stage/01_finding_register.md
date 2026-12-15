# 01 — Finding-Register (offene Remediation)

Legende: **PASS** implementiert + getestet · **PARTIAL** teilweise, Rest benannt ·
**BLOCKED** konkrete Blockade mit Beleg · **NOT IMPLEMENTED** nicht umgesetzt.

| ID | Ursprünglicher Befund | Stand vor diesem Auftrag | Technisches Problem | Abhängigkeit | Geplante Lösung |
|---|---|---|---|---|---|
| W0-1 | MCP-Vertrag inkonsistent (RET-02, MCP-04/05/06/07/08/09) | PASS | – | – | erledigt, Contract-Tests |
| W0-2 | Token/Redundanz (MCP-01/02/03/12) | PASS | – | – | erledigt, Live-Messung |
| W0-3 | Negativset veraltet (RET-09) | PASS (κ offen) | Zweitannotation fehlt | Reviewer | 303 Probes, CI, Review-Paket |
| W0-4 | Kein Vollbackup (DATA-07) | PASS | – | – | erledigt, Restore-Drill |
| W0-5 | Health/Shutdown (PERF-03/04) | PASS | – | – | `/live`, `/ready`, 20 s |
| W0-6 | Doku-Drift | PASS | – | – | korrigiert |
| W1-1 | Unscoped 0,728/0,546 (RET-01, RET-15) | PARTIAL | Kein gemessener Produktprior; Namensmuster reichen nicht | Korpusmessung | Evidenzbasierter Prior aus Kandidatenkopf, messbar, nie filternd |
| W1-2 | Db2-Plattform / z/OS-Korpus (RET-03, DATA-02) | PARTIAL | `db2` mischt; `db2-zos` nur Codes | Produktentscheidung | Plattformwarnung + Codes-only-Kennzeichnung; Entscheidungsvorlage |
| W1-3 | Deutsch (RET-06) | PASS | – | – | `gesperrt→lock`, Live-Beleg |
| W1-4 | Mehrprodukt (RET-04) | PARTIAL | Nur MCP-Teilfragen, Kern-Retrieval unverändert | W2-1/02 | Sub-Queries im Planer, Evidenz-Cluster |
| W1-5 | Duplikate/Boilerplate (RET-05, DATA-04/05) | NOT IMPLEMENTED | Erkennung nur als statischer Report | – | Near-Dup-Report + Boilerplate-Liste + Review-Paket, nicht destruktiv |
| W1-6 | Kein Holdout (RET-18) | NOT IMPLEMENTED | Sets werden zum Tuning genutzt | – | Eingefrorenes Holdout mit Manifest/SHA-256 und Gate |
| W2-1 | Kein Query-Planer (INT-01) | NOT IMPLEMENTED | – | – | Regelbasierter Plan im Response, `planner=false` |
| W2-2 | Kein Multi-Query/Cluster (INT-02/03) | NOT IMPLEMENTED | – | W2-1 | Varianten + RRF + Cluster/`also_in` |
| W2-3 | Keine Konflikterkennung (INT-06) | NOT IMPLEMENTED | – | W2-2 | Metadaten-/Wertkonflikte, keine Wahrheitsentscheidung |
| W2-4 | Keine Follow-ups (INT-05) | NOT IMPLEMENTED | – | W2-1 | Quellenbasierte Vorschläge |
| W2-5 | Sektionsnavigation (RET-16) | PARTIAL | Übersicht vorhanden, „mehr aus Sektion“ fehlt | – | `also_in`/Nachbarsektionen |
| W3-1 | Kein Provider (INT-08) | NOT IMPLEMENTED | – | – | `AnswerProvider` (`none` Default, Ollama-Adapter) |
| W3-2 | Kein Citation-Verifier | NOT IMPLEMENTED | – | W3-1 | Deterministischer Verifier + Tests |
| W3-3 | Kein `kb_answer` | NOT IMPLEMENTED | – | W3-1/2 | Nur registrieren, wenn Provider+Verifier bestehen |
| W3-4 | Keine Synthesis-Eval | NOT IMPLEMENTED | – | W3-2/3 | Negativ-/Injection-/Halluzinationstests |
| W4-1 | Kein Backpressure (MCP-10, PERF-01) | NOT IMPLEMENTED | Unbegrenzte Parallelität | – | Semaphore + 429 + begrenzte Queue |
| W4-2 | Keine Retention (DATA-09, PERF-06) | NOT IMPLEMENTED | `raw/`/`query_log` wachsen | – | Dry-Run-Retention + Guards + Tests |
| W4-3 | Doctor 163 s (PERF-05) | PASS | – | – | Textlint default aus |
| W4-4 | PDF-Outline/Seitenzahl (PERF-10/13) | NOT IMPLEMENTED | Kein persistiertes Outline | Schema+Rescan | Migration + Ingest-Extraktion + Tests |
| W4-5 | Getrennte Job-Historie (DATA-11) | NOT IMPLEMENTED | Zwei Modelle | – | Read-only Aggregat |
| W4-6 | Dashboard ohne Backup/Health | NOT IMPLEMENTED | – | – | API/UI-Felder + Warnung > 7 Tage |

## Reihenfolge der Pakete

1. W1-1 (messbar), W1-6 (Holdout), W1-5 (Report)
2. W2-1, W2-2, W2-3, W2-4/5
3. W3-1/2/3/4
4. W4-1, W4-2, W4-5, W4-6, W4-4
5. Abschluss: Testreport, Metrikvergleich, Restliste

## Finalstand (2026-12-14)

Die vollständige Bewertung je Finding steht in
`audit/remediation/final-phase/12_final_assessment.md`. Kurzfassung:

| Status | IDs |
|---|---|
| PASS | W1-1, W1-3, W1-4, W1-5, W1-6, W2-1, W2-2, W2-4, W2-5, W3-1, W3-2, W4-1, W4-2, W4-3, W4-5, W4-6 |
| PARTIAL | W1-2 (Lizenzentscheidung offen), W2-3 (Konflikt-Precision ungemessen), W4-4 (Rescan-Fenster offen) |
| BLOCKED | W3-3, W3-4 (keine lokale Provider-Runtime) |

W1-1 ist jetzt Default: Produkt-Evidenz aus Term-Dokumentfrequenz, Holdout 0,700/0,524 →
0,758/0,603 ohne Segmentverlust. W2-2 ist implementiert, aber als gemessener
Negativbefund bewusst opt-in.

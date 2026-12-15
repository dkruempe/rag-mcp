# 00 — Aktuelle Baseline (verifiziert)

**Datum:** 2026-12-14
**Repository:** Arbeitsbaum auf `2b92c9c` + den Änderungen dieser Runde; keine Commits.
**Korpus:** `./data` unverändert und nicht mutiert. Alle Messungen liefen auf der lesenden
Kopie `/home/dominik/kb-audit-home` (Derby + Lucene + Modelle; **kein** `raw/`) und auf
der Simulationskopie `/home/dominik/kb-dedupe-sim`.
**Fingerprint:** `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`
(97.313 Lucene-Chunks, 6.243 Dokumente, 63.798 Sektionen).

## Vor der Änderung selbst gemessen

| Prüfung | Ergebnis |
|---|---|
| `mvn -B -ntp test` | **1943 Tests, 0 Failures, 12 skipped** |
| IBM 162 unscoped hybrid | Recall@10 **0,747**, MRR@10 **0,565**, p95 160 ms |
| Mixed 20 unscoped hybrid | Recall@10 **0,900**, MRR@10 **0,800**, p95 230 ms |
| Spring Boot 33 unscoped | 0,818 / 0,656 |
| Spring Batch 23 unscoped | 0,826 / 0,743 |
| IBM chunking 29 unscoped | 0,862 / 0,759 |
| Deutsch 35 unscoped | 0,657 / 0,493 |
| Cross-product 8 unscoped | 0,750 / 0,363 |
| Holdout 240 unscoped | 0,700 / 0,524 |

Die Werte reproduzieren den Ausgangsbericht (`next-stage/00_baseline.md`) exakt für IBM
und Mixed; die übrigen Sets wurden in dieser Runde erstmals als Vergleichsbasis
gemessen.

## Produkt-/Korpusinventar (Derby, ACTIVE)

| Produkt | Dokumente | Chunks |
|---|---:|---:|
| home-assistant | 3.696 | – |
| postgresql | 1.155 | 9.886 |
| gradle | 339 | 9.089 |
| docker | 303 | 4.086 |
| kubernetes | 189 | 2.784 |
| junit | 175 | 530 |
| maven | 136 | 1.097 |
| spring-boot | 118 | 1.262 |
| spring-batch | 65 | 437 |
| typescript | 37 | 564 |
| db2-luw | 9 | 17.251 |
| cics | 8 | 7.887 |
| zos | 5 | 5.243 |
| hlasm | 4 | 3.634 |
| cobol | 2 | 3.904 |
| **db2-zos** | **1** | **3.415** |
| clean-code | 1 | 782 |

`db2-zos` enthält ausschließlich „Db2 12 for z/OS: Codes“ (Dokument 113).

## Mess-Home

`/home/dominik/kb-audit-home` ist eine Kopie ohne `raw/`; Raw-Retention ist dort daher
nicht real beobachtbar (nur die Referenz-Schutzlogik). `./data` wurde für keine Messung,
keinen Rescan und keine Löschung geöffnet.

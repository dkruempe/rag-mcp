# 00 — Baseline (Folgeauftrag)

**Datum:** 2026-12-14
**Repository:** `feat/gui-ux-overhaul`, Arbeitsbaum auf `2b92c9c` + W0-Änderungen
**Korpus:** `./data`, nur lesend geprüft; Fingerprint unverändert
`97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`.

## Ausgangsmessungen

| Prüfung | Wert |
|---|---|
| `mvn -B -ntp test` (vor W0) | 1904 Tests, 0 Failures, 12 skipped |
| `mvn -B -ntp verify` (nach W0) | 1921 Tests, 0 Failures, 12 skipped, PMD grün |
| Dokumente / Chunks / Sektionen | 6 243 / 97 313 / 63 798 |
| Lucene | Generation 548, 10 Segmente, 497 MB |
| Derby | 1,3 GB |
| IBM 162 scoped hybrid | Recall@10 0,969, MRR@10 0,852, p95 132–145 ms |
| IBM 162 unscoped hybrid | Recall@10 0,728–0,747, MRR@10 0,546–0,565 |
| Negativset (303) | FPR 2,31 % (CI 1,12–4,69 %), TPR 93,63 % (CI 88,67–96,5 %) |
| 8-Client-Suche | p95 ≈ 911 ms (Audit); `/live` p95 15,2 ms |
| Backup | `/home/dominik/kb-backups/kb-2026-12-13T212111Z`, verifiziert, Restore READY |

## Mess-Home

Retrieval- und Negativmessungen laufen gegen die Kopie
`/home/dominik/kb-audit-home` (Derby + Lucene + Modelle, ohne `repos/`). `./data`
wird nicht mutiert. Jede Messung nennt den Fingerprint; Zahlen über verschiedene
Korpora sind nicht vergleichbar.

## Arbeitskopie für mutierende Tests

`/tmp/kb-restore-drill.*` aus `scripts/kb-verify-restore.sh` (wird nach dem Lauf
gelöscht). Für längere Arbeiten wird eine persistente Kopie unter
`/home/dominik/kb-work-home` angelegt, aus dem verifizierten Backup restored und
mit `rebuild-index` auf READY geprüft.

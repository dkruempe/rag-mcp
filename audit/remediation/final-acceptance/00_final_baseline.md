# 00 — Finale Baseline

**Datum:** 2026-12-14
**Repository:** `/home/dominik/rag-mcp`, Branch `feat/gui-ux-overhaul`, HEAD `2b92c9c`
**Arbeitsbaum:** uncommitted changes aus der laufenden Remediation; keine Commits, kein Push,
keine Worktrees.
**Produktivdaten:** `./data` wurde in dieser Runde nicht geöffnet, nicht verändert und nicht
neu indiziert. Alle Messungen liefen gegen die lesende Audit-Kopie
`/home/dominik/kb-audit-home` (Derby + Lucene + Modelle, **kein** `raw/`) und gegen eine
separate Retention-Test-Home unter `/tmp/opencode/final-audit/retention-home`.

## Korpus und Fingerprint

| Kennzahl | Wert |
|---|---:|
| Dokumente | 6.243 |
| Lucene-Chunks | 97.313 |
| Sektionen | 63.798 |
| Fingerprint | `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a` |
| Schema | 11 |
| PDF-Dokumente im Bestand | 32 |
| PDFs mit persistierter Seitenzahl | 0 (Altbestand, noch kein Rescan) |
| `document_outline`-Zeilen | 0 (Altbestand, noch kein Rescan) |
| Query-Log-Zeilen in der Audit-Kopie | 132.964 (Stand vor den Messläufen dieser Runde) |

Der Fingerprint wurde aus dem Eval-Report jeder Messung gelesen und war für alle
Retrieval-Läufe identisch. Ein Vergleich mit Zahlen aus anderen Korpora ist unzulässig.

## Produktinventar (Derby, ACTIVE)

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
| db2-zos | 1 | 3.415 |
| clean-code | 1 | 782 |

`db2-zos` enthält ausschließlich „Db2 12 for z/OS: Codes“ (Dokument 113); das bleibt eine
Korpusgrenze, keine Vollständigkeitsaussage.

## Unabhängig gemessene Ausgangsbasis (vor den Änderungen dieser Runde)

Alle Zeilen: hybrid, top-10, identischer Fingerprint, Audit-Kopie. Die Werte reproduzierten
die im Abschlussbericht dokumentierten IBM-/Mixed-Werte; die übrigen Sets wurden in dieser
Runde erneut als Baseline gemessen.

| Set | Recall@10 | MRR@10 | p95 |
|---|---:|---:|---:|
| Holdout 240 unscoped (Referenz) | 0,758 | 0,603 | 131–134 ms |
| IBM 162 unscoped | 0,784 | 0,626 | 156 ms |
| Mixed 20 unscoped | 0,950 | 0,850 | 233 ms |
| Spring Boot 33 unscoped | 0,879 | 0,712 | 195 ms |
| Spring Batch 23 unscoped | 0,957 | 0,922 | 304 ms |
| IBM chunking 29 unscoped | 0,862 | 0,776 | 229 ms |
| Deutsch 35 unscoped | 0,657 | 0,493 | 226 ms |
| Cross-product 8 unscoped | 0,750 | 0,363 | 391 ms |
| IBM 162 scoped | 0,969 | 0,852 | 151 ms |

Die p95-Werte sind Einzelmessungen und nicht als Vorher/Nachher-Latenzvergleich zu lesen;
sie schwanken mit ONNX-Warmup, Reranker und Cache-Zustand.

## Bestandsaufnahme vor der Arbeit

| Prüfung | Ergebnis |
|---|---|
| `mvn -B -ntp verify` (Ausgangsstand) | 2.020 Tests, 0 Failures, 13 skipped, PMD-Gate grün, BUILD SUCCESS |
| Quellbaum | uncommitted, aber vollständig baubar |
| MCP-Oberfläche | 6 Tools im Default; `kb_answer` nicht registriert (`provider=none`) |
| Schema/Index | Audit-Kopie konsistent, `status` READY |
| Retention-Audit-Home | `backup/` leer, `raw/` leer (kopierte Audit-Home ohne Blobs) |
| Holdout | `questions-holdout.yaml`, SHA-256 `a7b26905…27e57a`, 240 Fragen |

## Relevante Ausgangsbeobachtungen

1. **IBM unscoped bleibt der fachliche Schwerpunkt.** 34 der 162 IBM-Fragen verfehlen den
   Gold-Abschnitt in top-10; 37 weitere Treffer liegen innerhalb top-10, aber nicht auf Rang 1.
2. **Der Produktprior wird durch Statistik, nicht durch Namensregexe entschieden.** Die
   Produkt-Evidenz nutzt per-Produkt-Termstatistiken. Zwei Implementierungsfehler wurden in
   dieser Runde bestätigt und behoben (Analyzer-Normalisierung, toter `minScore`-Vergleich).
3. **Die Audit-Home ist kein Produktionslauf.** Die 132.964 Query-Log-Zeilen sind
   Datenbankzeilen, keine Logzeilen. `raw/` fehlt in der Kopie; damit sind Raw-Retention-
   Kandidaten dort grundsätzlich nicht beobachtbar. Die 6.095 „geschützten Pfade“ sind
   referenzierte `document.raw_path`-Werte, nicht vorhandene Blobs.
4. **Retention blockiert wegen des inspizierten Backup-Verzeichnisses.** Das verifizierte
   Bundle liegt extern unter `/home/dominik/kb-backups`; ohne `KB_BACKUP_ROOT` inspiziert
   Retention `$KB_HOME/backup`. Das ist ein Konfigurations-/Konsistenzproblem, kein
   Löschfehler.

## Arbeitsgrenzen dieser Runde

- Kein produktiver `--kb.full-rescan=true`, keine Retention-Löschung, kein Restore,
  keine Migration auf `./data`.
- Kein Ollama-Lauf, keine Docker-Konfiguration, keine Systemberechtigung geändert.
- Keine Commits, Tags oder Pushes.
- Alle temporären Test-Homes und Audit-Artefakte liegen unter `/tmp/opencode/final-audit/`
  bzw. in der Audit-Kopie; sie sind nicht Teil des Produktivbestands.

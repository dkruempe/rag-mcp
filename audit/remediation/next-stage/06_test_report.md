# 06 — Test- und Verifikationsbericht

Alle Zahlen stammen aus Läufen dieser Sitzung. Logs liegen unter
`/tmp/opencode/`.

## Build und Suite

| Befehl | Ergebnis | Log |
|---|---|---|
| `mvn -B -ntp verify` | **1943 Tests, 0 Failures, 12 skipped, BUILD SUCCESS**, PMD 7.17 grün | `/tmp/opencode/verify-next3.log` |
| `mvn -B -ntp -DskipTests package` | BUILD SUCCESS, `target/kb.jar` | – |
| `scripts/mcp-contract.sh` | 6 Tools + 4 Hints, PASS | `/tmp/opencode/mcp-contract.log` |
| `scripts/check-docs.sh` | OK (135 Dateien) | – |
| `scripts/check-anchors.sh` | OK (424 Anchors) | – |
| `scripts/check-test-count.sh` | OK (1943; README/AGENTS) | – |
| `scripts/check-eval-fixtures.sh` | OK (38 Sets) | – |
| `scripts/check-holdout.sh` | OK (`questions-holdout.yaml`) | – |

## Neue/geänderte Tests

- `QueryPlannerTest` (6): Sprache, Produkte, Plattform, Intents, Entitäten,
  Teilfragen, Determinismus.
- `KbToolCatalogContractTest` (82): Plan, Cluster/Konflikt, `kb_answer` nur mit
  Provider, Token-Budgets, Fehlerhülle, Sektionen.
- `AnswerVerifierTest` (7): Zitatpflicht, auflösbare Zitate, Zahlen/Identifier,
  Abstention, Prompt-Injection-Markierung.
- `McpConcurrencyFilterTest` (2): 429 + `Retry-After`, Scope des Filters.
- `HoldoutFreezeTest` (3): SHA-256, 240 Fragen, Produktverteilung/Datenlücke.
- `CatalogStructureTest` (+1): neue Boilerplate-Überschriften.
- `ConfigDiagnosticsTest` (+3): `backup-stale`/`backup-current`/`backup-missing`.
- `SearchServiceTest`/`ProductScopeTest`/`QueryExpanderTest`: Auto-Scope,
  Fallback, deutsche Aliase.

## Retrieval-/Negativmessungen (audit-home, unveränderter Fingerprint)

| Messung | Wert | Log |
|---|---|---|
| IBM 162 scoped hybrid | 0,969 / 0,852, p95 132 ms | `w0-negatives-eval.log` |
| IBM 162 unscoped baseline | 0,747 / 0,565 | `w1-ibm-unscoped-after1.log` |
| IBM 162 unscoped, Heading-Rerank broad | 0,858 / 0,713 | `w1-ibm-heading-unscoped.log` |
| Mixed 20 unscoped baseline | 0,900 / 0,800 | `w1-mixed-before.log` |
| Mixed 20 unscoped, Heading-Rerank broad | 0,900 / 0,729 | `w1-mixed-after.log` |
| Mixed 20 unscoped, IBM-Signal-Gate | 0,900 / 0,800 | `w1-mixed-narrow.log` |
| Negativset 303 | FPR 2,31 % (1,12–4,69 %), TPR 93,63 % (88,67–96,5 %) | `w0-negatives-eval.log` |
| Probe-Verifikation | 303 Probes, 0 Anchor-Treffer | `w0-probes3.log` |

## Live-MCP und Health

| Messung | Wert |
|---|---|
| `tools/list` | 5.917 Zeichen (≤ 6.000) |
| `kb_search top_k=8` | 6.444 Zeichen (≤ 6.500) |
| `/live` p95, 8 Clients | 15,2 ms (max 18,6 ms) |
| `/ready` | READY mit echtem Store-/Indexcheck |
| `answerability_status`/`effective_product` | `answerable` / `db2` im Live-Response |

## Backup/DR (aus W0, weiterhin gültig)

- Bundle `/home/dominik/kb-backups/kb-2026-12-13T212111Z` (2,1 GB), `verify-backup`
  OK (6.243 Dokumente, 11.700 Raw-Dateien).
- Restore-Drill in temporäres Home: Datenbank lesbar, Lucene-Rebuild 97.313
  Chunks, `status` READY.

## Nicht ausgeführt

- Kein produktiver Rescan, keine Retention-Löschung, kein Restore gegen `./data`.
- Kein echter Ollama-Lauf (keine Instanz), daher keine W3-Freigabezahlen.
- Kein Docker-Stop-Test in dieser Runde (Graceful-Timeout konfiguriert, SIGTERM
  am Wire-Server < 1 s).

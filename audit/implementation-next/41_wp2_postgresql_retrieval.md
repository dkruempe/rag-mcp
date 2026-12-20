# 41 — WP2 PostgreSQL Retrieval (2026-12-19, aktualisiert 2026-12-20)

**Ergebnis: Angenommen.** Das MRR-Ziel ≥ 0.700 ist erreicht (0.6044 → **0.7472**,
+0.1428), Recall@10 bleibt 0.900, und kein geschütztes Dev-Set regressiert.
Der Strict-Answerability-Gate ist auf den größeren Läufen (IBM 162, Holdout 160,
interner Holdout 240) GRÜN; der 20-Fragen-PostgreSQL-Lauf allein hat eine zu kleine
Positiv-Stichprobe (TPR 83.3 % aus 18 Positiven mit Hit).

## Änderungen

### ProductScope (starke/schwache Signale)
- Starkes PostgreSQL-Signal ergänzt: `exclusive mode`
- Schwache PostgreSQL-Signale ergänzt: `log_statement`, `set session`, `create database`
- Bestehende Signale (`execution plan`, PostgreSQL-Namen und `pg_*`) bleiben unverändert.
- Schwache Signale weichen allen starken Signalen; mehrere schwache Signale
  verschiedener Produkte akkumulieren weiterhin zu `ambig`.

### LuceneQueryFactory (PostgreSQL-Unscoped-Anker)
- Neues `POSTGRES_UNSCOPED_SIGNAL` und `unscopedPostgresqlQuery(...)`.
- Bei `product=null` und einem PostgreSQL-spezifischen Signal (`pg_*`,
  `log_statement`, `autovacuum*`, `mvcc`, `deadlock_detected`, `sqlstate <code>`,
  `EXPLAIN`) werden die PostgreSQL-Code-Boosts (`addPostgresCodeBoosts`) angewendet,
  ohne den Request auf PostgreSQL zu scopen. Fragen mit anderem erkanntem Produkt
  erben die PostgreSQL-Anker nicht.

### Kanonische Regeln und Heading-Rerank
Die bestehenden PostgreSQL-Regeln (`EXPLAIN`, `pg_stat_activity`, `pg_dump`,
`VACUUM`, `SQLSTATE`, `deadlock_detected`, `autovacuum_vacuum_threshold`,
`pg_total_relation_size`, `log_statement`, `SET`, `ALTER TABLE`, `CONCURRENTLY`)
und der bestehende unscoped Heading-Token-Rerank bleiben unverändert.
`kb.search.postgres-heading-token-boost` ist neu und steht auf **1.0**;
die Experimentalwerte 1.5 und 2.0 wurden verworfen/zurückgesetzt.
`kb.search.postgres-scoped-heading-token-rerank-enabled` ist opt-in und default `false`.

## Messung

Dataset: `questions-postgresql.yaml` (20 Fragen, hybrid, top-10, `ignoreProduct=true`)

| Metrik | Baseline (WP0) | WP2 | Delta |
|---|---:|---:|---:|
| Recall@1 | 0.4500 | **0.6500** | +0.2000 |
| Recall@5 | 0.8000 | **0.8500** | +0.0500 |
| Recall@10 | 0.9000 | **0.9000** | 0.0000 |
| MRR@10 | 0.6044 | **0.7472** | +0.1428 |
| Scope FP | 0/20 | **0/20** | 0 |
| p95 Latenz | 141 ms | 191 ms | Einzellauf, 20 Fragen |

Ziele: Recall@10 ≥ 0.90 **erreicht**, MRR@10 ≥ 0.70 **erreicht** (0.7472).

## Schlüssel-Verbesserungen

| Frage | Baseline | WP2 | Delta |
|---|---:|---:|---:|
| `pg-lock-exclusive` | 5 | **1** | +4 |
| `pg-explain-plan-de` | 2 | **1** | +1 |
| `pg-sqlstate-40p01` | 3 | **1** | +2 |
| `pg-relation-size` | 2 | **1** | +1 |
| `pg-create-database-4` | 9 | **2** | +7 |

Unveränderte Lücken: `pg-set-session` Rang 9, `pg-log-statement` ohne Hit,
`pg-pg-dump` Rang 3, `pg-vacuum-full`/`pg-autovacuum` Rang 2 sowie
`pg-sqlstate-23505` ohne Hit.

## Protektions-Sets

Alle 16 zusätzlich gemessenen Dev-/Schutz-Sets (`/tmp/opencode/g2-protected` gegen
`/tmp/opencode/wp0-protected`) sind unverändert oder verbessert; keine Regression
über der Toleranz von 0.0005. Verbesserungen: PostgreSQL unscoped +0.1428,
Deutsch free-form +0.0912, Spring Boot unscoped +0.0152, IBM unscoped +0.0194,
IBM scoped +0.0058; alle übrigen 11 Set-Deltas 0.0000.

## Answerability Gate

- Lauf mit `answerability-negatives.yaml` auf den 20 PostgreSQL-Fragen:
  Strict FPR **2.0 %** (6/303 Negative), TPR@hit10 **83.3 %** (15 TP, 3 FN bei 18
  Positiven mit Hit) → der Wrapper meldet auf dieser kleinen Stichprobe allein ROT.
- Auf den größeren Läufen bleibt der Strict-Gate **GRÜN**: IBM 162 TPR 91.3 %
  (137/150), FPR 2.0 % (6/303); unabhängiger Holdout 160 TPR 90.0 % (126/140),
  FPR 2.0 % (6/303); interner Validierungs-Holdout 240 unscoped TPR 90.9 %
  (190/209), FPR 2.0 % (6/303).
- Schwellen und Regel bleiben unverändert (`strict`, FPR ≤ 10 %, TPR ≥ 90 %).

## Entscheidung

**Angenommen.** Der PostgreSQL-Unscoped-Anker und die Signale bleiben als Default;
`postgres-heading-token-boost` bleibt 1.0. Der PostgreSQL-Lauf allein ist für eine
TPR-Aussage zu klein; die Gate-Entscheidung stützt sich auf die größeren Läufe.

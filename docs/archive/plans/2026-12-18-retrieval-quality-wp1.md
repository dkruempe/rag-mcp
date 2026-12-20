---
status: archived
updated: 2026-12-18
supersedes: []
---

# WP1 — Retrieval-Quality-Pass (2026-12-18)

Fortsetzung von WP0 (unabhängiger Holdout eingefroren, Guardrails, Baseline
gemessen). Ziel: messbare Lücken auf den Entwicklungs-Sets schließen, ohne
produktive Baselines zu regressieren und ohne auf dem eingefrorenen Holdout zu
tunen.

## Regeln

- Eine Hypothese pro Experiment; zuerst auf den Entwicklungs-Sets messen.
- Der eingefrorene unabhängige Holdout (`questions-holdout-new.yaml`) wird nur
  einmal am Ende als Bestätigung gemessen, nie zum Tunen.
- Der historische 240-Fragen-Holdout ist nur ein überlappender
  Validierungs-Subset.
- Jede Änderung ist standardmäßig opt-in (`false`), bis die Messung sie
  rechtfertigt; angenommene Änderungen werden danach Default und dokumentiert.
- Akzeptanz: Ziel-Set verbessert sich; kein anderes Entwicklungs-/Schutz-Set
  regressiert (Toleranz 0,005, Ziel 0); Strict-Answerability-Gate bleibt GRÜN
  (FPR ≤ 10 %, TPR ≥ 90 %); `mvn -B -ntp verify` und alle Skript-Checks grün.
- Kein neuer Modell-/ONNX-Pfad; ONNX weiterhin threads ≤ 2, batch-size ≤ 8.

## Ausgangslage (WP0-Baseline, hybrid top-10)

| Set | R@10 | MRR@10 |
|---|---:|---:|
| German free-form (35) | 0.800 | 0.576 |
| PostgreSQL unscoped (20) | 0.900 | 0.604 |
| Spring Boot unscoped (33) | 0.879 | 0.679 |
| Gradle unscoped (20) | 0.950 | 0.575 |
| Maven unscoped (20) | 0.800 | 0.675 |
| IBM unscoped (162) | 0.901 | 0.783 |
| IBM scoped (162) | 0.981 | 0.863 |
| Spring Batch unscoped (23) | 1.000 | 0.965 |
| Chunking (29) | 0.897 | 0.780 |
| Cross-product (8) | 1.000 | 0.443 |
| Mixed unscoped (20) | 0.950 | 0.888 |
| Unabhängiger Holdout (160) | 0.875 | 0.765 |

## Experimente

### E1 — Heading-Token-Rerank für alle Produkte (unscoped, englisch) — verworfen

Hypothese: In ungescopten englischen Fragen erhalten nur IBM- und
PostgreSQL-Kandidaten den Heading-Overlap-Boost; korrekte Abschnitte von
Gradle/Maven/Spring/Docker/Kubernetes landen deshalb auf Rang 2–10. Flag
`kb.search.unscoped-heading-token-rerank-all-products-enabled` (Default
`false`) erweitert denselben Boost auf alle Produkte; Identifier-Fragen bleiben
durch den bestehenden Anker unverändert.

Messung (16 Sets, isolierter Home, hybrid top-10): Verbesserungen bei
clean-code (+0,100 R@10, +0,085 MRR), JUnit (+0,150 R@10, +0,078 MRR),
TypeScript (+0,050 R@10/MRR), Maven (+0,050 R@10), Gradle (+0,038 MRR), aber
Regressionen bei Docker (−0,050 R@10), PostgreSQL (−0,050 R@10, −0,018 MRR),
Spring Boot (−0,039 MRR), Kubernetes (−0,031 MRR), Cross-Product (−0,017 MRR),
deutsch (−0,004 MRR). **Verworfen:** der universelle unscoped Boost verschiebt
Abschnitte auch dort, wo Überschriften nicht die Frage tragen; die Flag wurde
entfernt.

### E2 — Heading-Token-Rerank für alle Produkte (produkt-gescoped, Koeffizient 1,0) — verworfen

Hypothese: Bei explizitem Produktfilter sind alle Kandidaten aus demselben
Produkt; der Heading-Overlap-Boost hat keinen Cross-Product-Skalenbias und
verbessert „richtiges Dokument, falscher Abschnitt“ für alle Produkte
(IBM hat ihn bereits; PostgreSQL/Spring/Gradle/JUnit/… nicht). Flag
`kb.search.scoped-heading-token-rerank-enabled` (Default `false`) wendet den
Boost auf alle Kandidaten bei `product != null` an; Identifier-Fragen bleiben
unverändert.

Messung (12 Sets produkt-gescoped, `--kb.eval.ignore-product=false`, hybrid
top-10, Basis vs. Koeffizient 1,0): Verbesserungen nur bei clean-code
(0,917 MRR), home-assistant (0,808), kubernetes (0,864), TypeScript (0,917);
deutliche Regressionen bei Docker (−0,183 MRR), JUnit (−0,182), Maven (−0,108
R@10, −0,108 MRR), Spring Batch (−0,097), Spring Boot (−0,080, R@10 −0,030),
PostgreSQL (−0,042), Gradle (−0,029), deutsch gescoped (−0,014).
**Verworfen:** Der für IBM-Langtexte getunte Koeffizient 1,0 überstimmt die
RRF-Rangdifferenzen in kurzen Web-Dokumenten.

### E2b — gleicher Mechanismus mit konservativem Koeffizienten (0,05/0,10) — verworfen

Hypothese: Ein kleiner Koeffizient nutzt Heading-Overlap nur als Tie-Breaker
nahe beieinanderliegender RRF-Scores und vermeidet die Umsortierung aus E2.
Flag `kb.search.scoped-heading-token-rerank-coefficient` (Default `0.0`).

Messung (12 gescopte Sets): Bei 0,05/0,10 blieben Verbesserungen (u. a.
Kubernetes +0,052/+0,077, Home Assistant +0,050/+0,063, TypeScript
+0,050/+0,058, Gradle +0,029/+0,031), aber Docker (−0,042/−0,017), JUnit
(−0,025/−0,025) und de-freeform (−0,002/−0,002) regressierten. **Verworfen**
als Allprodukt-Variante; nur die in beiden Läufen verbessernden Produkte
wurden in E2c allowlisted.

### E2c — Allowlist-Produkte, Koeffizient 0,10 — auf dem Holdout verworfen

Allowlist (aus E2b): `clean-code`, `gradle`, `home-assistant`, `kubernetes`,
`postgresql`, `spring-boot`, `typescript`. Messung auf denselben 12 gescopten
Sets (hybrid top-10):

| Set | Basis R@10/MRR | E2c R@10/MRR | dMRR |
|---|---:|---:|---:|
| spring-boot-scoped | 1.000/0.8460 | 1.000/0.8535 | +0.0076 |
| gradle-scoped | 1.000/0.7375 | 1.000/0.7681 | +0.0306 |
| junit-scoped | 1.000/0.9500 | 1.000/0.9500 | 0.0000 |
| typescript-scoped | 1.000/0.8833 | 1.000/0.9417 | +0.0583 |
| maven-scoped | 1.000/0.8000 | 1.000/0.8000 | 0.0000 |
| docker-scoped | 1.000/0.9417 | 1.000/0.9417 | 0.0000 |
| kubernetes-scoped | 1.000/0.8167 | 1.000/0.8933 | +0.0767 |
| clean-code-scoped | 1.000/0.8500 | 1.000/0.8558 | +0.0058 |
| postgresql-scoped | 1.000/0.8500 | 1.000/0.8583 | +0.0083 |
| de-freeform-scoped | 1.000/0.7494 | 1.000/0.7494 | 0.0000 |
| spring-batch-scoped | 1.000/0.9652 | 1.000/0.9652 | 0.0000 |
| home-assistant-scoped | 1.000/0.7438 | 1.000/0.8071 | +0.0634 |

Keine Dev-Regression; daraufhin einmalig auf dem eingefrorenen Holdout
gemessen (160 Fragen, explizites Goldprodukt, hybrid top-10, 303 negative
Sonden):

| Metrik | WP0-Basis | E2c | Delta |
|---|---:|---:|---:|
| Recall@1 | 0.700 | 0.744 | +0.044 |
| Recall@10 | 0.875 | 0.875 | 0.000 |
| MRR@10 | 0.765 | 0.794 | +0.029 |
| Strict R@10 / MRR@10 | 0.881 / 0.774 | 0.881 / 0.803 | 0.000 / +0.029 |
| Strict FPR (5/303) | 1.65 % | 1.65 % | 0.000 |
| Strict TPR@hit10 | 126/140 = 90.0 % | 125/140 = 89.3 % | −0.7 pp |
| `answerability-gate.sh` | GRÜN | **ROT** (exit 2) | — |

Zwölf Fragen verbesserten ihren Rang, keine verschlechterte sich. Die eine
neue False Negative ist `holdout-new-homeassistant-0716487d0b` („How does
Home Assistant handle a PM2.5 level changed event?“, Top-1 weiter
`PM2.5 level changed`, Rang 1): Der Top-5-Fenster enthielt zuvor einen
fremden Treffer mit „Home Assistant“ im Titel; E2c schob stattdessen einen
fünften Chunk des richtigen Dokuments ins Fenster, sodass die
Product-Name-Proper-Entities `Home`/`Assistant` im Strict-Gate-Fenster
fehlten.

**Verworfen:** Die vorregistrierte Akzeptanz verlangt ein grünes Strict-Gate.
Die Allowlist oder das Gate anhand des Holdouts anzupassen wäre Tuning; E2c
wurde daher vollständig zurückgebaut, der Default bleibt die WP0-Baseline.
Der offizielle Holdout-Schätzwert bleibt WP0 (0,875/0,765; Gate GRÜN).

### E3/E4 — nicht ausgeführt

Die deutsche Glossar-Abdeckung (E3) und die Produkt-Evidenz (E4) wurden nicht
mehr gemessen: Die einmalige Holdout-Bestätigung war durch E2c verbraucht;
jede weitere Default-Änderung bräuchte einen frischen unabhängigen Holdout.
Beide sowie ein Fix des Strict-Gate-Proper-Fensters (Produktname im Scope)
stehen im Backlog von `docs/plans/README.md`.

## Exit-Stand

- E1/E2/E2b/E2c auf Entwicklungs-Sets gemessen und verworfen; keine
  Produktions- oder Default-Änderung.
- Strict-Answerability-Gate der ausgelieferten WP0-Baseline bleibt GRÜN.
- Der eingefrorene Holdout wurde einmalig für den E2c-Kandidaten gemessen und
  dokumentiert; E2c verfehlte das Gate (89,3 % TPR).
- Evidenz: [`audit/implementation-next/39_wp1_retrieval_quality.md`](../../../audit/implementation-next/39_wp1_retrieval_quality.md).
- Offene Reste im Backlog; Plan archiviert.

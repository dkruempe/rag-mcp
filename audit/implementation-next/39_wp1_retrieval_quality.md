# 39 — WP1 Retrieval-Quality-Pass (2026-12-18)

**Ergebnis: alle Experimente gemessen und verworfen; keine Produktions- oder
Default-Änderung.** Der Best-Kandidat (E2c, produkt-gescopter
Heading-Token-Tiebreaker) verbesserte die Dev-Sets ohne Regression und die
Holdout-Retrieval-Metriken, ließ aber das vorregistrierte Strict-Answerability-
Gate von GRÜN auf ROT fallen. Die Änderung wurde zurückgebaut; Baseline bleibt
WP0.

## Umgebung und Vertrag

- Isolierter Eval-Home: `/home/dominik/kb-wp0-home` (Produktiv-Baseline
  `/home/dominik/kb-impl-baseline` unberührt), `.kb.lock` vor jedem Lauf
  entfernt.
- Eingefrorener Korpus: content SHA-256
  `a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`
  (6 243 Dokumente, 97 313 Chunks, 63 798 Sections, Schema 12).
- Laufvertrag: `hybrid`, top-10, snippet tokens 1000, Goldprodukt bei
  positiven Holdout-Fragen (`ignoreProduct=false`), Stichproben
  `--kb.eval.negatives=src/main/resources/eval/answerability-negatives.yaml`.
- Kein neuer Modell-/ONNX-Pfad; keine Änderung an Embedding-/Rerank-Settings.

## Experimente

### E1 — Unscoped Heading-Token-Rerank für alle Produkte (verworfen)

Flag `kb.search.unscoped-heading-token-rerank-all-products-enabled`
(Default `false`), 16 Dev-/Schutz-Sets, hybrid top-10, `ignoreProduct=true`.
Messwerte (Basis → E1, R@10/MRR):

| Set | Basis | E1 | Delta |
|---|---:|---:|---:|
| gradle-unscoped | 0.950/0.5754 | 0.950/0.6129 | +0.0375 MRR |
| spring-boot-unscoped-fixed | 0.879/0.6793 | 0.879/0.6399 | −0.0394 MRR |
| maven-unscoped | 0.800/0.6750 | 0.850/0.6800 | +0.0500 R@10 |
| docker-unscoped | 0.950/0.7897 | 0.900/0.7801 | −0.0500 R@10 |
| kubernetes-unscoped | 1.000/0.7717 | 1.000/0.7405 | −0.0312 MRR |
| junit-unscoped | 0.700/0.4742 | 0.850/0.5519 | +0.1500 R@10 |
| typescript-unscoped | 0.900/0.7767 | 0.950/0.8267 | +0.0500 R@10 |
| clean-code-unscoped | 0.650/0.6062 | 0.750/0.6917 | +0.1000 R@10 |
| unscoped-set | 0.950/0.8875 | 0.950/0.8875 | 0 |
| cross-product-unscoped | 1.000/0.4427 | 1.000/0.4253 | −0.0174 MRR |
| chunking-unscoped | 0.897/0.7802 | 0.897/0.7802 | 0 |
| ibm-unscoped | 0.901/0.7828 | 0.901/0.7828 | 0 |
| postgresql-unscoped | 0.900/0.6044 | 0.850/0.5864 | −0.0500 R@10 |
| de-freeform-unscoped | 0.800/0.5756 | 0.800/0.5717 | −0.0038 MRR |
| spring-batch-unscoped | 1.000/0.9652 | 1.000/0.9652 | 0 |
| holdout-unscoped (240, Validierung) | 0.850/0.6945 | 0.867/0.7027 | +0.0167 R@10 |

Regressionen über Toleranz bei Docker, PostgreSQL, Spring Boot, Kubernetes und
Cross-Product; verworfen, Code entfernt.

### E2 — Produkt-gescopter Heading-Token-Rerank, Koeffizient 1,0 (verworfen)

12 produkt-gescopte Sets (`--kb.eval.ignore-product=false`), Flag
`kb.search.scoped-heading-token-rerank-enabled` (Default `false`). Der für
IBM-Langtexte getunte Koeffizient verschlechterte Docker (−0,183 MRR), JUnit
(−0,182), Maven (−0,108), Spring Batch (−0,097), Spring Boot (−0,080),
PostgreSQL (−0,042), Gradle (−0,029) und de-freeform (−0,014); nur clean-code,
Home Assistant, Kubernetes und TypeScript verbesserten sich. Verworfen.

### E2b — Konservativer Koeffizient 0,05/0,10 ohne Allowlist (verworfen)

Gleicher Mechanismus, Flag `kb.search.scoped-heading-token-rerank-coefficient`
(Default `0.0`). Delta MRR@10 gegenüber Basis:

| Set | coef 0.05 | coef 0.10 |
|---|---:|---:|
| spring-boot-scoped | +0.0101 | +0.0076 |
| gradle-scoped | +0.0294 | +0.0306 |
| junit-scoped | −0.0250 | −0.0250 |
| typescript-scoped | +0.0500 | +0.0583 |
| maven-scoped | 0.0000 | 0.0000 |
| docker-scoped | −0.0417 | −0.0167 |
| kubernetes-scoped | +0.0517 | +0.0767 |
| clean-code-scoped | +0.0042 | +0.0058 |
| postgresql-scoped | 0.0000 | +0.0083 |
| de-freeform-scoped | −0.0024 | −0.0024 |
| spring-batch-scoped | 0.0000 | 0.0000 |
| home-assistant-scoped | +0.0500 | +0.0634 |

Docker/JUnit/de-freeform über Toleranz negativ; verworfen als Allprodukt-Flag.
Die sieben in beiden Läufen verbessernden Produkte wurden in E2c allowlisted.

### E2c — Allowlist, Koeffizient 0,10 (auf dem Holdout verworfen)

Allowlist: `clean-code`, `gradle`, `home-assistant`, `kubernetes`,
`postgresql`, `spring-boot`, `typescript`.

Dev-Messung (12 gescopte Sets, hybrid top-10, Basis → E2c):

| Set | Basis R@10/MRR | E2c R@10/MRR | dR@10 | dMRR |
|---|---:|---:|---:|---:|
| spring-boot-scoped | 1.000/0.8460 | 1.000/0.8535 | 0.0000 | +0.0076 |
| gradle-scoped | 1.000/0.7375 | 1.000/0.7681 | 0.0000 | +0.0306 |
| junit-scoped | 1.000/0.9500 | 1.000/0.9500 | 0.0000 | 0.0000 |
| typescript-scoped | 1.000/0.8833 | 1.000/0.9417 | 0.0000 | +0.0583 |
| maven-scoped | 1.000/0.8000 | 1.000/0.8000 | 0.0000 | 0.0000 |
| docker-scoped | 1.000/0.9417 | 1.000/0.9417 | 0.0000 | 0.0000 |
| kubernetes-scoped | 1.000/0.8167 | 1.000/0.8933 | 0.0000 | +0.0767 |
| clean-code-scoped | 1.000/0.8500 | 1.000/0.8558 | 0.0000 | +0.0058 |
| postgresql-scoped | 1.000/0.8500 | 1.000/0.8583 | 0.0000 | +0.0083 |
| de-freeform-scoped | 1.000/0.7494 | 1.000/0.7494 | 0.0000 | 0.0000 |
| spring-batch-scoped | 1.000/0.9652 | 1.000/0.9652 | 0.0000 | 0.0000 |
| home-assistant-scoped | 1.000/0.7438 | 1.000/0.8071 | 0.0000 | +0.0634 |

Keine Dev-Regression. Einmalige Messung auf dem eingefrorenen unabhängigen
Holdout (`questions-holdout-new.yaml`, 160 Fragen, explizites Goldprodukt,
hybrid top-10, 303 negative Sonden):

| Metrik | WP0-Basis | E2c | Delta |
|---|---:|---:|---:|
| Recall@1 / @5 / @10 | 0.700 / 0.856 / 0.875 | 0.744 / 0.856 / 0.875 | +0.044 / 0 / 0 |
| MRR@10 | 0.765 (0.764556) | 0.794 (0.793626) | +0.029 |
| Strict substring R@1 / @5 / @10 | 0.713 / 0.863 / 0.881 | n/a / n/a / 0.881 | R@10 0 |
| Strict substring MRR@10 | 0.774 (0.773931) | 0.803 (0.803001) | +0.029 |
| Strict FPR | 5/303 = 1.65 % | 5/303 = 1.65 % | 0 |
| Strict TPR@hit10 | 126/140 = 90.0 % | 125/140 = 89.3 % | −0.7 pp (1 TP) |
| `answerability-gate.sh` | GRÜN (exit 0) | **ROT (exit 2)** | Gate verfehlt |

12 der 160 Fragen verbesserten ihren Rang, 0 verschlechterten sich
(R@1 0.700 → 0.744). Die zusätzliche False Negative ist
`holdout-new-homeassistant-0716487d0b` („How does Home Assistant handle a
PM2.5 level changed event?“, identifier): Der Top-1 (`PM2.5 level changed`,
Doc 3790, Rang 1, `termsFound=true`) blieb unverändert; E2c verlagerte den
fünften Top-5-Treffer vom fremden Doc 1941 (Titel „How long does it take to
set up Home Assistant?“) auf einen fünften Chunk desselben richtigen Dokuments.
Das Strict-Gate prüft Proper-Entities (`Home`, `Assistant`) nur im Top-5-
Fenster (`properWindow`); damit fehlten die Produktnamen-Tokens und das Gate
meldete `entity_absent` (0.00). Die Retrieval-Verbesserung war also
ursächlich, aber das Gate-Verhalten (Produktname muss in einem Top-5-Snippet
auftauchen, obwohl der Scope das Produkt explizit nennt) ist fragil.

**Entscheidung:** Verwerfen gemäß vorregistrierter Akzeptanz (Strict-Gate muss
GRÜN bleiben). Keine Allowlist-Anpassung und keine Gate-Änderung anhand des
Holdouts (Tuning-Verbot); E2c-Code und -Config wurden entfernt, Defaults sind
wieder WP0. Der offizielle Holdout-Schätzwert bleibt die WP0-Baseline
(0.875/0.765, Gate GRÜN).

## Nicht ausgeführt / Backlog

- E3 (deutsche Glossar-Abdeckung) und E4 (Produkt-Evidenz) wurden nicht mehr
  gestartet, weil die einmalige Holdout-Bestätigung durch E2c verbraucht war und
  jede weitere Default-Änderung einen frischen unabhängigen Holdout bräuchte.
- Offener Punkt: Strict-Gate-Proper-Fenster für Produktnamen im expliziten
  Scope auf Dev-Sets untersuchen; danach E3/E4 erneut messen und mit frischem
  Holdout bestätigen. Eintrag im Backlog von `docs/plans/README.md`.

## Verifikation

- Dev-Eval-Läufe: 16 Sets E1, 12 Sets je E2/E2b (0.05/0.10)/E2c, ein
  Holdout-Lauf; alle `--kb.mode=eval --kb.eval.mode=hybrid --kb.eval.top-k=10`.
- `answerability-gate.sh` auf dem Holdout: E2c exit 2 / ROT; WP0-Basis exit 0 /
  GRÜN.
- Code-Rückbau: `src/main/java/**`, `src/main/resources/application.yml` und
  `src/test/java/**` sind auf HEAD `a11422b`; nur Doku/Audit-Artefakte bleiben
  uncommitted.
- `mvn -B -ntp verify`: exit 0, BUILD SUCCESS, 2 190 Tests, 0 Failures,
  0 Errors, 13 Skipped, PMD 7.17.0 ohne Regelverstoß (nur Warnungen).
- `scripts/check-docs.sh`: exit 0, `docs check OK (402 markdown files)`;
  `scripts/check-anchors.sh`: exit 0, `anchor check OK (16 linked files, 445
  anchors)`; `scripts/check-eval-fixtures.sh`: exit 0, 41 YAML-Sets identisch;
  `scripts/check-holdout.sh`: exit 0, beide Holdout-Hashes OK;
  `scripts/holdout-independence-check.py`: exit 0, 160 eindeutige Fragen,
  0 ID/Text-Überlappung; `scripts/check-test-count.sh`: exit 0, 2 190 Tests.

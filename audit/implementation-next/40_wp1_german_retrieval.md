# 40 — WP1 German Retrieval (2026-12-19)

**Ergebnis: Angenommen.** Deutsche Glossar-Erweiterung und Imperativ-Verben verbessern
die freie deutsche Retrieval-Messung signifikant ohne Baseline-Regression.

## Änderungen

### Glossar (seed-term-alias.sql)
Neue Einträge für freie deutsche Fragen:
- `port` / `hafen` → `server.port` (spring-boot + global)
- `konfigurationswerte` → `externalized configuration` (spring-boot)
- `integrationstest` → `@SpringBootTest`, `spring boot test` (global)
- `flatfile` → `FlatFile` (spring-batch + global)
- `kopierte datenstruktur` → `COPY` (cobol + global)
- `sortierbereich` → `sort heap` (db2 + global)

### ProductScope
Deutsche Imperativ-Verben als starke Signale:
`starte`, `starten`, `startest`, `beende`, `beenden`, `erstelle`, `erstellen`,
`lösche`, `löschen`, `öffne`, `öffnen`, `schließe`, `schließen`, `prüfe`,
`zeige`, `konfiguriere`, `aktiviere`, `deaktiviere`.

## Messung

Dataset: `questions-de-freeform.yaml` (35 Fragen, hybrid, top-10, `ignoreProduct=true`)

| Metrik | Baseline | WP1 | Delta |
|---|---:|---:|---:|
| Recall@1 | 0.486 | 0.571 | +0.085 |
| Recall@5 | 0.771 | 0.857 | +0.086 |
| Recall@10 | 0.800 | **0.914** | +0.114 |
| MRR@10 | 0.576 | **0.667** | +0.091 |
| Scope FP | 2/35 (5.7 %) | **1/35 (2.9 %)** | −1 FP |
| p95 Latenz | 196 ms | 185 ms | keine Regression |

Ziel (≥ 0.85 / 0.65) **erreicht**.

## Protektions-Sets (keine Regression)

Alle 15 protektierten Dev-Sets unverändert oder verbessert:
- IBM unscoped/scoped, Spring Boot, PostgreSQL, Spring Batch, Chunking,
  Cross-product, Mixed, Gradle, Maven, Docker, Kubernetes, JUnit,
  TypeScript, Clean Code, Unscoped-set.

## Answerability Gate

Strict Gate: **GRÜN** (FPR 1.98 %, TPR@hit10 90.0 %).

## Entscheidung

**Angenommen.** Code und Config verbleiben als Default. Audit-Report 40 dokumentiert
die Evidenz.
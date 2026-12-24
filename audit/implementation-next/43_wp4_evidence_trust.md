# 43 — WP4 Evidence Trust: Stratified Answerability Gate (2026-12-19)

**Ergebnis: Angenommen.** Der Strict-Gate prüft die FPR jetzt zusätzlich je Produkt
(`byProduct`) und Sprache (`byLang`). Alle Holdout-Buckets bleiben grün; kleine
Buckets werden als `INFO` ausgewiesen, nie als Blocker.

## Ausgangsbefund

Audit 34 (Evidence Trust Remediation) empfahl, die globale FPR-Schwelle nicht als
einzige Absicherung zu verwenden: Ein Produkt- oder Sprachbucket kann die Schwelle
deutlich überschreiten, während die Gesamt-FPR durch andere Buckets verdeckt unter
10 % bleibt.

## Änderungen

### `scripts/answerability-gate.sh`

- Liest `byProduct` und `byLang` aus `answerability.json`.
- Neue Schwelle `KB_ANSWERABILITY_MIN_BUCKET_PROBES` (Default `20`). Buckets mit
  mindestens 20 Probes müssen `KB_ANSWERABILITY_MAX_FPR` einhalten (sonst `ROT`,
  Exit 2). Kleinere Buckets werden als `INFO` berichtet und blockieren nie.
- Die bestehende aggregierte Strict-Zeile (`FPR <= 10 %`, `TPR >= 90 %`,
  `--rule=strict`) bleibt unverändert maßgeblich; Buckets decken zusätzlich
  versteckte FPR-Spitzen auf.
- Validiert die neue Umgebungsvariable als Ganzzahl.

### `scripts/answerability-gate-selftest.sh`

Drei neue Fälle mit injizierten Buckets:

| Fall | Erwartung | Ergebnis |
|---|---|---|
| Bucket-FPR grün (`db2` 30 Probes / 2 FP, `de` 25 / 0) | Exit 0 | PASS |
| Bucket-FPR 13,3 % (`db2` 30 Probes / 4 FP) | Exit 2 | PASS |
| Kleiner Bucket (`db2` 3 Probes / 2 FP) | Exit 0 (`INFO`) | PASS |

Selftest gesamt: `answerability-gate-selftest: alle Fälle grün` (Exit 0).

## Messung auf dem unabhängigen Holdout

Lauf `/tmp/opencode/final-holdout` (160 Fragen, unabhängig, Strict-Regel):

| Metrik | Wert | Schwelle | Status |
|---|---:|---:|---|
| FPR | 2,0 % (6/303) | ≤ 10 % | OK |
| TPR | 90,0 % (126/140) | ≥ 90 % | OK |
| Precision | 95,5 % | — | — |

Bucket-Stratifizierung (Schwelle nur ab 20 Probes):

| Bucket | Probes | FP | FPR | Status |
|---|---:|---:|---:|---|
| `byProduct cics` | 34 | 0 | 0,0 % | OK |
| `byProduct cobol` | 29 | 0 | 0,0 % | OK |
| `byProduct db2` | 29 | 0 | 0,0 % | OK |
| `byProduct db2-luw` | 1 | 0 | 0,0 % | INFO |
| `byProduct spring-batch` | 1 | 0 | 0,0 % | INFO |
| `byProduct spring-boot` | 49 | 0 | 0,0 % | OK |
| `byProduct unscoped` | 130 | 5 | 3,8 % | OK |
| `byProduct zos` | 30 | 1 | 3,3 % | OK |
| `byLang de` | 40 | 0 | 0,0 % | OK |
| `byLang en` | 263 | 6 | 2,3 % | OK |

Gate: **GRÜN** (Exit 0). Keine Änderung an Retrieval, Ranking oder Answerability.

## Entscheidung

Angenommen. Die Stratifizierung ist rückwärtskompatibel (alte Läufe ohne Buckets
erzeugen keine Bucket-Tabelle), blockiert nur ausreichend große Stichproben und
ist im Selftest sowie im echten Holdout belegt. Details und Befehle in
`scripts/answerability-gate.sh`, `scripts/answerability-gate-selftest.sh` und
`docs/DEVELOPMENT.md`.

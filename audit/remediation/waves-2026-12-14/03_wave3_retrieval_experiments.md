# Wave 3 — IBM Retrieval Optimierung (kontrolliert & gemessen)

**Datum:** 2026-12-14 (UTC 2026-12-14T21:54Z–22:17Z)
**Messkorpus:** `/home/dominik/kb-audit-home`, Fingerprint
`97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`
(identisch für alle Dev-/Holdout-Läufe; `./data` unberührt)
**Ergebnis: PASS (Experimente) + Default-Aktivierung von A** — Ziel 0,90/0,75 bleibt offen, aber gemessener Netto-Gewinn inkl. Holdout.

---

## 1. Ausgangsanalyse (34 Recall-Misses / 37 Rang-Verluste)

Quelle: `audit/remediation/final-acceptance/retrieval_error_analysis.csv` (162 IBM-Fragen,
unscoped, hybrid top-10) neu ausgewertet.

| Kategorie | Anzahl |
|---|---:|
| Ranking Failure (Top-10, Rang > 1) | 37 |
| Produkt-/Versionsambiguität (kein Commit) | 15 |
| Dokument-/Section-Mapping | 13 |
| Ranking Failure (Rang 11–50, Top-10-Cut) | 6 |
| Candidate Generation Failure | 0 |

Evidenz-Potenzial für einen Soft-Boost (Gold-Produkt in Evidenz-Top-2):

| Bedingung bei den 34 Misses | Anzahl |
|---|---:|
| Gold-Produkt in Evidenz-Top-1 | 16 |
| Gold-Produkt in Evidenz-Top-2 | **23** |
| Gold in Top-2 **und** Evidenz `WEAK`/`AMBIGUOUS` | **21** |
| Gold in Top-1 **und** Evidenz `WEAK`/`AMBIGUOUS` | 14 |
| Evidenz `NONE` (keine informativen Terme) | 5 |
| Evidenz `CLEAR`, aber falsche/zu strenge Section (2) | 2 |

Damit ist Hypothese A (Soft-Boost bei WEAK/AMBIGUOUS) die direkteste Hebelmaßnahme;
B ändert die Evidenz selbst, C nur den Section-Boost.

## 2. Experimentdesign

Jedes Experiment testet **eine** Hypothese; alle Parameter als sichtbare,
dokumentierte Konfigurationsschalter (Default vor der Entscheidung aus):

| ID | Hypothese | Schalter | Wert |
|---|---|---|---|
| A | Weicher Top-Produkt-Boost bei WEAK/AMBIGUOUS (Top-2, proportional zur Evidenz) | `kb.search.evidence-soft-boost-weight`, `...-top-n` | 0.50 / 2 |
| B | Zusätzliche Title/Heading-Termstatistik in `ProductEvidence` | `kb.search.product-evidence-heading-weight` | 1.0 |
| C | Section-Ranking: nur Leaf-Heading statt gesamtem Heading-Pfad | `kb.search.heading-token-leaf-only` | true |

Messung immer: `hybrid`, `top-k=10`, `--kb.eval.ignore-product=true`, identischer
Fingerprint. Sets: IBM 162 unscoped, Mixed 20, Deutsch 35, Cross-product 8,
Spring Boot 33, Spring Batch 23. Der Holdout wurde **nicht** zum Tuning genutzt.

## 3. Messergebnisse Dev-Sets (Recall@10 / MRR@10)

| Set | Baseline | A (0.50/2) | B (heading 1.0) | C (leaf-only) |
|---|---:|---:|---:|---:|
| IBM 162 unscoped | 0,790 / 0,632 | **0,802 / 0,651** | 0,796 / **0,663** | 0,790 / 0,625 |
| Mixed 20 | 0,950 / 0,850 | 0,950 / **0,888** | 0,950 / 0,850 | 0,950 / 0,798 |
| Deutsch 35 | 0,657 / 0,493 | 0,657 / **0,507** | 0,629 / 0,478 | 0,657 / 0,485 |
| Cross-product 8 | 0,750 / 0,363 | 0,750 / 0,364 | 0,750 / 0,363 | 0,750 / 0,363 |
| Spring Boot 33 | 0,879 / 0,697 | 0,879 / 0,679 | 0,848 / 0,667 | 0,879 / 0,697 |
| Spring Batch 23 | 0,957 / 0,922 | 0,957 / 0,922 | 0,913 / 0,878 | 0,957 / 0,922 |

**Deltas (R/M):**

| Set | A | B | C |
|---|---:|---:|---:|
| IBM unscoped | **+0,012 / +0,019** | +0,006 / +0,030 | 0 / −0,007 |
| Mixed | 0 / **+0,038** | 0 / 0 | 0 / **−0,053** |
| Deutsch | 0 / +0,014 | **−0,029 / −0,014** | 0 / −0,008 |
| Cross-product | 0 / +0,001 | 0 / 0 | 0 / 0 |
| Spring Boot | 0 / **−0,018** | **−0,030 / −0,030** | 0 / 0 |
| Spring Batch | 0 / 0 | **−0,043 / −0,044** | 0 / 0 |

## 4. Holdout-Bestätigung für A (eingefroren)

Nach dem Einfrieren von A (`weight=0.50`, `top-n=2`) wurde der Holdout genau einmal
bestätigend gemessen (240/240 gültig, gleicher Fingerprint, Holdout-SHA unverändert
`a7b26905…27e57a`):

| Set | Baseline | A | Delta |
|---|---:|---:|---:|
| Holdout 240 unscoped Recall@10 | 0,7583 | **0,7667** | **+0,0083** |
| Holdout 240 unscoped MRR@10 | 0,6029 | **0,6184** | **+0,0155** |

Zusätzlich Default-Verifikation nach Aktivierung (ohne Flags): IBM 162 unscoped
**0,8025 / 0,6509**, womit der Default-Schalter korrekt greift. Putzmittel: `p95` auf
Audit-Home ist Einzelmessung (Warmup/Cache), nicht als Latenzvergleich zu lesen.

## 5. Entscheidungsmatrix

| Hypothese | Wirkung | Risiko / Cross-Produkt | Holdout | Entscheidung |
|---|---|---|---|---|
| **A Soft-Boost 0.50 Top-2** | IBM +0,012 R / +0,019 M; Mixed/German MRR positiv; 3 Misses gefixt, 1 neuer Miss (`db2-sql-rename` 5→0) | Spring-Boot-MRR −0,018 (2 Rangwechsel: `profile-specific-files` 1→3, `metrics-registry` 1→3, dafür `de-placeholders` 4→1; Recall unverändert); Cross/Spring Batch unverändert | **+0,008 / +0,016** | **als Default aktiviert** (konfigurierbar, dokumentiert, 0 deaktiviert) |
| B Heading-Stats 1.0 | IBM MRR +0,030, aber Recall-Gewinn klein | Regression Deutsch −0,029, Spring Boot −0,030, Spring Batch −0,043 | nicht gemessen (verworfen) | **nicht aktiviert** (Opt-in-Forschungsschalter bleibt default 0) |
| C Leaf-Only | keinerlei Recall-Gewinn | Mixed MRR −0,053, IBM MRR −0,007 | nicht gemessen (verworfen) | **nicht aktiviert** (default false) |

**Aktivierung:** `evidence-soft-boost-weight` Default **0.50**, `evidence-soft-boost-top-n`
Default **2** in `KbProperties.Search` und `application.yml`; per Env/Flag abschaltbar
(`KB_SEARCH_EVIDENCE_SOFT_BOOST_WEIGHT=0`). B/C bleiben default aus und sind keine
versteckten Defaults.

## 6. Aktualisierte Fehleranalyse (nach A)

Neue Datei: `audit/remediation/waves-2026-12-14/03_retrieval_errors_after_A.csv`
(68 nicht-optimale Fragen: 32 Misses, 36 Rang-Verluste).

- **Neu gefixt durch A:** `cics-async-start-retrieve` (Miss → Rang 8),
  `cobol-ident-string` (Miss → Rang 1), `db2-cmd-load` (Miss → Rang 4).
- **Neu verloren durch A:** `db2-sql-rename` (Rang 5 → Miss).
- **Netto:** 130/162 Recall (0,8025), MRR 0,6509; strict 0,7840/0,6370.
- **Verbleibende Hauptgruppen:** weiterhin Produkt-/Versionsambiguität und
  Section-Mapping; 5 `NONE`-Fälle (keine informativen Terme) und die zwei
  `CLEAR`-aber-falsche-Section-Fälle (`cics-define-file`, `cics-de-racf`) bleiben offen,
  weil der Soft-Boost nur die Produktverteilung, nicht das Section-Ranking adressiert.
- Das Ziel 0,90/0,75 bleibt offen; die verbleibende Lücke ist überwiegend
  Produktneutralität/section mapping/Korpusgrenzen, kein Kandidatenabrufproblem.

## 7. Tests / Verifikation

- Neue/erweiterte Tests: `BatchRepositoryConfigurationTest` (2, Derby frisch/legacy),
  `ProductEvidenceTest` (+1 Heading-Blend), `HeadingTokenRerankTest` (+1 Leaf-Only).
- `mvn -B -ntp test`: **2041 Tests, 0 Failures, 0 Errors, 13 Skipped, BUILD SUCCESS**;
  `README.md`/`AGENTS.md` Testzahl auf 2041 aktualisiert; `check-test-count.sh` OK.
- `check-docs.sh`: OK (175 Markdown-Dateien); `check-anchors.sh`: OK.
- Neues Jar: `target/kb.jar` SHA-256 `405204e1742299bc994243d5fcbf8725c43625416171c2f185891ddb882a28e8`.

**Wave 3 abgeschlossen — weiter zu Wave 5 (Abschlussbericht).**

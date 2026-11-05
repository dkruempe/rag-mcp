---
status: active
updated: 2026-11-05
supersedes: []
---

# Plan: Answerability-Gate präzisieren

**Bezug:** [Dokumentations-Hub](../README.md) · [SEARCH.md](../SEARCH.md) ·
[Entscheidung 2026-10-31](../decisions/2026-10-31-answerability.md) ·
[Answerability-Plan 2026-10-30](2026-10-30-answerability.md) ·
[Suchqualität 2026-11-01](2026-11-01-search-quality.md) ·
[Potenzialanalyse P1](2026-11-02-potenzialanalyse.md)

**Ziel:** Falsche `answerable=true`-Urteile senken, ohne echte Antworten zu
verlieren. Primärziel: **FPR ≤ 10 % bei TPR ≥ 90 %** auf einem frischen,
unberührten Holdout. Stretch: **FPR ≤ 5 % bei TPR ≥ 90 %**. Kosten pro Query
bleiben im Millisekundenbereich; Ranking und Default-Modus ändern sich nicht.

## 1. Ausgangslage

### 1.1 Gemessener Stand

| Gate | FPR | TPR | Anmerkung |
|---|---:|---:|---|
| `v1` | 27,7 % | 91,3 % | reine Coverage |
| `mixed` (Default) | **14,3 %** | **91,2 %** | v1 + Identifier-/Phrasenregeln |
| `v2` | 5,0 % | 75,0 % | zu teuer an TPR |
| `calibrated` @0,9091 | 0,7 % | 40,6 % | 10:1-Kostenschwelle, zu konservativ |
| `calibrated` @0,6375 | 5,0 % | 80,0 % | bester Punkt bei FPR ≤ 5 %, TPR-Ziel verfehlt |

Quellen: [SEARCH.md](../SEARCH.md#answerability-messung),
[Suchqualität 2026-11-01](2026-11-01-search-quality.md#8-umsetzungsstand-2026-11-01).
Die 300 Sonden sind **Regressionsschutz, kein Trainingsset**.

### 1.2 Was das Gate heute leistet

- Es bewertet nur die **Evidenz der ersten fünf reachable Chunks**, nicht die
  ganze Seite: `top_k`/`offset` dürfen das Urteil nicht kippen.
- Es gibt harte Regeln (Identifier fehlt, Command-Phrase fehlt,
  Produkt-Mismatch) und eine Coverage-Schwelle.
- `confidence` ist außer im `calibrated`-Modus **kein kalibriertes
  Wahrscheinlichkeitsmaß**.
- Online sind 15 108 Urteile geloggt (`answerable_rate` 72,8 %, Stand
  2026-11-05). Das ist eine Verteilung, **keine Genauigkeit**.

### 1.3 Hauptdiagnose

Die verbleibenden False Positives sind überwiegend **lexikalische Near-Misses**:
Die Frage nennt eine Entität, Eigenschaft, Version oder ein Kommando, das im
Korpus nicht vorkommt; die umgebenden Wörter matchen aber gut. Reine
Coverage-Senkung verliert dagegen echte deutsche und COBOL-Fragen. Deshalb:
**harte Negativ-Signale + kalibrierte Prosa-Entscheidung**, nicht eine global
strengere Schwelle.

### 1.4 Warum ein neuer Holdout nötig ist

Die 300 Sonden wurden über mehrere Runden zur Entwicklung von v2, mixed und des
kalibrierten Modells benutzt. Sie sind als **Diagnose und Regression** weiter
wertvoll, aber nicht mehr unabhängig genug für ein „Ziel erreicht“-Urteil.
Dieser Plan baut deshalb einen frischen Holdout und trainiert/tunt **nicht**
darauf.

## 2. Entscheidungsregel

```text
min_tau  E[cost] = c_FP · (1 − π) · FPR(tau) + c_FN · π · FNR(tau)
```

- `π` = Anteil beantwortbarer Traffic-Queries; aus gelabelter Stichprobe,
  nicht aus `answerable_rate` ableiten.
- Standard-Kostenverhältnis: **c_FP : c_FN = 3 : 1** (falsches Zitat teurer als
  ein zusätzliches „prüfe selbst“). Sensitivität: 10:1 und 30:1.
- Ein Kandidat ersetzt `mixed` nur, wenn er auf dem Holdout **FPR ≤ 10 % bei
  TPR ≥ 90 %** erreicht **und** die erwarteten Kosten bei 3:1 mit
  Bootstrap-95%-CI unter `mixed` liegen.
- Wird das TPR-Ziel nur durch TPR-Verlust erreicht, bleibt `mixed` Default.

## 3. Nicht-Ziele

- Kein Passage-Rerank-/`deep`-Ausbau; Support@1 ist eine andere Metrik.
- Keine Query-Übersetzung, kein LLM-Judge im Antwortpfad.
- Keine Änderung am Retrieval-Ranking, an Embeddings oder am Index.
- Keine neue Schwelle, die ausschließlich auf den 300 Sonden optimiert wird.
- Kein Default-Wechsel ohne Shadow-Lauf und Holdout-Report.

## 4. Arbeitspakete

### WP-0 — Baseline einfrieren und Sonden revalidieren (1 Tag)

**Ziel:** Eine reproduzierbare Baseline auf dem heutigen Korpus, inklusive
FPR/TPR pro Gate und pro Sondenkategorie.

**Scope:**
- Eval auf einer **Kopie** des Live-Homes (nicht auf `./data`, `serve` läuft):
  ```bash
  KB_HOME=/tmp/kb-answerability/eval-home java -jar target/kb.jar \
    --kb.mode=eval \
    --kb.eval.file=src/main/resources/eval/questions-ibm.yaml \
    --kb.eval.mode=hybrid --kb.eval.top-k=10 \
    --kb.eval.negatives=src/main/resources/eval/answerability-negatives.yaml \
    --kb.eval.output-dir=/tmp/kb-answerability/baseline
  ```
- Für jede Regel `v1`, `v2`, `mixed`, `calibrated` wiederholen.
- Sonden mit `-Dkb.verify.probes=true` gegen den aktuellen Index prüfen:
  Nach dem Spring-Ingest können Near-Misses beantwortbar geworden sein.
  Stale Sonden relabeln oder aus dem Regressionssatz entfernen, **nicht**
  stillschweigend weiterzählen.
- Report nach `data/eval/answerability-baseline-2026-11-05/` (gitignored);
  Kennzahlen und Korpus-Fingerprint in diesen Plan übernehmen.

**Exit:**
- Baseline-Report mit FPR/TPR, Brier, AUROC, PR-AUC und Korpus-Fingerprint.
- Jede Sonde hat einen Status `valid`, `relabeled` oder `retired` mit Grund.
- `scripts/answerability-gate.sh` existiert und schlägt bei FPR > 10 % oder
  TPR < 90 % fehl (Exit 2), mit `--allow-corpus-drift` als bewusstem Override.

### WP-0 — Ergebnis (2026-11-05)

**Status: erledigt.** Gemessen read-only auf `KB_HOME=./data` (kein Schreibzugriff;
`serve` läuft auf einem anderen Home unter `/data`). Korpus-Fingerprint des Laufs:
35 835 Chunks, 207 Dokumente, 12 807 Sections, `derbyRev` 9436,
Index-Generation 180, `indexUpdatedAt` 2026-11-05T21:07:06Z, Schema 7,
`multilingual-e5-base` + `mmarco-mMiniLMv2-L12-H384-v1` (nur `spring-batch`).

Paired-Messung (300 Sonden + 159 IBM-Gold mit Top-10-Treffer, Hybrid):

| Gate | TP | FP | FN | TN | FPR | TPR | Precision |
|---|---:|---:|---:|---:|---:|---:|---:|
| `v1` | 144 | 89 | 15 | 211 | 29,7 % | 90,6 % | 61,8 % |
| `v2` | 120 | 22 | 39 | 278 | 7,3 % | 75,5 % | 84,5 % |
| `mixed` | 144 | 47 | 15 | 253 | 15,7 % | 90,6 % | 75,4 % |
| **`strict`** | **144** | **3** | **15** | **297** | **1,0 %** | **90,6 %** | **98,0 %** |
| `calibrated` | 60 | 1 | 99 | 299 | 0,3 % | 37,7 % | 98,4 % |

Kalibriertes Modell (out-of-fold): Brier 0,0762, AUROC 0,9565, PR-AUC 0,9245,
Risk-Coverage-AUC 0,3167. Bestpunkt bei FPR ≤ 5 %: Schwelle 0,6439,
FPR 5,0 %, TPR 81,1 %; 10:1-Kostenschwelle 0,9091 mit TPR 37,7 %.

**Sonden:** `-Dkb.verify.probes=true` meldet 300/300 `valid` und 0
Anker-Treffer. Drei Sonden waren nach dem Spring-Ingest stale und wurden
ersetzt (nicht relabelt): `nm-sb-09`, `nm-sb-15`, `nm-sb-47` fragen jetzt nach
erfundenen Suffix-Varianten realer Keys (`lazyInitializationMode`,
`view.suffixMode`, `poller.burstRate`). Die übrigen 297 Sonden sind `valid`; es
gibt keine `retired`-Einträge.

**Gate-Skript:** `scripts/answerability-gate.sh` liest die neue
`answerability.json`, prüft FPR ≤ 10 % / TPR ≥ 90 % (Exit 2) und vergleicht mit
`--allow-corpus-drift` bewusst gegen eine Baseline.
`scripts/answerability-gate-selftest.sh` deckt neun Exit-Fälle ab (alle grün).

**Noch offen:** WP-1 (frischer Holdout, κ ≥ 0,7), WP-2/WP-3 (Features/Modell)
und WP-4 (Shadow). Der Report liegt gitignored unter
`data/eval/answerability-baseline-2026-11-05/`.

### WP-1 — Frisches Label-Set (3–5 Tage)

**Ziel:** Entwicklungs- und Holdout-Labels, die nicht aus früheren Runden
bekannt sind.

**Scope:**
- **Dev:** 200 Queries, stratifiziert: 50 % off-corpus, 50 % near-miss;
  40 % deutsch; mindestens 30 pro Produktfamilie (db2, cics, cobol, zos,
  spring-boot, spring-batch).
- **Holdout:** 100 Queries, gleiche Stratifizierung, **erst nach dem
  Modell-Freeze** einmal ausgewertet.
- Definition unverändert: `answerable = mindestens eine der Top-5-Passagen
  nennt die gefragte Tatsache`. 20 Beispiele in `docs/ANNOTATION-GUIDE.md`.
- Zwei unabhängige Annotationen, Cohen-κ ≥ 0,7; Konflikte adjudizieren.
- Ablage: `src/main/resources/eval/answerability-dev-2026-11.yaml` und
  `answerability-holdout-2026-11.yaml`, identisch unter
  `src/test/resources/eval/` (Repo-Regel). Keine echten Nutzer-Queries
  committen; Queries werden handgeschrieben oder anonymisiert.

**Exit:**
- κ ≥ 0,7 auf Dev, Holdout versiegelt (Hash im Plan).
- Klassenverteilung und Produktabdeckung dokumentiert.
- Kein Holdout-Blick während WP-2/WP-3.

### WP-2 — Features erweitern (3–4 Tage)

**Ziel:** Signale ergänzen, die Near-Misses trennen, ohne einen zweiten
Retrieval-Pfad oder ein neues Modell einzuführen.

**Bestehende Features** (`AnswerabilityFeatures`, Reihenfolge ist Vertrag):
`idfCoverageTop1`, `idfCoverageTop5`, `rareTokenHit`, `maxCosine`,
`kendallTau`, `identifierPresent`, `german`, `queryTokens`.

**Kandidaten (maximal ~12 gesamt, jede einzeln messen):**
- `rareTokenTop1` — seltener Query-Token muss im **Top-1** stehen, nicht nur
  irgendwo im 5er-Fenster.
- `productionMatch` — erkanntes Query-Produkt == Top-1-Produkt.
- `versionMatch` — genannte Version im Top-1 vorhanden.
- `identifierAbsent` — harte Regel als Feature (für den Fall, dass die Regel
  allein zu grob ist).
- `headingCoverage` — Anteil Query-Token in `heading_path` des Top-1.
- `lexicalPassageScore` — bester `PassageLexicalScorer`-Score der Top-5
  (kein Cross-Encoder).
- `scoreMargin` — `(top1 − top2) / top1`, nur als Zusatzsignal.
- `queryType` — `identifier`, `prose`, `natural` (kategorial, one-hot).

**Regeln:**
- Keine Feature, die einen zusätzlichen Lucene-Durchlauf, eine DB-Abfrage oder
  ein Modell im Antwortpfad braucht.
- Feature-Contract versionieren: `feature.names` bleibt exakt; neue Breite →
  neuer Modell-Resource-Name (`answerability-model-v2.properties`) mit
  Fallback auf v1.
- Jede Feature nur behalten, wenn sie auf Dev die Log-Loss/Brier verbessert
  oder eine harte Regel nachweislich ersetzt.

**Exit:**
- Feature-Tests inkl. leerer Treffer, deutscher Query, Keyword-only.
- Gate-Overhead p95 ≤ 2 ms (Mikrobenchmark, 1 000 Läufe).
- Feature-Report: Ablation pro Feature auf Dev.

### WP-3 — Modell und Schwellen (3–4 Tage)

**Ziel:** Kalibrierte Prosa-Entscheidung plus harte Regeln; ein Kandidat, der
die Entscheidungsregel erfüllt.

**Scope:**
- Bestehende logistic/Platt-Pipeline nutzen (`AnswerabilityCalibrator`),
  keine neue Abhängigkeit.
- 5-fach-CV auf Dev, Schwellenwahl **nur** aus Out-of-Fold-Vorhersagen.
- Kandidaten:
  - E1: `mixed` (Baseline)
  - E2: `mixed` + `rareTokenTop1`-Regel
  - E3: `calibrated` mit 8 bestehenden Features
  - E4: `calibrated` + neue Features
  - E5: Regeln + E4 (Regeln zuerst, Modell nur für Prosa)
  - E6: per-Produkt-Schwellen — nur wenn Stratum ≥ 50 Labels und CI es trägt
- Kostenpunkte bei 3:1, 10:1, 30:1 ausweisen.
- Modell-Metadaten: Trainingsdatum, Feature-Version, Korpus-Fingerprint,
  `pi`-Schätzung, Kostenschwelle, Dev-FPR/TPR, Brier, AUROC.

**Exit:**
- Holdout wird **einmal** ausgewertet, erst nach Freeze des Kandidaten.
- Kandidat erreicht FPR ≤ 10 % / TPR ≥ 90 % auf Holdout, oder der Plan endet
  mit dokumentiertem Negativergebnis.
- Bootstrap-CI für FPR/TPR und Kostendifferenz.
- Kein Default-Wechsel in diesem Paket.

### WP-4 — Shadow-Betrieb (1–2 Wochen, parallel)

**Ziel:** Kandidat auf echtem Traffic beobachten, ohne Nutzerverhalten zu
ändern.

**Scope:**
- `mixed` bleibt aktives Gate. Kandidat wird pro Query zusätzlich berechnet
  und in `query_log` als Shadow-Spalte/Logzeile geschrieben (keine neuen
  Antwortfelder).
- Täglich aggregieren: `answerable_rate`, `p_hat`-Verteilung, Anteil
  Grenzfälle, Produkt-/Sprach-Split.
- Wöchentliche Stichprobe: 30 Queries, bei denen sich die Gates unterscheiden,
  manuell prüfen.
- Drift: CUSUM auf `p_hat` und `answerable_rate`; Alarm bei anhaltender
  Verschiebung.

**Exit:**
- Mindestens 1 000 Queries mit beiden Urteilen.
- Kein Hinweis auf Verteilungsschaden; Holdout-Ergebnis bestätigt.
- Entscheidungsvorlage mit Kostenrechnung.

### WP-5 — Auslieferung und Monitoring (1–2 Tage)

**Ziel:** Default nur nach bestandener Messung umstellen, sonst sauber
dokumentieren.

**Scope:**
- Neue Regel z. B. `mixed_v2`/`calibrated_v2`, per
  `KB_SEARCH_ANSWERABILITY_RULE` umschaltbar.
- Default-Wechsel erst nach Holdout + Shadow + Review.
- `answerability_method` und `reason` bleiben stabil; neue Reasons nur
  additiv.
- CI: `scripts/answerability-gate.sh` läuft auf der Index-Kopie; ohne Index
  wird sauber übersprungen (kein falsch-grünes Gate).
- Runbook in [OPERATIONS.md](../OPERATIONS.md): was tun bei FPR-Alarm,
  Modell-Rollback, `pi`-Neuberechnung.

**Exit:**
- Default-Entscheidung dokumentiert (neue ADR oder Update der bestehenden).
- Rollback in einem Flag, ohne Rebuild.
- `mvn -B -ntp test` und `scripts/check-docs.sh` grün.

## 5. Messplan und Gates

| Kennzahl | Baseline | Ziel | Stretch |
|---|---:|---:|---:|
| FPR (frischer Holdout) | neu messen | ≤ 10 % | ≤ 5 % |
| TPR (frischer Holdout) | neu messen | ≥ 90 % | ≥ 90 % |
| FPR (300 Sonden, Regression) | 14,3 % | nicht schlechter | ≤ 10 % |
| Erwartete Kosten 3:1 | `mixed` | niedriger, CI < 0 | – |
| Gate-Overhead p95 | ~1 ms | ≤ 2 ms | ≤ 1 ms |
| Ranking-Delta (5 Sets) | 0 | 0 | 0 |

Zusätzlich pro Stratum berichten: off-corpus/near-miss, deutsch/englisch,
Produkt, Identifier/Prosa. Ein globaler Gewinn, der deutsche Fragen oder
COBOL-Identifier kippt, gilt nicht als Erfolg.

## 6. Risiken und Gegenmaßnahmen

| Risiko | Gegenmaßnahme |
|---|---|
| Overfitting auf 300 Sonden | frischer Holdout; Dev/Test-Trennung; Feature-Ablation |
| Label-Rauschen | κ ≥ 0,7, Adjudikation, 20 Beispiele im Guide |
| Verteilungsdrift nach Ingests | Korpus-Fingerprint, Shadow, CUSUM |
| TPR-Verlust bei Deutsch/COBOL | Stratum-Gates; deutsche Schwelle nur mit Evidenz |
| `pi` falsch geschätzt | gelabelte Stichprobe statt `answerable_rate`; CI ausweisen |
| Modelldatei bricht Suche | Fallback auf v1 bei fehlender/ungültiger Datei (bestehend) |
| Gate wird zu teuer | Feature-Budget, p95-Mikrobenchmark, keine Cross-Encoder im Gate |

## 7. Reihenfolge und Aufwand

| Woche | Arbeit |
|---|---|
| 1 | WP-0 Baseline + Sonden-Revalidierung; WP-1 Labels beginnen |
| 2 | WP-1 abschließen; WP-2 Features; WP-3 erstes Modell |
| 3 | WP-3 Freeze + Holdout; WP-4 Shadow starten |
| 4–5 | Shadow auswerten; WP-5 Entscheidung/Rollout oder Negativergebnis |

Grob **3–5 Wochen**, davon 1–2 Wochen Shadow parallel. Kein Paket blockiert
`serve`; alle Messungen laufen auf einer Home-Kopie.

## 8. Offene Entscheidungen

1. **Kostenverhältnis:** 3:1 als Default (wie Decision 2026-10-31) oder
   produktspezifisch?
2. **Per-Produkt-Schwellen:** nur bei ausreichender Stratum-Größe; sonst global.
3. **Label-Herkunft:** handgeschriebene Dev-/Holdout-Queries (geplant) vs.
   anonymisierte Traffic-Queries; Letztere nur mit Freigabe.
4. **Shadow-Speicherung:** eigene Log-Zeile vs. zusätzliche Spalten in
   `query_log`; Schema-Version und Migration beachten.
5. **Deep-Kopplung:** Answerability-getriggerter Deep-Lauf bleibt ein separates
   Experiment (WP-6, optional), nicht Teil dieses Defaults.

## 9. Optionales Folgepaket (nicht in dieser Runde)

**WP-6 — Gate-getriggerte Kaskade:** Hybrid + Gate zuerst; nur bei unsicherem
Urteil (`answerable=false` oder Confidence in der Grenzzone) Passage-Rerank und
Gate erneut. Messen: Support@1, FPR/TPR, p95. Frühere Trigger über Score-Margin
und Branch-Disagreement waren negativ; Gate-Confidence ist ein anderes Signal
und muss separat belegt werden.

## 10. Ergebnisse

Wird nach WP-0 mit Baseline und nach WP-3 mit Holdout-Zahlen ergänzt.

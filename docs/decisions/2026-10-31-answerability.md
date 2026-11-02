---
status: accepted
updated: 2026-10-31
supersedes: []
---

# Entscheidung: Answerability-Gate (2026-10-31)

Phase 2 und 3 des Plans (`docs/plans/2026-10-30-answerability.md`). Grundlage sind
99 gelabelte Traffic-Queries, nicht die 300 synthetischen Sonden.

## Labels

- Zwei unabhängige Durchgänge auf denselben 99 Zeilen, abschnittsweises Urteil
  („ein Top-5-Abschnitt nennt die Sache").
- Erster Durchgang des LLM-Judges urteilte auf Dokumentebene und war falsch:
  κ = 0,650. Nach Korrektur auf Abschnittsebene: **κ = 0,831**, 7 Konflikte.
- Konflikte adjudiziert (alle 7 gegen den ersten Pass, Begründung: die
  Top-5-Headings nennen die gefragte Entität nicht, z. B. `locktimeout` →
  „Step Restart Configuration Example", `DFHCSDUP UPGRADE` → „DFHCSDUP COPY").
- Ergebnis: `data/eval/pi-labels-merged.csv`.

## π

```
π̂ = 0,667   Wilson 95 % [0,569 ; 0,752]   (66 von 99)
```

Gate-korrigiert mit TPR 0,90 / FPR 0,107 des mixed-Gates:

```
π_true ≈ (0,667 − 0,107) / (0,90 − 0,107) = 0,706
```

Einschränkung: die Stichprobe sind alte Log-Queries, unscoped wiederholt. Die
Instrumentierung aus Phase 0 füllt `product`/`answerable` erst seit dem Deploy;
eine Wiederholung in zwei Wochen ersetzt diese Proxy-Schätzung.

## Erwartete Kosten

`E = cFP·(1−π)·FPR + π·(1−TPR)`, π = 0,706:

| Gate | cFP:cFN = 3:1 | 10:1 | 30:1 |
|---|---|---|---|
| v1 | 0,306 | 0,876 | 2,507 |
| **mixed (Default)** | **0,165** | 0,385 | 1,015 |
| v2 | 0,221 | 0,324 | 0,618 |
| calibrated @0,9091 | 0,425 | 0,440 | **0,481** |
| calibrated @0,6375 | 0,183 | **0,279** | 0,556 |

## Entscheidung

**mixed bleibt Default.** Begründung:

- Bei realistischem Aufwand (falsches Zitat ≈ 3× teurer als ein zusätzliches
  „prüfe selbst") ist mixed klar optimal.
- Bei 10:1 gewinnt `calibrated@0,6375` um 0,11 — aber diese Schwelle wurde auf
  denselben Out-of-Fold-Zeilen gewählt, ist also optimistisch, und das Modell ist
  eine statische Datei ohne Driftprüfung.
- Bei 30:1 gewinnt `calibrated@0,9091`; das ist der Fall „nur mit hoher
  Sicherheit antworten", nicht der Standardfall einer technischen Doku.

Umschalten ohne Rebuild, wenn sich die Kostenlage ändert:

```bash
KB_SEARCH_ANSWERABILITY_RULE=v2          # 5 % FPR, 75 % TPR
KB_SEARCH_ANSWERABILITY_RULE=calibrated  # 0,7 % FPR, 41 % TPR (Schwelle 0,9091)
```

## Was diese Entscheidung nicht ist

- Kein Beweis, dass mixed „kalibriert" ist. `confidence` bleibt ein Evidenz-Score
  außer im `calibrated`-Modus.
- Keine Aussage über neue Traffic-Verteilung nach dem Spring-Ingest; dafür
  braucht es die Log-Spalten aus Phase 0 über ein bis zwei Wochen.
- Die 300 Sonden bleiben Regressionsschutz; sie sind kein Trainingsset.

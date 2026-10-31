# Plan: German retrieval (2026-10-31)

Ein Live-Audit meldete „Deutsch 4/10". Das ist zu pauschal, aber der Kern stimmt:
der kuratierte deutsche Eval-Satz ist gut, freie deutsche Fragen sind es nicht.

## Baseline (gemessen)

| Satz | Fragen | Recall@10 | MRR@10 |
|---|---|---|---|
| `questions-ibm.yaml`, Kategorie `de-paraphrase` | 30 | 0,967 | **0,858** |
| `questions-de-freeform.yaml` (neu) | 8 | 1,000 | **0,443** |

Der Unterschied ist der Punkt: kuratierte Fragen treffen die Glossar-Begriffe,
freie Formulierungen nicht. Recall ist hoch (alles in Top-10), das **Ranking**
ist das Problem.

Modusvergleich auf dem freien Satz (n=8, nicht belastbar):

| Modus | Recall@10 | MRR@10 |
|---|---|---|
| keyword | 0,875 | 0,598 |
| vector | 0,875 | 0,608 |
| hybrid | 1,000 | 0,443 |

Hybrid findet mehr, sortiert schlechter. Bei n=8 ist das ein Hinweis, kein
Beweis — der Satz muss größer werden, bevor an der Fusion gedreht wird.

## Umgesetzt (2026-10-31)

- Neuer Eval-Satz `questions-de-freeform.yaml` (8 Fragen, echte Formulierungen).
- Glossar: `pufferpool`/`puffer` → buffer, `aufrufen`/`rufe` → call,
  `transiente datenqueue`/`datenqueue` → transient/data queue,
  `programm` → program (zos).
- Effekt: freier Satz MRR 0,443 → **0,564** (+27 %). Kuratierter Satz unverändert
  (0,858), Gesamt-IBM unverändert 0,988/0,862.

## Phasen

**1. Freien Satz auf 30+ Fragen ausbauen (0,5 Tag, Handarbeit).**
Quelle: echte Nutzerfragen, nicht vom Agenten formuliert. Ohne das ist jede
weitere Änderung nicht messbar. Acceptance: 30 Fragen, mindestens 5 pro Produkt.

**2. Alias-Schleife (fortlaufend, billig).**
Für jede verfehlte Frage den fehlenden Begriff ergänzen, neu messen, nur
behalten wenn MRR steigt und der kuratierte Satz nicht fällt. Obergrenze: das
Glossar löst Wortlücken, keine Satzstellung.

**3. Fusion für gemischtsprachige Queries (1–2 Tage, erst nach Phase 1).**
Hypothese: der BM25-Zweig sieht deutsche Wörter, der Vektor-Zweig bettet einen
gemischten Satz ein; RRF kombiniert zwei geschwächte Ranglisten. Kandidaten:
- BM25-Gewicht für deutsche Queries senken (produktscoped),
- Heading-Boost für deutsche Queries aussetzen (getestet: +0,017 MRR, zu wenig),
- Vektor-Zweig mit rein englisch expandierter Query betreiben.
Erst mit n≥30 entscheiden.

**4. Übersetzungsschritt (3–5 Tage, der eigentliche Hebel).**
Deutsche Frage vor der Suche einmal nach Englisch übersetzen (lokales kleines
Modell, z. B. opus-mt), dann rein englisch suchen. Erwartung: freier Satz auf
das Niveau des kuratierten (MRR ≥ 0,8). Kosten: 20–50 ms pro Query, ein Modell
im Image. Guardrail: bei Übersetzungsfehler muss die Suche auf die heutige
Expansion zurückfallen, nie leer laufen.

**5. Guardrails (mit jeder Phase).**
- `de-paraphrase` (30) darf nicht unter 0,85 MRR fallen.
- Englischer IBM-Satz bleibt bei 0,988/0,862.
- Jede Änderung wird paired gemessen, nicht punktuell.

## Nicht geplant

- Kein Volltext-Index auf Deutsch (Korpus ist englisch).
- Keine zweite Vektor-Repräsentation pro Chunk (Kosten ohne belegten Nutzen).
- Keine handgeschriebenen Regeln pro Frage.

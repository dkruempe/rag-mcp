---
status: active
updated: 2026-11-02
supersedes: []
---

# Suchoptimierung: laufender Loop (ab 2026-11-01)

**Mandat:** Suche kontinuierlich verbessern, neue Lösungen prüfen, messen, verwerfen
oder ausliefern. Kein Default-Wechsel ohne Messung. Kein Deployment oder destruktives
Aufräumen ohne ausdrückliche Freigabe.

## Nordstern-Metriken

| Metrik | Aktuell | Ziel |
|---|---:|---:|
| Support@1 (99 Labels, adjudiziert) | **0,596** | ≥ 0,70 |
| Spring MRR@10 | **0,856** | ≥ 0,85 (gehalten) |
| IBM MRR@10 | 0,865 | ≥ 0,86 |
| p95 Hybrid Top-10 | 87 ms IBM / 85 ms Spring | ≤ 150 ms |
| Answerability FPR (300 Sonden) | 14,3 % | ≤ 10 % |
| Typo-Recall (11er-Set) | 0,909 (opt-in) | ≥ 0,85 mit ≤ 1/10 Falschkorrekturen |

## Laufende Experimente

| ID | Thema | Status | Worktree |
|---|---|---|---|
| W17 | Passage-Rerank-Kaskade (Top-5 × 2 Passagen, jina-tiny) | **gemessen**: Support@1 0,202 → 0,505, p50/p95 279/365 ms | `w17-passage-cascade` |
| W18 | Auto-Correct-Guard gegen Falschkorrekturen | **gemessen**: 0/10 Falschkorrekturen, aber 10/11 hilfreiche Korrekturen verworfen → bleibt aus | `w18-autocorrect-guard` |
| W19 | Cascade-Performance (Batching, Tokenizer, Threads) | **gemessen**: Score-p95 276 ms, Gesamt-p95 357 ms; Stretch 150 ms mit diesem Modell nicht erreichbar | `w19-cascade-perf` |
| W20 | Passage-Rerank produktiv, Flag `kb.search.passage-rerank.enabled=false` | **integriert**, Produktionsparität 99/99, Support 0,505, Default aus | `w20-passage-prod` |
| W21 | Conditional Trigger über Top-1/Top-2-Margin | **gemessen**: Margin anti-korreliert; 0,05 spart 25 % Scoring, kostet 6,1 pp Support | `w21-conditional-rerank` |
| W22 | Conditional Trigger über BM25-/Vektor-Uneinigkeit | **gemessen**: jede Einsparung kostet Support; verworfen | `w22-disagreement-trigger` |
| W23 | Entscheidung `mode=deep` vs. global vs. Flag aus | offen, siehe `DECISION-PASSAGE-RERANK.md` | – |
| W16 | Passage-Rerank Volltest | **gemessen**: Support 0,232 → 0,596, p95 4,4 s | `w16-passage-rerank` |

## Entscheidungslog

- **2026-11-01:** Auto-Scope Default an (Spring unscoped 0,727 → 0,909 Recall).
- **2026-11-01:** Navigation-/Appendix-Penalty 0,5 + Gold-Hygiene; Spring MRR 0,795 → 0,856.
- **2026-11-01:** Passage-Rerank Volltest stark (+36,4 pp Support@1), aber p95 4,4 s → Kaskade.
- **2026-11-01:** Support-Rate nach Cleanup: LLM 0,798, Mensch 0,646, Persona-B 0,606, adjudiziert 0,596. LLM überschätzt (kappa 0,535); Persona-B vs Mensch kappa 0,828.
- **2026-11-01:** Passage-Rerank-Kaskade: Support@1 0,202 → 0,505, p50/p95 279/365 ms. Qualitäts-Gate erreicht, Latenz-Gate knapp verfehlt.
- **2026-11-01:** Auto-Correct-Guard: Falschkorrekturen 4/10 → 0/10, aber nur 1/11 hilfreiche Korrekturen übernommen. Kein Default-Wechsel; Guard bleibt als Sicherheitsnetz, Feature bleibt opt-in.
- **2026-11-02:** Cascade-Performance: überlappende ONNX-Batches + Spin aus + Vollbatch-Warmup. Strikt Score-p95 276 ms, Gesamt-p95 357 ms, Qualität unverändert (53/99, 946 Passagen). Stretch 150 ms ist mit jina-tiny auf 4 Kernen rechengebunden nicht erreichbar. Nächste Entscheidung: Deep-Mode opt-in (357 ms) statt Default.
- **2026-11-02:** Passage-Rerank produktiv hinter `kb.search.passage-rerank.enabled=false` integriert (kein MCP-Schema-Change, Default unverändert). Modell-Gate gefixt (`available()` hängt nicht mehr an `kb.rerank.enabled`); danach Produktionsparität 99/99 mit dem Harness, Support 0,505 gilt auch für den echten Pfad.
- **2026-11-02:** Conditional Trigger über Score-Margin verworfen: Die Marge ist anti-korreliert mit dem Rerank-Nutzen (0,02 spart 48 Queries, kostet 16,2 pp Support). Nächstes Signal: BM25-/Vektor-Uneinigkeit (W22).

## Nächste Kandidaten (nach W17/W18)

1. **Kaskade ausliefern** falls p95 ≤ 300 ms und Support@1 ≥ 0,50; sonst Deep-Mode.
2. **Answerability-Gate:** Produkt-Prior, bessere Features; Ziel FPR ≤ 10 % bei TPR ≥ 90 %.
3. **Passage-Level Answer Selection** ohne Cross-Encoder: lexikalischer Scorer + Satzposition.
4. **Query Understanding:** Produkt-/Intent-Erkennung für ungescopte Fragen (Spring ohne „Spring“ im Text).
5. **Korpus-Qualität:** Navigationseiten beim Ingest entfernen, Appendix als Nachschlagewerk.
6. **Online-Flywheel:** `kb_stats`-Zero-Hit-Rate wöchentlich prüfen, Top-Queries ins Glossar/Eval.
7. **Deutsch:** Offline-Übersetzungs-Cache + Phrasentabelle, falls priorisiert.

## Guardrails

- Host: Intel Xeon 4 Kerne, 32 GB, kein AVX-512. Maven und Eval serialisieren
  (`flock /tmp/opencode/kb-mvn.lock`), ONNX-Threads 2, Batch 8.
- Jede Änderung: gezielte Tests, dann voller Lauf, dann Eval-Gate.
- Flags bleiben aus, bis die Messung den Default rechtfertigt.
- `data/` ist lokal; Reports und Labels werden nicht committet.

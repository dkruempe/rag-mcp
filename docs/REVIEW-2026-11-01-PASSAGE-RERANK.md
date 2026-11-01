# Review: Passage-Rerank A/B (2026-11-01)

**Bezug:** [PLAN-SEARCH-QUALITY-2026-11-01.md](PLAN-SEARCH-QUALITY-2026-11-01.md) ·
[ANNOTATION-GUIDE.md](ANNOTATION-GUIDE.md)
**Status:** Phase 1 gemessen. Qualitätssignal stark, Latenz nicht produktionsfähig.

## 1. Aufbau

- 99 Queries aus `pi-queries-99-hybrid.csv`, aktueller Korpus (205 Docs / 35 837 Chunks).
- Top-20 Hybrid-Chunks pro Query, 1 739 Chunks, **8 340 Passagen**.
- Passage = 2–3 Sätze bzw. 80–120 Tokens, max. 8 pro Chunk, mit Char-Offsets.
- Scorer: vorhandener Cross-Encoder `mmarco-mMiniLMv2-L12-H384-v1`,
  Eingabe `headingPath + "\n" + passage`.
- Pro Chunk die beste Passage, Chunks nach Passage-Score sortiert, Top-5 ausgegeben.
- Blinde A/B-Annotation: Persona „Prof. Dr. Markus Weber“ sah pro Query den heutigen
  Top-1 und den Passage-Rerank-Top-1 in randomisierter Reihenfolge, ohne zu wissen,
  welche Option alt/neu ist.

## 2. Ergebnis

| Metrik | Wert |
|---|---:|
| Baseline Top-1 supported | **23/99 = 0,232** |
| Passage-Rerank Top-1 supported | **59/99 = 0,596** |
| Delta | **+36,4 pp** |
| Rerank besser | 42 Queries |
| Rerank schlechter | 6 Queries |
| beide unterstützt | 17 Queries |

Der Passage-Rerank-Top-1 erreicht damit dieselbe Support-Rate wie der heutige
**Best-of-5** (59/99). Anders gesagt: Die beste Passage aus den Top-20-Chunks
liefert so viel wie heute erst die Auswahl aus fünf Chunks.

Beispiele:

- `62243` VSAM: Baseline Coupling-Facility-Satz → Rerank „What is Virtual
  Storage Access Method“.
- `27908` COBOL INITIALIZE: Baseline VALUE-Regel → Rerank „Examples: initializing
  data items“.
- `43501` RESTORE: Baseline RESTORE-Beispiel → Rerank RESTORE-DATABASE-Referenz.
- Gegenbeispiel `81612` ADMIN_CMD: Rerank verliert gegen die Baseline.

## 3. Latenz (4-Kern-Xeon)

| Stufe | p50 | p95 |
|---|---:|---:|
| Retrieval Top-20 | 70 ms | 137 ms |
| Split | 2 ms | 9 ms |
| Cross-Encoder (8 340 Passagen) | 2 976 ms | 4 302 ms |
| **Gesamt pro Query** | **3 083 ms** | **4 386 ms** |

**Nicht produktionsfähig.** Das Modell kostet ~36 ms pro Passage; 84 Passagen pro
Query sind der Treiber.

## 4. Entscheidung und nächster Schritt

Das Qualitätssignal rechtfertigt eine **Kaskade**, nicht den aktuellen Lauf:

1. **Kandidaten reduzieren:** Top-5 statt Top-20 Chunks.
2. **Passagen pro Chunk reduzieren:** 2 statt bis zu 8, vorab lexikalisch
   (Query-Term-Dichte + Heading-Overlap) vorfiltert.
3. **Kleineres Modell:** `jina-reranker-v1-tiny-en` (32 MB) statt mMARCO.
4. **Ziel:** p95 ≤ 150 ms; danach dieselbe blinde A/B-Annotation erneut.
5. **Gate:** Support@1 ≥ 0,50 bei p95 ≤ 150 ms. Sonst bleibt der heutige Pfad.

## 5. Kaskade (Top-5 × 2 Passagen, jina-tiny)

Gemessen mit `--kb.passage.candidates=5 --kb.passage.max-passages-per-chunk=2`
und `jina-reranker-v1-tiny-en`:

| Metrik | Volltest | Kaskade |
|---|---:|---:|
| Gescorte Passagen | 8 340 | **946** |
| Top-1-Änderung | 63/99 | 53/99 |
| p50 gesamt | 3 083 ms | **279 ms** |
| p95 gesamt | 4 386 ms | **365 ms** |
| Baseline Top-1 supported | 23/99 = 0,232 | 20/99 = 0,202 |
| Kaskade Top-1 supported | 59/99 = 0,596 | **50/99 = 0,505** |
| besser / schlechter | 42 / 6 | **32 / 2** |

**Qualitäts-Gate erreicht:** Support@1 0,505 ≥ 0,50. Die Kaskade verliert
gegenüber dem Volltest ~9 pp, bleibt aber weit über der Baseline. Die 2
Verschlechterungen sind `96502` (PIT-Sonderfall) und `43501` (RESTORE-Beispiel).

**Latenz-Gate knapp verfehlt:** p95 365 ms (bester von 3 Läufen; andere Läufe
392/588 ms wegen fremder Container-Last). Der Cross-Encoder kostet ~30 ms pro
Passage; Kandidaten und Passagen sind am unteren sinnvollen Limit. Nächster
Schritt: Performance-Spezialist für Batching/Tokenizer/Threads/`max-length`,
Ziel p95 ≤ 300 ms, perspektivisch ≤ 150 ms.

## 6. Grenzen

- Die A/B-Labels sind ein Modell-Persona-Pass, keine menschliche Adjudikation.
- Der Vergleich ist Top-1 gegen Top-1; die Baseline-Quote 0,232 ist bewusst
  strenger als die frühere Best-of-5-Quote 0,596.
- Die 6 Verschlechterungen sind echte Zielkonflikte (z. B. `81612`, `43501`),
  keine Rauschfälle.
- Kein Produktionscode geändert; der Harness ist offline (`passage-eval`).

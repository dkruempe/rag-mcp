---
status: active
updated: 2026-10-28
supersedes: []
---

# Latenzmessung

## Aktueller Stand 2026-10-28

Hybrid, Top-10, gleiche Indexkopie, interleaved A/B gegen `cdf5bc2` (vor MMR-/Heading-/
Thread-/Query-Cache-Optimierung). 3 Läufe IBM/Chunking, 2 Läufe Spring/Spring Batch,
4-Kern-Host. Werte sind Mediane.

| Korpus | p50 vorher | p50 nachher | p95 vorher | p95 nachher | Recall/MRR |
|---|---|---|---|---|---|
| IBM 160 | 67 ms | **54 ms** | 149 ms | **77 ms** | 0,988/0,871 |
| Chunking 29 | 131 ms | **81 ms** | 201 ms | **118 ms** | 1,000/0,909 |
| Spring 30 | 103 ms | **60 ms** | 164 ms | **79 ms** | 1,000/0,897 |
| Spring Batch 22 | 92 ms | **62 ms** | 148 ms | **95 ms** | 1,000/0,854 |

Keine Rang-/Metrikdifferenz in den vier Eval-Sets; die Qualitätsänderung kommt
ausschließlich vom `heading-vector-boost=14` (IBM MRR 0,863 → 0,871).
Änderungen: MMR mit inkrementeller Similarity, Heading-Query-Kontext + Stem-LRU,
ONNX-Threads 4 → 2 und ein 256er-Query-Vektor-LRU. Details in
[SEARCH.md](SEARCH.md#aktuelle-messwerte-2026-10-28-e5-base--two-column-layout--per-chunk-seiten).

## Latenzmessung 2026-10-26

**Ziel:** Vergleichbare Warm-Läufe unter geringer Host-Last, getrennt nach
IBM 160, Chunking 29 und Spring 30. Keine Code- oder Indexänderung zwischen den
Läufen.

## Methode

- Jar: `target/kb.jar` (Commit-Basis nach den Gruppen-Fixes)
- Modus: `hybrid`, Top-10
- Fünf Läufe pro Korpus, sequenziell
- Jeder Lauf lädt das Embedding-Modell und führt den Eval-Warmup aus; der Warmup
  ist in den Latenzen nicht enthalten
- Auswertung: p50/p95 pro Lauf sowie gepoolt über alle Einzelfragen der fünf
  Läufe
- Host-Last: ca. **0,77** zu Beginn, **2,19** am Ende (Load Average)

```bash
for i in 1 2 3 4 5; do
  KB_HOME=./data java -jar target/kb.jar \
    --spring.config.additional-location=file:examples/ibm-manuals.yml \
    --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml \
    --kb.eval.mode=hybrid --kb.eval.top-k=10 \
    --kb.eval.output-dir=data/eval/latency-2026-10-26/ibm-run$i
  # analog chunking und spring
done
```

Rohberichte: `data/eval/latency-2026-10-26/`.

## Ergebnisse

| Korpus | p50 je Lauf | Median p50 | p95 je Lauf | Median p95 | Gepoolt p50 | Gepoolt p95 |
|---|---|---|---|---|---|---|
| IBM 160 | 66, 63, 65, 64, 65 ms | **65 ms** | 139, 150, 154, 139, 145 ms | **145 ms** | **65 ms** | **143 ms** |
| Chunking 29 | 124, 132, 131, 118, 136 ms | **131 ms** | 203, 192, 169, 199, 175 ms | **192 ms** | **126 ms** | **191 ms** |
| Spring 30 | 109, 107, 97, 97, 92 ms | **97 ms** | 146, 165, 141, 123, 176 ms | **146 ms** | **99 ms** | **151 ms** |

Maximalwerte der gepoolten Einzelfragen: IBM 205 ms, Chunking 219 ms,
Spring 177 ms.

## Bewertung

- **IBM 160:** unter dem 150-ms-Ziel, stabil.
- **Spring 30:** Median p95 146 ms; gepoolter p95 151 ms. Grenzwertig, aber im
  Rahmen der Lastschwankung.
- **Chunking 29:** p95 191 ms, Median p95 192 ms. Das **150-ms-Ziel wird
  reproduzierbar überschritten**. Die Streuung zwischen den Läufen ist mit
  169–203 ms ebenfalls sichtbar.

Keine pauschale Optimierung ohne Profiling. Nächste sinnvolle Schritte wären
eine getrennte Messung von BM25-, Vektor- und Rerank-Anteil sowie die Prüfung,
ob einzelne Chunking-Fragen mit langen Tabellen-/Code-Chunks die p95 treiben.

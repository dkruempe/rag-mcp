---
status: active
updated: 2026-11-08
supersedes: []
---

# Latenzmessung

## MCP-Attribution 2026-11-08

Lokaler `serve` auf Port 18080, `KB_SEARCH_RESULT_CACHE_SIZE=0`, 20 Warmup +
200 gemessene `tools/call kb_search` auf einer wiederverwendeten MCP-Session,
200 verschiedene Queries, Hybrid/Top-8. Rohdaten:
`/tmp/opencode/mcp-latency.csv` (nicht im Repo).

| Stufe | p50 | p95 | n |
|---|---:|---:|---:|
| MCP `tools/call` (Client-Wall, TTFB) | 43,5 ms | 67,1 ms | 200 |
| MCP-Search-Tool (Server-Ring) | 42 ms | 84 ms | 317 |
| POST `/mcp` (Server-Ring) | 44 ms | 89 ms | 325 |
| Search-Core (`kb_stats`) | 44 ms | 101 ms | 20 000 (Recency-Fenster) |
| Embedding-Stage | 23 ms | 37 ms | – |
| Lucene/Fusion-Stage | 17 ms | 42 ms | – |
| Answerability-Stage | 2 ms | 4 ms | – |
| Provenance/Stats-Refresh | 0 ms | 0 ms | 317 |

Der Client-Wert 678–1097 ms aus dem externen MCP-Client ist damit **nicht** die
Search-Core-Zeit. Die teuren Status-Tools sind inzwischen gecacht: `kb_stats`
59 ms beim ersten und 8–9 ms bei Folgetreffern, `kb_health` 5–7 ms
(vorher 1 576–1 785 ms). Auf einer warmen lokalen Session liegt der komplette
Tool-Roundtrip bei p95 67 ms. Der Rest ist Client-/Session-Setup, Tool-Discovery,
Netzwerk/Transport, Client-Parsing oder Agent-Zeit. `kb_stats` weist diese
Stufen jetzt getrennt aus; `latency_p50_ms` allein ist keine End-to-End-Zahl.

Vor Schema v8 und dem leichten Provenance-Pfad rief jeder `kb_search` und
`kb_get_document` `StatsService.stats()` mit einem 20 000-Zeilen-`query_log`-Scan
auf. Dieses Work hat `stats_refresh` auf 0 ms im Ring reduziert; die
Search-Core-Qualität blieb unverändert.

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

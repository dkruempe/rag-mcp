---
status: active
updated: 2026-10-31
supersedes: []
---

# Ausführungsplan Deutsch-Retrieval (2026-10-31)

Konkretisierung von `docs/plans/2026-10-31-german.md`. Hardware ist fix: **Intel Xeon
E3-1225 v3, 4 Kerne, AVX2/F16C, kein AVX-512, kein VNNI**. Jede Phase hat ein
Latenz-Gate, nicht nur ein Qualitäts-Gate.

## Latenz-Budget (hart)

Basis (docs/LATENCY.md, 2026-10-28, hybrid top-10, warm):

| Korpus | p50 | p95 |
|---|---|---|
| IBM 160 | 54 ms | 77 ms |
| Chunking 29 | 81 ms | 118 ms |
| Spring 30 | 60 ms | 79 ms |
| Spring Batch 22 | 62 ms | 95 ms |

Daraus:

```
Ziel end-to-end p95 (deutsch, hybrid, top-10):  <= 150 ms
davon Übersetzung/Expansion:                    <=  40 ms p95
Cache-Treffer (gleiche Frage):                  <=   5 ms
```

150 ms ist die Obergrenze des heutigen Worst Case (Chunking 118 ms) plus
Reserve. Wird sie gerissen, wird die Phase **nicht** ausgeliefert, egal wie gut
die MRR aussieht.

Messprotokoll für jede Phase: 30 freie deutsche Fragen × 5 Läufe, warm, Load
Average < 1, p50/p95 gepoolt. Kein Einzellauf als Beleg.

## Phase 1 — freier deutscher Satz (0,5 Tag, Handarbeit)

- `src/main/resources/eval/questions-de-freeform.yaml` von 8 auf **30** Fragen.
- Mindestens 5 pro Produkt (db2, cics, cobol, zos, spring-boot, spring-batch).
- Formulierungen aus echten Anfragen, nicht aus dem Glossar abgeleitet.
- Acceptance: 30 valide Fragen, Baseline dokumentiert (MRR, p50, p95).

## Phase 2 — Alias-Schleife (1 Tag, billig)

- Für jede verfehlte Frage: fehlenden Begriff ins Glossar, neu messen.
- Behalten nur wenn MRR steigt **und** `de-paraphrase` (30) ≥ 0,85 bleibt
  **und** der englische IBM-Satz unverändert 0,988/0,862.
- Acceptance: freier Satz MRR ≥ 0,65 ohne Latenzänderung (±2 ms).

## Phase 3 — Fusion für gemischtsprachige Queries (1–2 Tage, kein Modell)

Hypothese: BM25 sieht deutsche Wörter, der Vektor-Zweig bettet einen gemischten
Satz ein; RRF kombiniert zwei geschwächte Listen. Drei Varianten, alle
konfigurierbar und einzeln messbar:

1. **BM25-Gewicht** für erkannt-deutsche Queries senken (produktscoped 5,0 → 1,0).
2. **Heading-Boost** für deutsche Queries aus (heute produktscoped 14).
3. **PRF** (Pseudo-Relevance Feedback, der interessante Kandidat):
   deutsche Query → e5-KNN top-5 → häufigste englische Terme der Treffer als
   zusätzliche BM25-Terme. Kostet **einen zusätzlichen KNN, ~10–15 ms**, kein
   Modell, kein neues Artefakt.

Acceptance: MRR ≥ 0,72 bei p95 ≤ 100 ms. PRF ist zuerst dran, weil es das
Termproblem („Pufferpool" → „buffer pool") ohne Übersetzungsmodell löst.

## Phase 4 — Übersetzungsmodell (3–5 Tage, nur wenn Phase 3 < 0,72 bleibt)

**Modellkandidat:** `Helsinki-NLP/opus-mt-de-en` (Marian, ~77 M Parameter,
6+6 Layer, d=512), ONNX, dynamisch int8-quantisiert. Erwartete Größe ~80 MB,
Erwartung 25–60 ms/Query bei 2 Threads auf diesem Xeon — **zu messen, nicht
anzunehmen**.

Ablauf, mit Gate vor der Integration:

1. **Mikro-Benchmark zuerst** (0,5 Tag): 200 deutsche Fragen, batch=1,
   1 und 2 Threads, int8 vs fp32. Gate: **p95 ≤ 40 ms** bei 2 Threads.
   Wird das gerissen: Threads=1 prüfen; danach verwerfen.
2. **Integration** hinter `kb.translate.enabled=false` (Default aus):
   nur bei `looksGerman(query)` und ohne Identifier; LRU-Cache 256 wie bei
   Query-Embeddings; Timeout 150 ms → Fallback auf Glossar-Expansion.
3. **End-to-End A/B** (1 Tag): MRR + p50/p95, gleiche 30 Fragen, 5 Läufe.
   Gate: MRR ≥ 0,75 **und** p95 ≤ 150 ms.
4. **Betrieb** (0,5 Tag): Modell-Download-Skript, Health-Feld
   `translation_available`, Metrik `translation_ms`, Doku.

**Fallback-Regel:** Wenn der Benchmark 40 ms reißt, wird nicht „irgendwie"
integriert. Dann bleibt Phase 3 der Endstand und die Übersetzung wird mit einem
kleineren Modell (destilliert) oder gar nicht neu bewertet.

## Phase 5 — Guardrails (mit jeder Phase)

- `de-paraphrase` (30) ≥ 0,85 MRR, englischer IBM-Satz 0,988/0,862.
- Jede Änderung paired, 5 Läufe, p50/p95 dokumentiert.
- CI: `questions-de-freeform.yaml` läuft im Eval mit, MRR-Regression > 0,03
  schlägt fehl.
- Kein Default-Umschalten ohne die Zahlen aus Phase 3/4.

## Reihenfolge und Aufwand

| Phase | Aufwand | Gate |
|---|---|---|
| 1 Satz ausbauen | 0,5 T | 30 valide Fragen, Baseline |
| 2 Alias-Schleife | 1 T | MRR ≥ 0,65, keine Regression |
| 3 Fusion + PRF | 1–2 T | MRR ≥ 0,72, p95 ≤ 100 ms |
| 4 Übersetzung | 3–5 T | Mikro p95 ≤ 40 ms, E2E MRR ≥ 0,75, p95 ≤ 150 ms |
| 5 Guardrails | laufend | CI + Doku |

Phase 4 startet **nicht**, bevor Phase 3 gemessen ist. PRF ist der günstigste
Hebel und braucht kein Modell; das Übersetzungsmodell ist die Versicherung,
nicht der erste Schritt.

## Phase 3 — gemessen und verworfen (2026-10-31)

PRF wurde implementiert (ein zusätzlicher Vektor-Top-5, häufigste englische
Terme der Snippets als BM25-Zusatz) und auf den 35 freien deutschen Fragen
gemessen:

| Variante | MRR@10 | p95 |
|---|---|---|
| ohne PRF | **0,674** | 214 ms |
| PRF, 2 Terme | 0,627 | — |
| PRF, 3 Terme | 0,637 | 222 ms |
| PRF, 5 Terme | 0,636 | — |

Gate war MRR ≥ 0,72 bei p95 ≤ 100 ms. **Beide verfehlt**, PRF wurde wieder
entfernt (kein toter Config-Schalter). Ursache: die Top-5-Snippets enthalten
bereits die englischen Begriffe, aber auch viel Rauschen; die zusätzlichen
Terme verschieben BM25 in Richtung der falschen Nachbarabschnitte.

Damit bleibt Phase 4 (Übersetzung) der einzige offene Hebel. Sie startet mit
dem Mikro-Benchmark, nicht mit der Integration.

## Latenz-Baseline deutsch, 5 Läufe (2026-10-31)

35 freie deutsche Fragen, hybrid, top-10, warm:

| Lauf | MRR@10 | p95 |
|---|---|---|
| 1 | 0,674 | 218 ms |
| 2 | 0,674 | 337 ms |
| 3 | 0,674 | 195 ms |
| 4 | 0,674 | 217 ms |
| 5 | 0,674 | 308 ms |

Median p95 ≈ **218 ms**, p50 ≈ 79 ms. Der englische IBM-Satz liegt bei 89 ms p95.

**Damit ist das 150-ms-Budget schon ohne Übersetzungsmodell gerissen.** Phase 4
startet nicht, bevor die Ursache der langen deutschen Latenz gefunden ist:
Kandidaten sind die Glossar-Expansion (längere Query → teurerer BM25-Parse) und
einzelne Ausreißer im MMR/Snippet-Pfad. Erst profilen, dann Budget entscheiden,
dann Modell.

## Tail gefunden: der Cross-Encoder, nicht die Expansion (2026-10-31)

Profil ohne Codeänderung, drei Messungen auf denselben 35 Fragen:

| Variante | p95 |
|---|---|
| hybrid, Glossar an | 193 ms |
| hybrid, Glossar aus | 223 ms |
| keyword | 66 ms |
| hybrid, Rerank aus | 120 ms |

Die Expansion ist **nicht** die Ursache. Der Tail sind die fünf
Spring-Batch-Fragen: dort läuft der Cross-Encoder (`kb.rerank.products:
spring-batch`), und er kostet 30–100 ms p95. Die Top-Ausreißer waren alle
Spring-Batch (`de-free-chunk` 1236 ms, `de-free-rerun` 308 ms, `de-free-step`
177 ms).

Der Reranker ist auf englischen Spring-Batch-Gold-Fragen trainiert. Auf
deutschen freien Fragen ist er neutral bis negativ. Deshalb wird er für
erkannt-deutsche Queries übersprungen.

Gemessen, 5 Läufe:

| | MRR | p95 |
|---|---|---|
| vorher | 0,674 | 218 ms (Median) |
| nachher | **0,683** | **110–129 ms** |

Englischer Spring-Batch-Satz unverändert (0,964, p95 256 ms). Budget 150 ms
ist damit für Deutsch eingehalten, Phase 4 hat wieder Kopfraum.

## Phase 4 — gemessen und verworfen (2026-10-31)

Modell: `Xenova/opus-mt-de-en`, ONNX int8 (Encoder 48 MB, Decoder 54 MB,
Decoder-mit-Past 51 MB), Greedy, max. 48 neue Tokens, 35 deutsche Fragen,
200 Messungen.

Qualität ist gut:

```
Was ist der Pufferpool in Db2?                       -> What is the buffer pool in Db2?
Wie rufe ich ein Programm in JCL auf?                -> How do I call a program in JCL?
Wie funktioniert die chunk-orientierte Verarbeitung? -> How does the chunk-oriented processing ...
```

Latenz auf dem E3-1225 v3:

| Threads | p50 | p95 | max |
|---|---|---|---|
| 1 | 303 ms | 431 ms | 465 ms |
| 2 | 287 ms | 410 ms | 549 ms |

Gate war **p95 ≤ 40 ms**. Verfehlt um Faktor 10. Kein Integrationsversuch,
kein Default-Umschalten. Auf dieser Hardware ist ein 77-M-Parameter-
Übersetzungsmodell nicht query-tauglich; ein kleineres Modell wäre der nächste
Versuch, nicht ein anderes Quantisierungsformat.

**Endstand Deutsch:** Phase 1+2 (Glossar) MRR 0,580 → 0,674, Phase 3b (Rerank
für Deutsch aus) → 0,683 bei p95 110–129 ms. Das ist der Lieferstand.

### Nachtrag: kleiner geht nicht (2026-10-31)

- Kein kleineres öffentliches DE→EN-Modell in der OPUS-Familie; `opus-mt-de-en`
  (77 M) ist bereits das kleinste. 4 Threads sind **langsamer** (p95 462 ms,
  Contention), nicht schneller.
- fp32 statt int8 ist auf diesem Xeon **schneller** (p95 305 ms statt 410 ms),
  weil dynamische Quantisierung bei kleinen Matrizen auf Haswell ohne VNNI
  nicht greift. Bleibt 7,6× über dem 40-ms-Gate.

Fazit: Query-Zeit-Übersetzung ist auf dieser Hardware nicht lieferbar. Zwei
Wege bleiben, beide ohne Modell im Suchpfad:

1. **Phrasentabelle** (deterministisch, <1 ms): mehrteilige Aliase aus echten
   deutschen Fragen, längster Treffer gewinnt. Deckt die häufigen Begriffe,
   nicht beliebige Sätze.
2. **Offline-Übersetzung + Cache**: die häufigsten deutschen Queries aus
   `query_log` einmalig offline übersetzen und als Cache-Eintrag ausliefern
   (0 ms im Suchpfad, Modell nur im Batch). Unbekannte Fragen fallen auf die
   Glossar-Expansion zurück.

## Entscheidung 2026-10-31: Deutsch nicht weiter ausbauen

Die Arbeit endet hier. Statt weiterer Modell- oder Glossar-Iterationen sagt die
MCP-Beschreibung jetzt explizit, dass **englisch** gesucht werden soll:

> The corpus is English. Write the query in English with the product's own
> technical terms; a German question is expanded through a glossary and still
> works, but English ranks measurably better (measured MRR 0.86 vs 0.68 on
> free-form German). Translate the question yourself before searching.

Damit ist die Erwartung an den Client klar, und der Korpus bleibt einsprachig.
Die Glossar-Erweiterungen und der Rerank-Skip für Deutsch bleiben drin: sie
kosten nichts, heben den freien deutschen Satz von 0,580 auf 0,683 und halten
p95 bei 110–129 ms.

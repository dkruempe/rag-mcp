---
status: active
updated: 2026-11-04
supersedes: []
---

# Suchperformance auf leistungsschwachen Systemen

**Bezug:** [Dokumentations-Hub](../README.md) · [SEARCH.md](../SEARCH.md) ·
[OPTIMIZATION-LOOP.md](OPTIMIZATION-LOOP.md) · [Potenzialanalyse](2026-11-02-potenzialanalyse.md)

**Auftrag:** Die Suche auf einem Host mit wenig CPU, RAM und langsamem Disk-I/O
analysieren, die größten unausgeschöpften Performance-Potenziale belegen und in
messbare Arbeitspakete schneiden. Qualitätsänderungen sind nur zulässig, wenn sie
gemessen sind; dieses Dokument ändert **keinen** Default ohne Messung.

## 1. Messbasis

| Punkt | Wert |
|---|---|
| Host | Intel Xeon, 4 Kerne, 32 GB RAM, kein AVX-512 (Dev-Host) |
| Index-Kopie | 35 803 Chunks, 8 Segmente, 391 MB (`du -sh data/lucene`) |
| Testsuite | `mvn -B -ntp test`: **1324 Tests, 0 Fehler, 17 skipped, 1:24 min** |
| Modell | `multilingual-e5-base`, 768 dim, int8 ONNX, Threads 2 |
| Messdatum | 2026-11-03 |

Die Messungen liefen gegen eine **read-only Kopie** des Live-Index
(`/tmp/opencode/kb-index-copy`), damit der laufende `serve`-Prozess unangetastet
bleibt. Der Query-Vektor wurde mit dem echten ONNX-Modell erzeugt; BM25, KNN,
MMR, Snippet und Gate liefen mit den Produktionsklassen. Die Werte sind
Mikrosekunden-genau gemessen und als Millisekunden ausgewiesen.

### 1.1 Gemessene Hot-Path-Zerlegung (4 Kerne, p50 / p95)

| Stufe | p50 | p95 | Anteil p50 |
|---|---:|---:|---:|
| Query-Embedding (`multilingual-e5-base`, threads=2) | **22,5 ms** | **28,9 ms** | **~59 %** |
| BM25 Top-60 | 3,0 ms | 6,7 ms | ~8 % |
| KNN Top-50 | 3,6 ms | 5,9 ms | ~9 % |
| MMR, 100 Kandidaten, Limit 200 | **9,6 ms** | **21,2 ms** | **~25 %** |
| MMR, dieselben Kandidaten, Limit 8 | 4,2 ms | 11,4 ms | ~11 % |
| MMR-Tokenisierung allein (100 Bodies) | 2,3 ms | 6,8 ms | ~6 % |
| 8 Snippets (`UnifiedHighlighter`) | 2,9 ms | 11,3 ms | ~8 % |
| Answerability v1 + mixed (aktueller Pfad) | 1,0 ms | 2,3 ms | ~3 % |
| Answerability, ein `evaluate` | 0,46 ms | 0,76 ms | ~1 % |
| 60 volle Stored-Documents laden | 1,0 ms | 2,0 ms | ~3 % |
| 60 Dokumente nur `id`/`doc_id` laden | 0,8 ms | 1,9 ms | ~2 % |
| Heading-Vektor fp32 decodieren (60x768) | 0,10 ms | 0,47 ms | <1 % |
| Query-Log-Insert (Derby, autocommit, lokal) | 0,26 ms | 1,7 ms | <1 % |

Die Summe erklärt die dokumentierten p95-Werte (IBM 86 ms, Spring 123 ms,
Chunking 121 ms) zusammen mit HTTP/JSON, Query-Expansion, DB-Zugriffen und
Tail-Effekten. **Das Embedding ist der dominante Einzelposten**, nicht Lucene.

### 1.2 Kerne und ONNX-Threads (gemessen mit `taskset`)

| Verfügbare Kerne | `threads=1` p50 / p95 | `threads=2` p50 / p95 |
|---|---:|---:|
| 4 | 40,0 / 51,9 ms | **22,5 / 28,9 ms** |
| 2 | 43,2 / 54,9 ms | 27,2 / **74,2 ms** |
| 1 | **42,8 / 55,6 ms** | 82,4 / **103,9 ms** |

**Befund:** Der Default `threads=2` ist auf 4 Kernen richtig, auf **1 Kern
katastrophal** (2x langsamer) und auf 2 Kernen im p95 instabil. Die bisherige
Messung „2 ist besser als 4“ wurde nur auf dem 4-Kern-Host gemacht. Für
Low-End-Hosts fehlt eine automatische Begrenzung nach `availableProcessors()`.

## 2. Befunde

### F1 — Embedding dominiert und skaliert nicht mit wenig Kernen

`SearchService.retrieve` ruft `EmbeddingService.queryVector` **vor** jeder
Hybrid-Suche auf (`SearchService.java:321-324`). Auf einem 1-Kern-Host kostet
das mit dem Default 2 Threads ~82 ms p50 und ~104 ms p95 — mehr als der gesamte
Rest der Suche. Der Query-Vektor-Cache (`EmbeddingService.queryVector`,
LRU 256) hilft nur bei exakt wiederholten Fragen.

**Potenzial:** Threads an die verfügbaren Kerne koppeln (`min(2, max(1, cores/2))`
oder `1` bei ≤ 2 Kernen) und einen expliziten Override behalten. Kein
Ranking-Effekt, keine Indexänderung.

### F2 — MMR wählt 200 Treffer, obwohl die Seite 8 braucht

`MmrDiversifier.select` läuft bis `SearchRequest.MAX_RESULTS` (200), damit
`total_matches` fensterunabhängig ist (`LuceneSearchIndex.java:550-558`). Bei
`top_k=8` und `offset=0` werden aber nur 8 Treffer angezeigt. Gemessen:
**9,6 ms p50 / 21,2 ms p95** für Limit 200 gegenüber **4,2 / 11,4 ms** für
Limit 8. Die Tokenisierung aller Kandidaten bleibt in beiden Fällen (2,3 ms);
der Gewinn kommt aus dem Auswahl-Loop.

**Potenzial:** MMR nur bis `max(retrievalSize(), EVIDENCE_WINDOW)` laufen
lassen und `total_matches` separat über eine exakte Cap-Zählung berechnen.
Die ersten N Treffer sind identisch, weil MMR greedy von vorne wählt.

### F3 — Kein Ergebnis-Cache; wiederholte Agenten-Fragen zahlen alles erneut

Der Query-Vektor-Cache spart nur das Embedding. Retrieval, MMR, Snippets und
Answerability laufen bei jeder Wiederholung erneut. MCP-Agenten stellen
dieselbe Frage häufig mehrfach (Retry, Tool-Schleife, mehrere Clients).
Ein Cache auf `SearchOutcome` (nicht auf dem fertigen `SearchResult`) würde
bei Treffer **~35 ms p50** auf dem 4-Kern-Host sparen, auf 1 Kern ~85 ms.

**Potenzial:** Bounded LRU im `SearchService`, Key = alle Suchparameter +
Index-Generation. Der Index muss die Generation beim `commitAndRefresh`/
`refresh` hochzählen; ohne Generation würde ein Ingest bis zu 1 s alte
Treffer liefern (§ `kb.index.refresh-interval-ms`).

### F4 — Answerability tokenisiert die Evidenz mehrfach

Der Default `mixed` ruft in `SearchService.execute` zuerst `evaluate` (v1) und
dann `evaluateMixed` auf; `evaluateMixed` ruft intern **noch einmal**
`evaluate` auf (`Answerability.java:354`). Bei expandierten deutschen Fragen
passiert das für Original- und Expandierte-Query. Gemessen: aktueller Pfad
1,0 ms p50 / 2,3 ms p95 gegenüber 0,46 / 0,76 ms für einen einzelnen Lauf.
Klein, aber ohne Ranking-Risiko und ohne neue Semantik behebbar.

### F5 — Query-Log-Insert liegt im Antwortpfad

`SearchService.execute` schreibt `query_log` synchron nach der Suche
(`SearchService.java:288-295`). Auf lokalem Disk 0,26 ms p50 / 1,7 ms p95,
auf langsamer Disk entsprechend mehr. Ein asynchroner, bounded Writer würde
den Antwortpfad entlasten, kostet aber Durability der Metriken. Nur als
Opt-in oder zusammen mit dem Ergebnis-Cache sinnvoll.

### F6 — Stored-Document-Laden ist nicht der Engpass, aber doppelt

Im Hybrid-Pfad werden BM25- und Vektor-Kandidaten getrennt geladen
(`LuceneSearchIndex.java:375-382`, `:392-417`); überlappende Chunks werden
zweimal als volles `Document` inklusive Body und Heading-Vektor materialisiert.
Der gemessene Gewinn selektiver Felder ist auf diesem Host klein
(1,0 → 0,8 ms), aber die doppelten Loads sind reine Verschwendung. Deduplizierung
über `scoreDoc.doc` ist risikoarm und hilft auf langsamer Disk stärker.

### F7 — Index-Footprint: Heading-Vektoren für alle Produkte

`LuceneDocumentFactory` speichert für **jeden** vektorwürdigen Chunk einen
fp32-Heading-Vektor (768 × 4 B = 3072 B, `LuceneDocumentFactory.java:73-81`).
Der Heading-Rerank läuft aber **nur für IBM-Produkte**
(`LuceneSearchIndex.java:445-457`). Bei 35 803 Chunks sind das bis zu ~110 MB
im 391-MB-Index; ein Teil davon (Spring/andere) wird nie gelesen. Zusätzlich
könnte fp16/int8 die Größe halbieren/vierteln, gefährdet aber die dünne
IBM-Boost-Marge (`docs/SEARCH.md`, `heading-vector-boost=14`).

### F8 — Kleine, aber messbare Einzelposten

- Snippets: 2,9 ms p50 / 11,3 ms p95 für 8 Treffer; Highlighter wird pro Suche
  neu gebaut (`LuceneSearchIndex.java:539`, `:585`).
- BM25 + KNN laufen seriell; auf ≥ 2 Kernen wären ~3–4 ms parallelisierbar,
  auf 1 Kern nicht. Nur nach Messung auf Zielhost verfolgen.
- `IdentifierExtractor.extractQuery` und `ZeroHitDiagnosis.looksGerman` laufen
  mehrfach pro Anfrage; Größenordnung < 1 ms.

## 3. Rangliste der Performance-Potenziale

| Rang | Potenzial | Wirkung | Aufwand | Risiko | Evidenz |
|---:|---|---:|---|---|---|
| P1 | ONNX-Threads an Kerne koppeln | 5 | S | niedrig | A (gemessen, 2x auf 1 Kern) |
| P2 | Ergebnis-Cache mit Index-Generation | 5 | M | niedrig–mittel | A (35 ms/Query) |
| P3 | MMR auf die angeforderte Seite begrenzen | 4 | M | mittel | A (9,6 → 4,2 ms) |
| P4 | Index-Footprint: Heading-Vektoren nur IBM + fp16-Spike | 3 | M | mittel | B/A |
| P5 | Answerability-Doppelarbeit entfernen | 2 | S | sehr niedrig | A (1,0 → 0,46 ms) |
| P6 | Query-Log asynchron (opt-in) | 2 | S | niedrig | A (0,3–1,7 ms lokal) |
| P7 | Kandidaten-Deduplizierung + selektive Felder | 2 | S | sehr niedrig | A (1 ms lokal) |
| P8 | BM25/KNN parallel | 2 | M | mittel | C (nur ≥ 2 Kerne) |

**Interpretation:** P1 ist der billigste große Hebel für echte Low-End-Hosts.
P2 hilft dem realen Agenten-Workload (Wiederholungen), nicht dem Eval-Set
(eindeutige Fragen). P3 hilft jeder einzelnen Anfrage und ist vollständig
testbar. P4 ist der einzige Hebel, der den Speicher-/Disk-Fußabdruck senkt.

## 4. Arbeitspakete und Sub-Agent-Zuschnitt

Jedes Paket läuft in einem **eigenen Git-Worktree** unter
`/home/dominik/.local/share/opencode/worktree/31681c/`. Kein Paket committet,
pusht oder ändert `data/`. Maven läuft serialisiert über
`flock /tmp/opencode/kb-mvn.lock`. Die Analyse-Basis ist der Branch
`perf/search-lowend`.

### WP-A — Adaptive ONNX-Threads (P1)

**Ziel:** Auf 1–2-Kern-Hosts keine Oversubscription; auf 4 Kernen bleibt
`threads=2` der Default. Explizite Konfiguration gewinnt immer.

**Scope:**
- `src/main/java/org/example/kb/config/KbProperties.java` (neuer Sentinel,
  z. B. `threads=0` = auto)
- `src/main/java/org/example/kb/config/OnnxGuardrails.java`
- `src/main/java/org/example/kb/embed/OnnxEmbeddingModel.java`
- `src/main/java/org/example/kb/rerank/OnnxCrossEncoderModel.java`
- `src/main/resources/application.yml`
- Tests in `src/test/java/org/example/kb/config/` und `.../embed/`

**Exit-Kriterien:**
- `threads=0` → effektive Threads = `min(2, max(1, availableProcessors()/2))`;
  explizite Werte 1/2 bleiben unverändert; harte Obergrenze 2 bleibt.
- Test mit injizierter Kernzahl (1/2/4/8), kein `Runtime`-Mock nötig.
- `taskset -c 0`-Messung: p95 mit Auto ≤ p95 mit threads=1 (Toleranz 10 %).
- Voller `mvn -B -ntp test` grün.

### WP-B — MMR-Fenster und exakte Trefferzahl (P3)

**Ziel:** MMR nur so weit wählen, wie die angeforderte Seite plus Evidenzfenster
reicht; `total_matches` bleibt exakt wie bisher.

**Scope:**
- `src/main/java/org/example/kb/index/MmrDiversifier.java`
- `src/main/java/org/example/kb/index/LuceneSearchIndex.java`
- Tests `MmrDiversifierTest`, `LuceneSearchIndexTest`, ggf. neuer Property-Test

**Exit-Kriterien:**
- Für zufällige Kandidatenlisten (inkl. Anker, Doc-Cap, Gleichstände) gilt:
  die ersten `N` selektierten IDs sind identisch zur vollen Auswahl, und
  `totalMatches` ist identisch zur bisherigen `select(..., MAX_RESULTS)`-Zahl.
- `top_k=8/offset=0` wählt nur 8 (+ Evidenz), `offset=180/top_k=20` weiterhin 200.
- Gemessene MMR-Zeit (100 Kandidaten, `top_k=8`) sinkt von ~9,6 ms auf ≤ 5 ms.
- Voller Testlauf grün, keine Ranking-Änderung in bestehenden Tests.

### WP-C — Ergebnis-Cache mit Index-Generation (P2, P6 optional)

**Ziel:** Wiederholte identische Suchen beantworten, ohne Retrieval, MMR,
Snippets und Embedding erneut auszuführen. Ingest invalidiert den Cache
sofort, nicht erst nach TTL.

**Scope:**
- `src/main/java/org/example/kb/search/SearchService.java`
- neuer `SearchResultCache` (z. B. `src/main/java/org/example/kb/search/`)
- `src/main/java/org/example/kb/index/SearchIndex.java` +
  `LuceneSearchIndex.java` (Generation)
- `KbProperties.java`, `application.yml` (Cache-Größe, 0 = aus)
- Tests: Cache-Hit ruft Index nicht, Generation-Wechsel invalidiert,
  Key enthält `mode`, `product`, `lang`, `version`, `license_tag`, `top_k`,
  `offset`, `max_snippet_tokens`, `expand`.

**Exit-Kriterien:**
- Zweite identische Suche: p95 < 5 ms auf dem Dev-Host (statt ~35 ms).
- Nach `refresh()`/`commitAndRefresh()` liefert der Cache die neue Generation.
- Kein Cache bei `size=0`; LRU bounded; keine Query-Texte in Logs.
- Voller Testlauf grün.

### WP-D — Index-Footprint-Spike (P4)

**Ziel:** Belegen, wie viel Indexgröße ohne Ranking-Risiko eingespart werden
kann. **Kein Default-Wechsel** in diesem Paket.

**Scope (Analyse + opt-in Code):**
- `LuceneDocumentFactory` (Heading-Vektor nur für IBM-Produkte, hinter Flag)
- `VectorCodec`/neuer Codec (fp16-Experiment)
- `KbProperties`/`application.yml` (Flag, Default aus)
- ein Read-only-Benchmark gegen die Index-Kopie, der die Kosinus-Differenz
  fp32 vs. fp16 auf echten Heading-Vektoren misst

**Exit-Kriterien:**
- Gemessene Indexgröße alt vs. neu auf der Kopie (mindestens Schätzung aus
  Field-Counts, besser echter Rebuild auf einer Kopie).
- Kosinus-Fehler fp16: p95 ≤ 1e-3, Max ≤ 5e-3; andernfalls verworfen.
- Kein Default an; Empfehlung mit Zahl im Plan dokumentiert.

## 5. Guardrails

- **Keine Rangänderung** in WP-A/B/C; WP-B und WP-C brauchen Property-Tests,
  die die Gleichheit der ersten Treffer belegen.
- **Keine Defaults** für WP-D ohne Eval-Lauf; Indexänderungen brauchen
  `--kb.mode=rebuild-index` (bzw. Full-Rescan bei Parser-/Chunking-Bezug).
- **Kein Commit/Push** durch Sub-Agenten. Änderungen bleiben im jeweiligen
  Worktree; die Integration entscheidet der Haupt-Agent nach Review.
- Maven nur mit `flock /tmp/opencode/kb-mvn.lock`; ONNX-Threads 2, Batch 8.
- `data/` ist tabu; Messungen gegen die Kopie in `/tmp/opencode/kb-index-copy`.
- `scripts/check-docs.sh` nach Doku-Änderungen.

## 6. Nicht verfolgen (in dieser Runde)

- **BM25/KNN parallel:** auf 1 Kern kein Gewinn, auf 2+ Kernen ~3–4 ms; erst
  nach WP-A messen.
- **Selektive Stored-Fields allein:** 0,2 ms auf dem Dev-Host; nur als
  Beifang zu WP-C/B sinnvoll.
- **Async Query-Log allein:** 0,3 ms p50; ohne Ergebnis-Cache kein spürbarer
  Gewinn und ein Durability-Kompromiss.
- **Kleineres Embedding (e5-small):** größter Einzelhebel, aber neuer Index
  und Qualitätsmessung; gehört in eine eigene Entscheidung, nicht in dieses
  Performance-Paket.

## 7. Ergebnisse der Sub-Agenten (2026-11-03)

Alle vier Pakete wurden in getrennten Worktrees umgesetzt und anschließend in
`perf/search-lowend-integration` zusammengeführt. Der Integrationsstand ist
**nicht committet**; er ist die Grundlage für Review und Eval.

| Paket | Ergebnis | Tests |
|---|---|---|
| WP-A | `threads=0` = AUTO, `min(2, max(1, kerne/2))`; explizite Werte bleiben autoritativ | 1328 grün |
| WP-B | MMR-Seite + exakte `total_matches`-Zählung; Property-Tests über 3 200 Zufallslisten | 1330 grün |
| WP-C | Ergebnis-Cache (Default 64, Generation + Rohquery im Key); Cache-Hit schreibt weiter `query_log` | 1339 grün |
| WP-D | fp16-Opt-in für Heading-Vektoren; Default bleibt float32 | 1332 grün |
| Integration | alle vier Pakete gemeinsam, zwei Review-Blocker (Cache-Poisoning, rückwärts laufende Generation) behoben | **1357 Tests, 0 Fehler, 17 skipped; docs check OK** |

Gemessene Wirkung:

- **WP-A:** `taskset -c 0`, AUTO → 1: p50 37 ms / p95 44–47 ms; explizit 2:
  p50 74 ms / p95 84 ms. Auf 4 Kernen wählt AUTO 2 (p50 23 ms). Auf 2 Kernen
  wählt AUTO 1 (p50 39 ms / p95 46 ms) statt 2 (p95 94 ms).
- **WP-B:** synthetisch 100 Kandidaten: Limit 200 = 1,10 ms, Limit 8 = 0,42 ms
  (Faktor ~2,6). Im integrierten Produktionspfad mit produktgefilterten
  Queries war der End-to-End-Gewinn kleiner (p50 18,5 → 17,6 ms), weil der
  Kandidatensatz dort kleiner ist; der Gewinn wächst mit ungefilterten
  Queries und größeren Kandidatenlisten.
- **WP-C:** zweite identische Suche ruft den Index nicht erneut auf; Tests
  belegen Hit, TopK/Offset-Miss, Generation-Invalidierung, Cache-aus und
  frischen Zeitstempel. Eine echte p95-Messung gegen `serve` steht aus.
- **WP-D:** Heading-Vektoren belegen **104,8 MiB / 26,9 %** des 390-MB-Index
  (35 781 von 35 803 Chunks). fp16 spart projiziert **~52 MB (12,8 %)**;
  Kosinus-Fehler p95 2,34e-8, aber Dot-Produkt-Normdrift p95 2,17e-4 und
  maximaler Boost-Faktor-Delta 0,83 % bei 0/179 Argmax-Flips. IBM-only spart
  nur 4,84 MB (1,2 %) und wurde verworfen.

**Wichtig:** Es lief **kein Eval-Lauf** gegen den Live-Index, weil `eval` den
`.kb.lock` braucht und `serve` läuft. WP-B/C sind durch Property- und
Verhaltenstests abgesichert, aber die Ranggleichheit auf den fünf Gold-Sets
muss vor einem Default-Merge gemessen werden.

## 8. Abschlussmessung 2026-11-04

Alle Messungen liefen auf einer **Kopie** des Live-Datensatzes
(`/tmp/opencode/kb-eval-home`, 35 803 Chunks, 207 Dokumente), damit `serve`
weiterlaufen konnte.

### 8.1 Eval: Baseline vs. Integration (Hybrid, Top-10)

| Set | Baseline | Integration | Rangdiffs |
|---|---|---|---|
| IBM 162 | 0,981 / 0,859 | 0,981 / 0,859 | 0 |
| Chunking 29 | 1,000 / 0,899 | 1,000 / 0,899 | 0 |
| Spring 33 | 1,000 / 0,862 | 1,000 / 0,862 | 0 |
| Spring Batch 22 | 1,000 / 0,964 | 1,000 / 0,964 | 0 |
| Deutsch 35 | 0,971 / 0,691 | 0,971 / 0,691 | 0 |

**Ergebnis:** WP-A/B/C sind auf allen fünf Sets rangneutral. Die Abweichungen
zu älteren Dokumentwerten (IBM 0,865, Deutsch 0,710) kommen aus dem
Korpusstand (207 Dokumente / 35 803 Chunks), nicht aus dem Patch.

### 8.2 fp16-Entscheidung

Rebuild aus derselben Derby-Kopie, jeweils ein Segment:

| Variante | Indexgröße | IBM | Chunking | Spring | Spring Batch | Deutsch |
|---|---:|---:|---:|---:|---:|---:|
| float32, kompakt | 214 MB | 0,981/0,858 | 1,000/0,899 | 1,000/0,856 | 1,000/0,964 | 0,971/0,714 |
| float16, kompakt | **175 MB** | 0,981/0,858 | 1,000/0,899 | 1,000/0,856 | 1,000/0,964 | 0,971/0,714 |

**Entscheidung:** `kb.index.heading-vector-encoding` steht jetzt auf
**`float16`** (Opt-out `float32`). Das spart **39 MB / 18,2 %** des kompakten
Index und ist auf allen fünf Sets ranggleich. Der Reader erkennt die Breite pro
Dokument, gemischte Segmente bleiben lesbar. Der Live-Index muss für den
Gewinn einmal mit `--kb.mode=rebuild-index` neu gebaut werden; ein Full-Rescan
ist nicht nötig.

### 8.3 End-to-End mit echtem `serve` (`taskset`, 50 Requests)

Query-Cache und Ergebnis-Cache aus, Rerank aus, damit die Embedding-/Retrieval-
Kosten sichtbar bleiben:

| Kerne | Embedding-Threads | p50 | p95 |
|---:|---:|---:|---:|
| 1 | 1 (AUTO) | **166,7 ms** | **229,9 ms** |
| 1 | 2 (alter Default) | 224,2 ms | 290,9 ms |
| 2 | 1 (AUTO) | **88,1 ms** | **147,8 ms** |
| 2 | 2 (alter Default) | 135,2 ms | 198,8 ms |
| 4 | 2 (AUTO) | **63,6 ms** | 105,6 ms |
| 4 | 1 | 78,1 ms | 108,4 ms |

**Ergebnis:** AUTO gewinnt auf 1 und 2 Kernen deutlich (−26 % p50 auf 1 Kern,
−35 % auf 2 Kernen) und bleibt auf 4 Kernen die beste Wahl. Der alte feste
Default 2 war auf schwachen Hosts messbar falsch.

Ergebnis-Cache, gleiche 10 Fragen wiederholt, Rerank an:

| Kerne | Cache aus p50/p95 | Cache an p50/p95 |
|---:|---:|---:|
| 1 | 94,9 / 305,9 ms | **20,0 / 31,0 ms** |
| 2 | 55,7 / 159,2 ms | **12,2 / 28,5 ms** |
| 4 | 43,8 / 119,1 ms | **10,6 / 19,5 ms** |

Der Cache hilft dem realen Agenten-Workload (Wiederholungen) stark, verändert
aber nichts an der Kaltlatenz. Der p95-Tail ohne Cache wird auf schwachen
Hosts vom Cross-Encoder dominiert; `kb.rerank.enabled` bleibt deshalb eine
bewusste Quality-/Latenz-Entscheidung und ist nicht Teil dieses Pakets.

### 8.4 Soak: 1 000 Suchen, 20 wiederholte Fragen

`--kb.mode=load-test`, 1 Client, Hybrid, dieselbe Kopie:

| Cache | Suchen | qps | p50 | p95 | p99 |
|---|---:|---:|---:|---:|---:|
| Ergebnis-Cache an (64) | 1 000 | **278,1** | **2 ms** | **3 ms** | 70 ms |
| Ergebnis-Cache aus | 300 | 32,2 | 21 ms | 90 ms | 122 ms |

Der Cache hebt den Durchsatz um **~8,6×** und senkt p95 von 90 ms auf 3 ms.
Der p99-Ausreißer beim Cache-an-Lauf ist der erste Treffer pro Frage
(Embedding/Retrieval), kein Cache-Fehler.

### 8.5 Noch offen

1. Live-Index einmal mit `--kb.mode=rebuild-index` neu bauen, damit fp16 und
   die Segment-Kompaktierung greifen. Das geht nur mit gestopptem `serve`
   (Ein-Prozess-Lock); die laufende Instanz ist von hier aus nicht stoppbar.
2. Merge/Commit der Integrationsbranch nach Review.

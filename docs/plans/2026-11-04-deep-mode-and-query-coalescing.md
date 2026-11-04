---
status: active
updated: 2026-11-04
supersedes: []
---

# Suchqualität: `deep`-Modus und Kaltpfad-Koaleszenz

**Bezug:** [Dokumentations-Hub](../README.md) · [SEARCH.md](../SEARCH.md) ·
[LATENCY.md](../LATENCY.md) · [Potenzialanalyse](2026-11-02-potenzialanalyse.md) ·
[Low-End-Performance](2026-11-03-search-performance-lowend.md)

**Auftrag:** Die Suche nach dem integrierten Low-End-Performance-Paket erneut auf
Qualitäts- und Kaltpfad-Potenziale prüfen, belegen und die zwei größten
risikoarmen Hebel in einem Worktree umsetzen. Kein Default-Ranking ändern.

## 1. Befund (Evidenz vor Umsetzung)

### F1 — `mode=deep` ist dokumentiert, aber nicht implementiert

`README.md:190`, `AGENTS.md:181`, `docs/SEARCH.md:18-25,338-339` und
`docs/USAGE.md:606-607` beschreiben `deep` als „löst zu `hybrid` auf und erzwingt
die Passage-Rerank-Kaskade pro Anfrage“. Im Code existiert der Modus nicht:

- `LuceneSearchIndex.effectiveMode` kennt nur `keyword`, `vector`, `hybrid`; jeder
  andere Wert fällt auf `keyword` zurück (`LuceneSearchIndex.java:235-244`).
- `SearchService` prüft nur `kb.search.passage-rerank.enabled`, nie den
  angefragten Modus (`SearchService.java:349-358`).
- Das MCP-Schema erlaubt `deep` gar nicht
  (`KbToolCatalog.java:160-163`), obwohl `requested_mode` den Wert echo't.

**Wirkung:** Ein Client, der laut Dokumentation den qualitativ besten Modus wählt,
bekommt **BM25 statt Hybrid plus Rerank**. Das ist kein fehlendes Feature, sondern
eine stille Qualitätsregression gegenüber der zugesagten Schnittstelle.

**Belegte Qualitätsdifferenz (bereits gemessen, nicht neu zu messen):**

| Pfad | Support@1 | p50 / p95 |
|---|---:|---:|
| Passage-Rerank-Kaskade (Top-5 × 2 Passagen, jina-tiny) | **0,505** | 279 / 365 ms |
| Hybrid ohne Kaskade | 0,202 | ~55–90 ms |
| de-facto ausgeliefert für `deep` (Keyword/BM25) | niedriger als Hybrid | schnell |

Quelle: [OPTIMIZATION-LOOP.md](OPTIMIZATION-LOOP.md), W17/W19/W20. Die Kaskade ist
hinter `kb.search.passage-rerank.enabled=false` produktionsreif; `deep` ist der
dokumentierte clientseitige Opt-in, der sie ohne Default-Wechsel nutzbar macht.

### F2 — Kaltpfad hat keinen Stampede-Schutz bei parallelen Agenten

Der Ergebnis-Cache (`SearchResultCache`, Default 64) hilft nur **nach** dem ersten
Abschluss. Acht MCP-Clients, die dieselbe Frage gleichzeitig stellen (Retry,
Tool-Schleife, mehrere Agenten), führen Embedding, BM25/KNN, MMR, Rerank und
Snippets **achtmal** aus. Der Query-Vektor-Cache ist ebenfalls erst nach dem
ersten Embedding gefüllt.

Gemessene Basis (Low-End-Plan, §8.3/§8.4): 1 Kern p50 166,7 ms, 2 Kerne
88,1 ms, 4 Kerne 63,6 ms pro Kaltabfrage; mit Ergebnis-Cache fällt die
Wiederholung auf 10–20 ms. Der fehlende Baustein ist die Koaleszenz der
**ersten** Welle, nicht ein weiterer Cache.

### F3 — Answerability berechnet v1 pro Query-Variante doppelt

`SearchService` ruft `evaluate` für v1 und danach `evaluateMixed` auf; letzteres
ruft intern erneut `evaluate` mit identischen Argumenten auf
(`Answerability.java:352-354`). Bei deutschen Fragen passiert das für Original-
und expandierte Query, also bis zu vier identische Tokenisierungs-/Coverage-Läufe.
Gemessen: aktueller Pfad 1,0 ms p50 / 2,3 ms p95, einzelner Lauf
0,46 / 0,76 ms (Low-End-Plan, F4). Kein Ranking-Risiko, reine Doppelarbeit.

## 2. Rangliste

| Rang | Potenzial | Dimension | Wirkung | Aufwand | Risiko | Evidenz |
|---:|---|---|---:|---|---|---|
| P1 | `deep` implementieren (hybrid + erzwungene Kaskade, `passage_reranked`) | Qualität/Vertrag | 5 | M | niedrig | A (Doku + Messung) |
| P2 | Kaltpfad-Koaleszenz identischer paralleler Suchen | Performance | 4 | M | niedrig–mittel | A (Latenzbasis) |
| P3 | Answerability v1 nur einmal pro Variante | Performance | 2 | S | sehr niedrig | A (1,0 → 0,46 ms) |
| P4 | Body-Vektoren int8/fp16 oder e5-small | Performance/Footprint | 5 | L | hoch | B (bisher nur Heading-fp16) |
| P5 | BM25/KNN parallel ab 2 Kernen | Performance | 2 | M | mittel | C (3–4 ms) |

P4 bleibt bewusst außerhalb dieses Pakets: neuer Index, Full-Rescan und
Qualitätsmessung auf allen fünf Gold-Sets. P5 erst nach einer Messung auf dem
Zielhost.

## 3. Arbeitspakete

### WP-A — `deep` als echter Modus (P1)

**Scope:**
- `SearchService`: `deep` erkennen, Retrieval als `hybrid` auflösen, Kaskade für
  diese Anfrage erzwingen (unabhängig von `enabled`, Produkt-Scope und Trigger).
  Fehlt das Modell, bleibt die Hybrid-Ordnung; `passage_reranked=false`.
- `LuceneSearchIndex.effectiveMode`: `deep` → `hybrid` (defensiv, falls der Index
  direkt aufgerufen wird).
- `SearchResult`: additives Feld `passageReranked` (Kompatibilitätskonstruktor
  bleibt), damit Clients den Unterschied „angefragt“ vs. „tatsächlich neu
  geordnet“ sehen.
- `SearchResultCache`: Cache-Eintrag trägt das Flag; `deep` und `hybrid` sind
  getrennte Keys und dürfen sich nicht gegenseitig poisoning.
- MCP: `deep` im Modus-Enum und in der Beschreibung; `passage_reranked` im
  strukturierten Ergebnis.
- Web: `deep` im Modus-Filter akzeptieren (sonst stiller Fallback auf Hybrid ohne
  Kaskade).

**Exit-Kriterien:**
- `mode=deep` liefert `mode=hybrid`, ruft die Kaskade auch bei
  `enabled=false` auf und setzt `passage_reranked` korrekt.
- `deep` und `hybrid` derselben Query teilen keinen Cache-Eintrag.
- Ohne Rerank-Modell: hybrides Ergebnis, kein Fehler, `passage_reranked=false`.
- MCP-Contract-Test akzeptiert `deep`; `requested_mode` bleibt `deep`.
- Voller Testlauf grün.

### WP-B — Kaltpfad-Koaleszenz (P2)

**Scope:** `SearchService.retrieve` + `SearchResultCache`.

- Nur bei aktivem Cache (`result-cache-size > 0`).
- Key = bestehender Cache-Key inkl. Index-Generation. Der erste Thread berechnet,
  parallele identische Threads warten auf dasselbe `CompletableFuture`.
- Fehler werden an alle Wartenden propagiert; der In-Flight-Eintrag wird in
  `finally` entfernt, ein späterer Retry läuft normal.
- Kein Timeout, keine Query-Texte in Logs.

**Exit-Kriterien:**
- N parallele identische Suchen → genau ein `index.search`-Aufruf; alle erhalten
  dasselbe Ergebnis.
- Ein Fehler des Leaders erreicht alle Wartenden und blockiert den nächsten
  Versuch nicht.
- Cache aus (`size=0`) → kein Koaleszieren, Verhalten unverändert.
- Bestehende Cache-/Paging-Tests bleiben grün.

### WP-C — Answerability Single-Pass (P3)

**Scope:** `Answerability` + `SearchService`.

- `evaluateMixed` und `evaluateRanked` erhalten Überladungen, die ein bereits
  berechnetes v1 übernehmen.
- `SearchService` reicht das vorhandene v1 (inkl. expandierter Variante) weiter.
- Keine Änderung an Formel, Schwellen, Reihenfolge oder Verdicts.

**Exit-Kriterien:**
- Bestehende `AnswerabilityTest`-/`SearchServiceTest`-Verdicts unverändert.
- Ein Test belegt, dass die Überladung dasselbe Verdict liefert wie der alte Pfad.
- Voller Testlauf grün.

## 4. Guardrails

- Default-Ranking und Default-Modi bleiben unverändert; `deep` ist opt-in.
- Kein `data/`-Zugriff, kein Commit/Push, kein Deployment.
- Maven serialisiert über `flock /tmp/opencode/kb-mvn.lock`.
- `scripts/check-docs.sh` nach Doku-Änderungen.

## 5. Ergebnisse (2026-11-04, Worktree `deep-mode-answer-quality`)

### 5.1 Umsetzung

| Paket | Status | Kern |
|---|---|---|
| WP-A | **umgesetzt** | `deep` löst im Index zu `hybrid` auf; `SearchService` erzwingt die Kaskade pro Anfrage, auch bei `enabled=false`, Produkt-Scope und Trigger. `SearchResult.passageReranked` meldet die tatsächliche Neusortierung. MCP-Enum, MCP-Ausgabe und Web-Filter kennen `deep`. |
| WP-B | **umgesetzt** | `SearchService` koalesziert identische parallele Suchen über einen In-Flight-`CompletableFuture` je Cache-Key (inkl. Index-Generation). Leader-Fehler erreichen alle Wartenden; der Eintrag wird immer entfernt. Bei `result-cache-size=0` bleibt alles sequenziell. |
| WP-C | **umgesetzt** | `evaluateMixed`/`evaluateRanked` akzeptieren das bereits berechnete v1; `SearchService` reicht es für Original- und expandierte Query weiter. Keine Formel-/Schwellenänderung. |

Cache-Trennung: `deep` und `hybrid` derselben Query sind getrennte Keys; ein
Deep-Aufruf kann keinen ungerankten Hybrid-Treffer aus dem Cache ziehen
(und umgekehrt). Der Cache-Eintrag speichert `passageReranked` mit, damit auch
ein Cache-Hit den Zustand korrekt meldet. Ein Deep-Ergebnis ohne tatsächliche
Neusortierung wird **nicht** gecacht: das kann „Modell fehlt“ oder „Scoring
fehlgeschlagen“ bedeuten, und ein gecachtes Hybrid-Ergebnis würde ein später
verfügbares Modell für die ganze Index-Generation verbergen.

Client-Verträge: Bei erfolgreichem Rerank ist `score_kind=passage_rerank`
(Cross-Encoder-Sigmoid); `score_raw`/`score_boost` entfallen dort, weil sie die
Vorfusions-Skala beschreiben. `query_log.mode` bleibt der tatsächlich gelaufene
Modus, `query_log.result_mode` hält den angefragten Modus (deep bleibt deep,
hybrid mit Keyword-Fallback bleibt hybrid); Eval-Reports labeln einen
`--kb.eval.mode=deep`-Lauf ebenfalls als `deep`. Die Web-Transparenz zeigt
zusätzlich „Passage rerank: reordered/not reordered“.

### 5.2 Verifikation

```text
mvn -B -ntp test
→ Tests run: 1369, Failures: 0, Errors: 0, Skipped: 17
→ BUILD SUCCESS, Total time: 01:11 min
→ exit=0

scripts/check-docs.sh
→ docs check OK (49 markdown files)
→ exit=0
```

Neue/erweiterte Tests:

- `SearchServiceTest`: Deep erzwingt die Kaskade und meldet die Reihenfolge;
  gleiche Reihenfolge → `passage_reranked=false`; Deep/Hybrid-Cache-Trennung;
  parallele identische Suchen rufen den Index genau einmal.
- `AnswerabilityTest`: Mixed-Gate mit übergebenem v1 liefert exakt dasselbe
  Verdict wie der alte Pfad.
- `LuceneSearchIndexTest`: `deep` nutzt den Hybrid-Zweig.
- `KbToolCatalogContractTest`: `deep` wird akzeptiert, `requested_mode=deep`,
  `mode=hybrid`, `passage_reranked` und `score_kind=passage_rerank` im
  strukturierten Ergebnis; `score_raw`/`score_boost` fehlen dort.
- `SearchPageControllerTest`: Web akzeptiert `mode=deep` und behält den Filter.

### 5.3 Wirkung und Grenzen

- **Qualität:** `deep` liefert jetzt den dokumentierten Pfad. Die bereits
  gemessene Kaskade hebt Support@1 von 0,202 auf 0,505 bei p50/p95
  279/365 ms; das gilt erst nach einem Lauf mit vorhandenem Rerank-Modell.
  Ohne Modell bleibt es beim hybriden Ranking, ohne Fehler.
- **Performance:** Die Koaleszenz eliminiert die erste parallele Welle
  identischer Suchen (N × Embedding/Retrieval → 1 ×). Der Gewinn ist
  lastabhängig; auf dem 1-Kern-Host entspricht eine eingesparte Kaltabfrage
  ~167 ms p50 bzw. ~230 ms p95 (Low-End-Plan, §8.3). Der Cache selbst bleibt
  für spätere Wiederholungen zuständig.
- **Messung:** Die konkreten Läufe stehen in §6. Wichtig: Deep verbessert
  nicht den Section-MRR; es optimiert die Antwortstützung. Der große
  Qualitätssprung für alte Deep-Aufrufer kommt aus dem Bugfix
  Keyword → Hybrid.
- **Offen (bewusst nicht in diesem Paket):** Body-Vektoren quantisieren
  (int8/fp16 oder e5-small) und BM25/KNN parallelisieren. Beides braucht
  Index-Rebuild plus Fünf-Set-Eval und gehört in eine eigene Runde.

## 6. Messung 2026-11-04

### 6.1 Aufbau

- **Index:** Kopie des Live-Datensatzes in
  `/home/dominik/.local/share/opencode/measure-2026-11-04`
  (207 Dokumente, 35 835 Chunks); `serve` blieb unangetastet.
- **Host:** 4 Kerne, 32 GB RAM, kein AVX-512.
- **Embedding:** `multilingual-e5-base`, Threads 2, Batch 8.
- **Passage-Rerank:** `jina-reranker-v1-tiny-en`, Threads 2, Batch 5,
  `max-length=192`; der Chunk-Cross-Encoder war für alle Läufe **aus**
  (`--kb.rerank.enabled=false`), damit nur der Modusunterschied zählt.
- **Eval:** Hybrid-Top-10 auf den fünf Standard-Sets; alte Deep-Semantik ist
  `keyword`, weil der alte Code `deep` dorthin fallen ließ.

### 6.2 Qualität (Recall@10 / MRR@10)

| Set | Fragen | alt `deep` = keyword | `hybrid` | neu `deep` | neu `deep` p50/p95 |
|---|---:|---|---|---|---|
| IBM | 162 | 0,907 / 0,752 | 0,981 / 0,861 | **0,981 / 0,843** | 233 / 318 ms |
| Chunking | 29 | 1,000 / 0,872 | 1,000 / 0,899 | 1,000 / 0,822 | 279 / 365 ms |
| Spring | 33 | 0,848 / 0,715 | 1,000 / 0,861 | **1,000 / 0,847** | 202 / 266 ms |
| Spring Batch | 22 | 0,864 / 0,777 | 1,000 / 0,854 | **1,000 / 0,826** | 208 / 289 ms |
| Deutsch | 35 | 0,914 / 0,633 | 0,971 / 0,714 | 0,971 / 0,628 | 250 / 381 ms |
| **gewichtete Summe** | **281** | **0,908 / 0,747** | **0,986 / 0,846** | **0,986 / 0,813** | – |

**Interpretation:**

- Für Aufrufer, die vorher `mode=deep` nutzten, ist der Bugfix ein klarer
  Gewinn: **+7,8 pp Recall, +6,6 pp MRR** über alle 281 Fragen.
- Gegenüber `hybrid` kostet die erzwungene Kaskade **3,2 pp MRR**, weil sie
  Passagen statt Sections optimiert. Das ist kein Regressionsfehler, sondern
  die dokumentierte Zielgröße: Support@1 0,202 → 0,505 (W17-Läufe; die
  99 Support-Labels wurden hier nicht neu annotiert).
- Die Kaskade ordnet messbar um: Top-1 wechselt in 17,9 % (IBM), 17,2 %
  (Chunking), 24,2 % (Spring), 18,2 % (Spring Batch) und 34,3 % (Deutsch)
  der Fragen. Ohne Modell bleibt `deep` hybrid und `passage_reranked=false`.

### 6.3 Performance der Kaltpfad-Koaleszenz

Methode: echter `serve` gegen die Indexkopie, HTTP `/search?mode=hybrid&top_k=8`,
8 Clients starten identische Fragen gleichzeitig (Barrier), jede Runde eine
frische Frage (Cache kalt). Zwei unabhängige Läufe, je 8 Runden; Werte sind
Mediane der Runden.

| Metrik | Baseline (`10f799e`) | neu (`main`) | Änderung |
|---|---:|---:|---:|
| 8 parallele identische Suchen, p50 je Request | 240 ms | **153 ms** | **−36 %** |
| 8 parallele identische Suchen, Wall-Time | 264 ms | **166 ms** | **−37 %** |
| Durchsatz der Duplikat-Welle (8 / Wall) | ~30 req/s | **~49 req/s** | **+63 %** |
| eine kalte Suche sequenziell | 89–114 ms | 95–102 ms | keine Regression (Streuung) |
| `deep` p95 (Eval, Kaltpfad) | – | 266–381 ms | +~0,2–0,3 s gegenüber Hybrid |

Die Koaleszenz hilft nur der **ersten** Welle identischer Fragen; spätere
Wiederholungen bedient weiterhin der Ergebnis-Cache. Ein einzelner kalter
Request wird nicht langsamer.


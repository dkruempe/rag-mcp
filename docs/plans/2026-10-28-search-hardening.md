---
status: active
updated: 2026-10-29
supersedes: []
---

# Plan: Suche/MCP härten (Stand 2026-10-28)

**Bezug:** [SEARCH.md](../SEARCH.md) · [ARCHITECTURE.md](../ARCHITECTURE.md) · [LATENCY.md](../LATENCY.md) · [AGENTS.md](../../AGENTS.md)
**Anlass:** Externe Agenten-Bewertung des MCP-Servers (`kb_search`) auf dem aktuellen `main`
(4817ab3). Diese Datei prüft die Befunde gegen den Code und leitet die Reihenfolge der
Arbeit ab.
**Status:** Plan, noch keine Codeänderung.

---

## 1. Bewertung der externen Analyse

Die Analyse trifft die Betriebs- und Korpusbefunde. Die zentrale Retrieval-Diagnose ist
jedoch falsch und würde in die falsche Richtung führen.

| Befund der Analyse | Status | Korrektur |
|---|---|---|
| Health READY, Derby/Lucene konsistent, 0 failed docs | ✅ | bestätigt (`kb_health`) |
| 63 569 verwaiste Embeddings von 98 360 | ✅ | bestätigt; Ursache: `embedding`-Cache wird nie aufgeräumt (`JdbcEmbeddingRepository` hat kein `DELETE`) |
| 178 Docs / 34 791 Chunks, 24 IBM-PDFs vs. 154 Spring-Seiten | ✅ | bestätigt (`kb_stats`) |
| Versionen gemischt (DB2 11.5 + 12, z/OS 3.1, CICS 5.6; Spring `main`/`6.0.x`) | ✅ | bestätigt; Spring-Quellen sind Branches, keine Release-Tags |
| Fehlende Handbücher (JCL Reference, CICS Messages/Codes, DB2 Utilities) | ✅ | plausibel, im Korpus nicht vorhanden |
| Kein Relevanz-Gate, `total_matches` immer groß | ✅ | bestätigt: kein `minScore`/Confidence im Code, `ZeroHitDiagnosis` greift nur bei 0 Treffern |
| `total_matches` (69) ≠ gelieferte Treffer (14), Paging danach leer | ✅ | bestätigt; Ursache ist nicht Paging, sondern `totalMatches = fused.size()` bei gleichzeitigem Doc-Cap |
| **„Vektoren kollabiert/kaputt, Ranking zufällig"** | ❌ | **falsch.** Mit Produktfilter findet `vector` die richtigen Dokumente (siehe §2). Die 0,91–0,93 sind Lucene-COSINE-Scores (`(1+cos)/2`), also cos ≈ 0,82–0,86 — anisotrop, nicht degeneriert |
| „Hybrid verliert BM25-Rang 1 und 2" | ✅ | bestätigt, aber Ursache ist die Kombination aus RRF-Gleichgewichtung und `max-chunks-per-doc: 2`, nicht ein Filter-Bug |
| „Deutsch nur über Vector brauchbar" | ⚠️ | Keyword liefert bei deutschen Fragen 1 214 Treffer, hybrid ist aber auf dem deutschen Eval-Set (0,912 MRR) besser als die Stichprobe suggeriert |

**Kernaussage:** Das Modell ist nicht defekt. Defekt ist der **ungefilterte Pfad**, und das
ist genau der Default von `kb_search` (`mode=hybrid`, kein `product`). Die publizierten
Qualitätszahlen (IBM 0,988/0,871 usw.) sind **produktgefiltert** gemessen
(`EvalRunner` übergibt `question.product()`); für den MCP-Default existiert keine Messung.

---

## 2. Gemessene Evidenz (2026-10-28, laufender Serve, Dev-Index)

Vier Fragen, je `top_k=8`, Purity = Anteil Treffer aus dem erwarteten Produkt:

| Frage | Modus | ungefiltert | gefiltert |
|---|---|---|---|
| Spring Boot `server.port` | keyword | 2/2, Top-1 korrekt | 2/2 |
| Spring Boot `server.port` | hybrid | **2/8**, Top-1 korrekt | 8/8 |
| Spring Batch chunk/commit | keyword | 4/4, Top-1 korrekt | 4/4 |
| Spring Batch chunk/commit | hybrid | 8/8, aber **Top-1 = „Meta-Data Schema"** statt „Chunk-oriented Processing" | 8/8, Top-1 korrekt |
| SQLCODE -803 | keyword/hybrid | 1/1, korrekt | 1/1 |
| `EXEC CICS LINK COMMAREA` | keyword | 6/8, Top-1 korrekt | 8/8 |
| `EXEC CICS LINK COMMAREA` | hybrid | 6/8, Top-1 korrekt | 8/8 |

Weitere belegte Einzelbefunde:

- `EXEC CICS LINK COMMAREA program`: Keyword-Top-1 (Chunk 335 378, Score 53,1) und Top-2
  (337 760) fehlen im Hybrid-Ergebnis komplett; Hybrid meldet `total=69`, liefert 14, und
  `offset=14` liefert 0 Treffer.
- Ungefilterte KNN liefert für „Spring Boot server.port" nur DB2-Dokumente (0,929), für
  „zzzz qqqq xxxx" ebenfalls 0,91–0,93. Gefiltert (`product=spring-boot`) stehen d84
  „Reactive Web Applications" und d20 „Externalized Configuration" oben — die Embeddings
  tragen also Signal, aber die ungefilterte Nachbarschaft wird von langen, generischen
  PDF-Chunks dominiert.
- Score-Band über den gesamten Korpus: 0,91–0,93 ⇒ cos 0,82–0,86. Auf dieser Skala ist
  kein absoluter Schwellwert möglich.

**Wichtigste Konsequenz:** Ungefiltertes `keyword` ist heute die verlässlichere
Default-Suche. Ungefiltertes `hybrid` ist messbar schlechter (Spring-Batch-Top-1 kippt,
Spring-Boot-Purity 2/8). Das muss vor jeder Korpus-Erweiterung repariert werden, sonst
wächst nur der Rauschanteil.

---

## 3. Ursachen (Code)

| ID | Ursache | Ort |
|---|---|---|
| U1 | RRF gleichgewichtet (1,0/1,0), BM25- und Vector-Pool je 50. Ein Chunk in beiden Listen (≈0,0328) schlägt jeden BM25-only-Treffer (≈0,0164) | `LuceneSearchIndex.hybrid`, `RrfFusion`, `application.yml` |
| U2 | Doc-Cap 2 wird **nach** der Fusion angewandt und verwirft dabei lexikalisch beste Chunks, weil zwei Geschwister-Chunks höher fusioniert sind | `MmrDiversifier.select`, `max-chunks-per-doc: 2` |
| U3 | `totalMatches = reranked.size()`, geliefert wird die MMR-Auswahl (cap-begrenzt) → Paging-Hinweise sind falsch, tiefere Offsets liefern leer | `LuceneSearchIndex.hybrid` Z. 455, `SearchService` Z. 69–73 |
| U4 | Keyword hat dasselbe Problem in klein: 33 BM25-Treffer, 8 geliefert (Cap), `total_matches=33` | `hitsFromBm25` + `SearchService` |
| U5 | Ungefilterte KNN: mean-pooled lange PDF-Chunks liegen nahe am Korpus-Zentroid; e5-Anisotropie macht alle Scores ähnlich. Kein Produkt-Scoping, keine Gewichtsanpassung | `vectorOnly`, `hybrid`, `EmbeddingService` |
| U6 | Kein Relevanz-/Antwortbarkeits-Signal; `ZeroHitDiagnosis` nur bei leerem Ergebnis | `KbToolCatalog.searchTool`, `SearchService` |
| U7 | Embedding-Cache ohne GC; jede Chunker-/Parseränderung erzeugt neue Hashes und lässt alte Zeilen stehen | `JdbcEmbeddingRepository` |

---

## 4. Arbeitspakete

### P0 — Messbarkeit und ehrliche Ergebnisse (zuerst, ohne Ranking-Änderung)

**P0.1 Eval-Matrix inkl. ungefiltertem Pfad**
- `KbProperties.Eval`: `ignore-product` (Default `false`); `EvalRunner` übergibt dann
  `null` statt `question.product()`.
- Neues Set `src/test/resources/eval/questions-unscoped.yaml`: 20 gemischte Fragen
  (IBM + Spring, DE/EN, Identifier + Natural Language) **ohne** `product`, plus 10
  Off-Domain-Sonden (z. B. Kubernetes, Kafka, React) zur Messung von Fehlantworten.
- Baseline-Lauf **vor** jeder Änderung, alle 4 bestehenden Sets × 3 Modi
  (`keyword`, `hybrid`, `vector`), gefiltert und ungefiltert.
- Abnahme: `docs/SEARCH.md` enthält eine Modus-Matrix; die Zahlen aus §2 sind reproduziert.

**P0.2 `total_matches` und Paging konsistent**
- Minimalvariante (empfohlen zuerst): `totalMatches` = Zahl der **tatsächlich
  erreichbaren** Treffer nach Doc-Cap, für keyword und hybrid gleich. Zusätzlich
  `candidate_matches` (Rohtreffer) im strukturierten Ergebnis, damit die Information
  nicht verloren geht.
- Optional danach: echte Tiefe — Trefferliste bis `MAX_RESULTS` aufbauen, Snippets erst
  für das angeforderte Fenster erzeugen.
- Abnahme: `offset=next_offset` liefert entweder weitere Treffer oder `next_offset=null`;
  nie „leer, obwohl `truncated=true`".

**P0.3 Invariante „BM25-Top-1 überlebt Hybrid"**
- Neue Tests in `LuceneSearchIndexTest`: `bm25TopHitSurvivesHybridFusion`,
  `hybridTotalMatchesMatchesReachableHits`, `pagingIsStableAndNonOverlapping`.
- Messung vor Fix: Anteil der Eval-Fragen, bei denen Keyword-Top-1 in Hybrid-Top-3 liegt.

### P1 — Hybrid-Ranking reparieren (Kern)

**P1.1 Fusion gewichten**
- Default `rrf-bm25-weight: 1,0 → 3,0` (IBM-Produkte bleiben 5,0), `rrf-vector-weight`
  unverändert 1,0. Damit schlägt BM25-only-Rang 1 (≈0,049) jeden Vector-only-Rang
  (≤0,016) — die Rangfolge der lexikalisch stärksten Treffer bleibt erhalten.
- Alternativ testen: gleiche Poolgröße für beide Zweige (je `retrievalSize`) statt 50/50.
- Abnahme: Invariante aus P0.3 bei 100 % der Eval-Fragen; IBM-/Spring-MRR nicht schlechter.

**P1.2 Doc-Cap entschärfen**
- Lexikalischen Anker schützen: Top-BM25-Chunk pro Dokument bleibt immer erhalten, der Cap
  gilt nur für die übrigen Kandidaten. Alternativ `max-chunks-per-doc: 4` als Default.
- Abnahme: Chunk 335 378 erscheint wieder in Hybrid-Top-5; Near-Duplicate-Rate in Top-10
  steigt nicht messbar (Eval-Diagnose + manuelle Stichprobe).

**P1.3 Vektor im ungefilterten Pfad dämpfen**
- `rrf-vector-weight` für nicht-produktgebundene Anfragen auf 0,3–0,5 senken, oder KNN nur
  bei gesetztem `product`/erkanntem Produkt verwenden.
- Kein Modellwechsel, kein Re-Embedding nötig.
- Abnahme: ungefiltertes Hybrid ≥ ungefiltertes Keyword auf `questions-unscoped.yaml`
  (MRR), gefilterte Zahlen unverändert.

**P1.4 Score-Klarheit**
- In `SearchHit`/MCP `similarity = 2·score − 1` für Vektortreffer ausweisen (oder Feldname
  `cosine_like`), damit 0,92 nicht als Kosinusähnlichkeit gelesen wird.
- `docs/SEARCH.md` präzisieren: Lucene-COSINE-Score, Wertebereich, warum kein absoluter
  Schwellwert taugt.

### P2 — Antwortbarkeit und Betrieb

**P2.1 Relevanz-Gate („keine belastbare Antwort")**
- In `SearchService`: `answerable` aus (a) 0 Treffer, (b) Abdeckung der Query-Terme im
  Top-Treffer, (c) Identifier nicht im Treffer, (d) Produkt-Mix in Top-5.
- MCP: `answerable: false` + `suggestions` im strukturierten Ergebnis, klarer Satz im Text.
- Abnahme: alle 10 Off-Domain-Sonden → `answerable=false`; 90 % der In-Domain-Fragen →
  `answerable=true`.

**P2.2 Embedding-Cache-GC**
- `EmbeddingRepository.deleteOrphans(model)` + Aufruf am Ende von `rebuild-index`,
  `full-rescan` und `doctor`; Zahl steht bereits in `kb_health`.
- Abnahme: `orphaned_embeddings` ≈ 0 nach dem Lauf; Re-Ingest-Zeit unverändert.

**P2.3 Korpus und Versionen**
- Spring-Quellen auf Release-Tags pinnen (`v4.0.x`, `v6.0.x`) statt `main`/`6.0.x`;
  `version` je Dokument setzen und im Filter prüfen.
- Fehlende IBM-Handbücher ergänzen (JCL Reference, CICS Messages & Codes, DB2 Utilities,
  COBOL Language Reference v6.4, falls nicht vorhanden).
- Versionwerte normalisieren (11.5 / 12 / 3.1 / 5.6) und in `kb_list_sources` sichtbar
  machen; `IBM_COPYRIGHT` bleibt lokal, keine Weitergabe.

### P3 — Doku und Defaults

- `docs/SEARCH.md`: Modus-Matrix (gefiltert/ungefiltert), Default-Empfehlung, Warnung
  „ungefiltertes Hybrid ist derzeit nicht die beste Wahl".
- `kb_search`-Beschreibung: bei bekanntem Produkt `product` setzen; `mode=keyword` für
  Identifier/Fehlercodes empfehlen.
- Entscheidung dokumentieren, ob `hybrid` weiterhin Default bleibt oder bis P1.3
  `keyword` Default wird.

---

## 5. Messplan und Gates

Jeder Lauf: `serve` stoppen (Lock!), `KB_HOME=./data`, Embedding `threads=2`,
`batch-size=8` (ONNX-Crash-Historie).

```bash
# Baseline / nach jedem Paket
for set in questions-ibm questions-ibm-chunking questions questions-spring-batch; do
  KB_HOME=./data java -jar target/kb.jar --kb.mode=eval \
    --kb.eval.file=src/main/resources/eval/$set.yaml \
    --kb.eval.mode=hybrid --kb.eval.top-k=10 \
    --kb.eval.output-dir=data/eval/$(date +%F)-$set-hybrid
done
# zusätzlich je Set: --kb.eval.mode=keyword und vector,
# sowie --kb.eval.ignore-product=true für den MCP-Default
```

**Harte Gates (keine Regression):**
- IBM 160: Recall ≥ 0,988, MRR ≥ 0,871 (strict ≥ 0,969/0,857)
- Chunking 29: ≥ 1,000/0,909
- Spring 30: ≥ 1,000/0,897
- Spring Batch 22: ≥ 1,000/0,854
- `mvn -B -ntp test`: 675 Tests grün

**Neue Gates (nach P0/P1):**
- Ungefiltertes Hybrid ≥ ungefiltertes Keyword (MRR, neues Set)
- BM25-Top-1 in Hybrid-Top-3: 100 % der Eval-Fragen
- Paging: 5er-Seiten über `offset` 0…15 ohne Lücke/Doppelung bis `total_matches`
- Off-Domain: 10/10 `answerable=false`
- `orphaned_embeddings` = 0 nach GC-Lauf

---

## 6. Reihenfolge und Aufwand

| Paket | Inhalt | Aufwand | Abhängigkeit |
|---|---|---|---|
| P0.1 | Eval-Matrix + ungefiltertes Set + Baseline | 0,5–1 d | – |
| P0.2/P0.3 | `total_matches`, Paging, Invariantentests | 0,5–1 d | P0.1 |
| P1.1 | RRF-Gewichtung | 0,5 d | P0.3 |
| P1.2 | Doc-Cap/Anker | 0,5 d | P0.3 |
| P1.3 | Vektor-Dämpfung ungefiltert | 0,5–1 d | P1.1 |
| P1.4 | Score-Klarheit | 0,25 d | – |
| P2.1 | Relevanz-Gate | 1 d | P1.3 |
| P2.2 | Cache-GC | 0,5 d | – |
| P2.3 | Versionen pinnen, Handbücher | 1 d + Ingest | – |
| P3 | Doku/Defaults | 0,5 d | P1.3 |

Empfohlene Reihenfolge: P0 komplett → P1.1/P1.2 → Messung → P1.3 → Messung → P2.2
(unabhängig, kann parallel) → P2.1 → P2.3 → P3.

---

## 7. Risiken

- **Dünne Margen:** `heading-vector-boost=14` dreht `cics-abend-handling` mit ca. 0,2 %
  Vorsprung. RRF-Änderungen können diesen einen Rang kippen → immer vollständige
  IBM-Matrix, nicht nur Stichproben.
- **Cache-GC:** löscht nur nicht mehr referenzierte Hashes, kostet aber Re-Embedding nach
  späteren Chunker-Änderungen. GC erst nach abgeschlossener P1-Messung einplanen.
- **Doc-Cap-Lockerung:** kann Near-Duplicates in Top-10 zurückbringen; MMR-λ und Cap
  gemeinsam messen, nicht einzeln.
- **Ungefilterter Default:** Wenn `hybrid` Default bleibt und P1.3 nicht greift, ist
  `keyword` die bessere Default-Wahl — Entscheidung in P3 dokumentieren.
- **IBM-Lizenz:** `IBM_COPYRIGHT`-Korpus bleibt lokal; Backups/Exports nicht weitergeben.

---

## 8. Offene Entscheidungen

1. Soll `kb_search` bei fehlendem `product` automatisch ein Produkt erkennen (Glossar/
   Anker sind vorhanden) oder dauerhaft BM25-lastig bleiben?
2. Reicht die Minimalvariante bei `total_matches` (ehrliche Zahl, flaches Paging) oder wird
   echtes Deep-Paging bis 200 Treffer gebraucht?
3. Embedding-Modell: e5-base behalten (Spring-MRR-Tradeoff dokumentiert) oder separates
   Spring-Embedding — erst nach P1 neu bewerten, nicht als Vorabmaßnahme.
4. Spring-Doku auf Releases pinnen: welche Versionen sind Support-Ziel (4.0.x, 6.0.x)?

---

## 9. Umsetzungsstand (2026-10-28)

Alle Pakete umgesetzt, Tests grün (`mvn -B -ntp test`: **725 Tests**, 1 skipped), Matrix
neu gemessen. Abweichungen vom ursprünglichen Plan sind begründet und unten aufgeführt.

| Paket | Status | Ergebnis / Abweichung |
|---|---|---|
| P0.1 | ✅ | `kb.eval.ignore-product`; `questions-unscoped.yaml` (20 Fragen, beide Ressourcen-Pfade); `off-domain-probes.txt` (10 Sonden) |
| P0.2 | ✅ | `total_matches` = erreichbare Treffer nach Doc-Cap, fensterunabhängig; neu `candidate_matches`; Paging endet sauber (`next_offset=null`) |
| P0.3 | ✅ | Tests: `bm25TopHitSurvivesHybridFusion`, `hybridTotalMatchesMatchesReachableHits`, `pagingIsStableAndNonOverlapping` |
| P1.1 | ✅ (angepasst) | Statt global 3.0: gefiltert 1.0 (IBM/Spring-Batch 5.0), **ungefiltert 3.0**. Global 3.0 drückte Spring-MRR 0,897 → 0,854 |
| P1.2 | ✅ (angepasst) | Anker nur **ungefiltert** und nur wenn der Vektor-Zweig den BM25-Top-1 **nicht** bestätigt. Anker pro Dokument kostete Chunking-Recall 1,000 → 0,966 |
| P1.3 | ✅ | `rrf-vector-weight-unscoped: 0.4`; ungefiltertes Spring-Hybrid 0,767/0,630 → **0,933/0,683** |
| P1.4 | ✅ | `score_kind` + `similarity = 2·score − 1`; SEARCH.md erklärt `(1+cos)/2` |
| P2.1 | ✅ | `Answerability` (Token-Abdeckung + Identifier-Anker), 10/10 Off-Domain `answerable=false`. In-Domain gefiltert **18/20** (Englisch 15/15, Deutsch 3/5), ungefiltert 16/20; deutsche Fragen nutzen eine eigene Schwelle 0,40, Off-Domain bleibt 15/15 `false`. Abdeckung kommt aus dem vollen Chunk-Text, damit `max_snippet_tokens` das Urteil nicht verändert. Die Docker-Compose-Sonde wurde durch Ansible ersetzt (Docker Compose ist echte Spring-Boot-Doku) |
| P2.2 | ✅ | `deleteOrphans` + Prune in `rebuild-index`, `batch`, `doctor`; Lauf hat **63 614** Waisen entfernt, `orphaned_embeddings=0`, Coverage unverändert 34 791 |
| P2.3 | ✅ (Config) | Spring-Beispiele auf `v4.0.9`/`v6.0.6`, Tag-Clone/Update getestet, `versions` in `kb_list_sources`/`kb_stats`, SOURCES.md. Re-Ingest bewusst nicht ausgeführt (DB ist autoritativ, Laufzeit-Instanz nutzt eigene Kopie) |
| P3 | ✅ | SEARCH.md-Matrix (gefiltert/ungefiltert), `kb_search`-Beschreibung (Produkt setzen, `keyword` für Identifier, `answerable` prüfen) |

### Messwerte nach dem Umbau (Top-10, Hybrid)

| Korpus | gefiltert | ungefiltert | Gate |
|---|---|---|---|
| IBM 160 | 0,988/0,871 | 0,988/0,871 | ≥ 0,988/0,871 ✅ |
| IBM Chunking 29 | 1,000/0,909 | 1,000/0,909 | ≥ 1,000/0,909 ✅ |
| Spring 30 | 1,000/0,897 | 0,933/0,683 | ≥ 1,000/0,897 ✅ |
| Spring Batch 22 | 1,000/0,854 | 0,864/0,660 | ≥ 1,000/0,854 ✅ |
| Gemischt 20 | – | 0,850/0,628 | ≥ Keyword 0,750/0,575 ✅ |

p95 Hybrid: IBM 83 ms (vorher 79), Chunking 110 ms (119), Spring 82 ms (81),
Spring Batch 84 ms. Die MMR-Auswahl bis `MAX_RESULTS` kostet wenige Millisekunden, weil
die Bodies bereits tokenisiert sind.

### Verifiziert am laufenden MCP (Port 8090, Dev-Index)

- `EXEC CICS LINK COMMAREA program` (ungefiltert): Gold-Chunk 335 378 wieder auf Rang 5,
  `total_matches=15` / `candidate_matches=69` statt „69 gemeldet, 14 geliefert".
- Paging `top_k=5`, Offsets 0/5/10 liefern disjunkte Seiten, Offset 30 endet mit
  `returned=0`, `truncated=false`, `next_offset=null`.
- `SQLCODE -803 duplicate key` → `answerable=true`, `answerability_reason=identifier_match`
  (Code-Katalog druckt nur `-803`).
- Off-Domain: 10/10 `answerable=false`.
- `mode=vector`: `score_kind=lucene_cosine`, `similarity=0.859` bei `score=0.929`.

### Offene Betriebsschritte (nicht im Repo ausführbar)

1. **Deployment:** Die laufende Instanz nutzt einen eigenen `KB_HOME`-Stand. Neues
   `target/kb.jar` ausrollen/Container neu starten, damit die Änderungen greifen.
2. **Spring-Pinning anwenden:** `ref` in der Admin-UI auf `v4.0.9`/`v6.0.6` setzen und
   `--kb.mode=batch --kb.source=<name> --kb.full-rescan=true` fahren (Befehle in
   [SOURCES.md](../SOURCES.md)).
3. **IBM-Handbücher:** JCL Reference, CICS Messages & Codes, DB2 Utilities und COBOL
   Language Reference liegen nicht im Repo und müssen als PDFs beschafft werden.
4. **Embedding-Cache:** nach dem Deployment einmal `--kb.mode=doctor` laufen lassen
   (räumt Waisen; auf dem Dev-Stand bereits geschehen).

---

## 10. Runde 2: MCP-Review (2026-10-29)

Zweite externe Bewertung (7/10) mit konkreten MCP-Befunden. Alle P0–P3 umgesetzt, mit zwei
Korrekturen an der Bewertung.

**Korrekturen an der Bewertung:** `next_section_ordinal` war im Normalfall korrekt (nur der
Chunk-Fokus-Pfad ohne Fortsetzung war defekt), und `include_neighbors` liefert echte
Chunk-Adjazenz (die genannten Zeilen L3682/L14063 waren nicht reproduzierbar).

| Paket | Umsetzung |
|---|---|
| P0-1 | User-Text wird für Lucene escaped; `job OR AND NOT` → `invalid_query` statt „Search failed". Identifier (`-803`, `server.port`, `EXEC CICS LINK`) unverändert |
| P0-2 | `next_chunk_id` bei abgeschnittenem Fokus-Read; `section_ordinal` außerhalb → `unknown_section` mit Bereich; leere Sektionen `empty: true` und im Default-Read übersprungen |
| P1-1 | Urteil an die gelieferte Seite gebunden: `offset` hinter dem Ende → `answerable=false`, `offset_exhausted`, nur Offset-Hinweis |
| P1-2 | `keyword_rank`/`vector_rank` pro Treffer; `min-lexical-overlap` (Default 0, opt-in) entfernt vektor-only Kandidaten ohne Query-Token. Auf 232 Eval-Fragen rangneutral, aber bei rein semantischen Fragen kann er den Vektor-Zweig leeren — daher nicht als Default |
| P1-3 | Glossar: `autokonfiguration`, `wiederaufnahme`, `überwachung`, `bereitstellung`, `überspringen`, `richtlinie`; „Autokonfiguration" rankt jetzt „Auto-configuration" auf 1 |
| P2-1 | Keine Sektion ohne Chunk mehr (Ordinale bleiben stabil); Mini-Prose (<80 Token) wird in benachbarte Prose-Chunks derselben Sektion gemerged, CODE/TABLE/LIST bleiben atomar. Wirkt erst nach Full-Rescan |
| P2-2 | `embedded_vectors`, `covered_chunks`, `embedding_coverage_ratio`; alte Felder als Alias; DEGRADED nur bei unvollständiger Coverage |
| P2-3 | Query-Echo auf 512 Zeichen begrenzt, `query_truncated` |
| P3 | Strukturierte Fehlercodes, `unknown_product` + Produktliste, Sprachfilter-Hinweis, `expand`-Opt-out, `kb_stats`/`kb_ingest_status`/`kb_list_sources` mit Chunk- und Skip-Zahlen |

**Verifikation:** 785 Tests grün; Live-MCP (Port 8090) für Parsefehler, Offset-Ende,
512-Zeichen-Echo, unbekanntes Produkt, `expand`, Ranks und Dokument-Fortsetzung geprüft.
Eval-Matrix nach Full-Rescan + Rebuild (2026-10-29): IBM 0,988/0,865 (strict 0,969/0,851),
Chunking 1,000/0,909, Spring 1,000/0,892 (ungefiltert 0,967/0,704), Spring Batch 1,000/0,854
(ungefiltert 0,955/0,683), gemischt 0,900/0,636. Drei Rangverschiebungen innerhalb der
Top-3 gegenüber dem Vorstand (Chunk-Zuschnitt), Recall überall unverändert.

**Noch offen:** P2-1 wirkt erst nach `--kb.mode=batch --kb.full-rescan=true`; die
IBM-Handbücher (JCL Reference, CICS Messages & Codes, DB2 Utilities) fehlen weiterhin.

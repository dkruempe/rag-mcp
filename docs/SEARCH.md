# Suche und Evaluation

**Bezug:** [Dokumentations-Hub](README.md) · [PLAN.md §7](../PLAN.md#7-suche-und-index) · [ARCHITECTURE.md](ARCHITECTURE.md) · [CHUNKING-PHASE2.md](CHUNKING-PHASE2.md)

## Suchmodi

| Modus | Verhalten | Wann |
|---|---|---|
| `keyword` | BM25 mit Identifier-Boost, keine Vektoren | ohne Modell; exakte Identifier; Debugging |
| `hybrid` | BM25 + Body-KNN, RRF, Heading-Rerank, MMR | Default für `kb_search` und die UI |
| `vector` | nur Cosine-KNN | semantische Fragen, Modell vorhanden |

Ohne Query-Vektor (Modell fehlt/deaktiviert) fallen `hybrid` und `vector` sichtbar auf
`keyword` zurück. `structuredContent.mode` bzw. die UI zeigen den tatsächlich verwendeten
Modus.

## Query-Pipeline

```
Query
  ├─ Normalisieren (NFKC, strip, ≤ 512 Zeichen)
  ├─ Identifier erkennen (SQLCODE, SQLSTATE, EXEC CICS, DFH*, CODE-803-Muster)
  ├─ Glossar expandieren (Deutsch → Englisch, term_alias)
  ├─ BM25: title, heading_path, body, body_stemmed + Identifier/Phrasen/Produktanker
  ├─ Body-KNN: multilingual-e5-base, Top 50
  ├─ RRF: score = Σ w_i / (60 + rank_i)
  ├─ Heading-Token-Rerank (IBM, Query-/Heading-Overlap)
  ├─ Heading-Vektor-Rerank (IBM, pro Dokument normalisiert)
  ├─ MMR (Hybrid; λ = 0,9) + Doc-Cap
  └─ Snippet + Zitation
```

### BM25

- Felder und Defaults: `title^3.0`, `heading_path^2.0`, `body^1.0`, `body_stemmed^1.5`.
- IBM-Produkte (`db2`, `cics`, `cobol`, `zos`) nutzen OR plus technische Phrase-Boosts;
  Spring/andere nutzen AND.
- Identifier werden als exakte Terme erkannt und als MUST verwendet; bei 0 BM25-Treffern
  gibt es einen einmaligen Retry ohne Identifier.
- Produktanker (reine Query-Boosts):
  - COBOL-Statement-Namen → `<verb> statement`-Heading + `title:"language reference"`.
  - Db2-SQL-Statements → SQL Reference; Db2-CLP-Kommandos → Command Reference.
  - z/OS-Facility-Begriffe → passende Heading-Phrasen.
  - CICS-Kommandos (`RETURN`, `LINK`, `XCTL`, …) → Heading/Body.
  - Db2 `SQLCODE`/`SQLSTATE` → SQL Reference.

### Vektoren

- Modell: `multilingual-e5-base`, 768 dim, int8 ONNX, ~266 MB.
- Query-Präfix `query: `, Passagen `passage: `; Vektoren mean-gepoolt und L2-normalisiert.
- Cache in Derby, Schlüssel `(chunk_hash, model)`. Heading-Vektoren: `model` mit Suffix
  `#heading`.
- Ohne Modell bleibt `keyword` die stabile Baseline.

### Fusion und Reranking

- **RRF:** `score = Σ w_i / (60 + rank_i)`; Default `w=1.0`, BM25 `w=5.0` für IBM.
- **Heading-Token-Rerank:** `score *= 1 + |Query ∩ Heading| / |Query|`, IBM-only,
  englisch gestemmt, Identifier-Queries unverändert.
- **Heading-Vektor-Rerank:** Kosinus Query ↔ gespeicherter Heading-Vektor, **pro Dokument**
  min-max-normalisiert, `score *= 1 + 3.0 · norm`, IBM-only. Der Vektor liegt als binäres
  `StoredField` in Lucene, damit jeder Kandidat exakt bewertet wird.
- **MMR:** `λ=0.9`, Relevanz aus dem Fusions-Score, Ähnlichkeit als Jaccard der Body-Token,
  Doc-Cap 2 (IBM produktbezogen 4). `λ=1.0` schaltet die Diversität ab.

### Zitate

Jeder Treffer enthält:

```json
{
  "doc_id": 108,
  "heading_path": "IBM Db2 V11.5: SQL Reference > Chapter 1. SQL > Statements > LOCK TABLE",
  "lines": {"start": 3583, "end": 3583},
  "pages": {"from": 1764, "to": 1764},
  "citation": "[108:L3583-L3583]"
}
```

`kb_get_document` löst den Zeilenbereich auf; die UI nutzt `/document/108#L3583-L3583`.
Bei PDFs liefert `kb_search` zusätzlich `pages` (`from`/`to` oder `null`) und die Suche
zeigt den Seitenbereich als `S. 1764-1764`. **27 781 von 28 613** Bestands-Chunks haben
Seiten; der Rest bleibt `null` (u. a. HTML-Quellen ohne Seitenmetadaten).

## Filter

`kb_search` und die UI unterstützen:

- `product`: `db2`, `cics`, `cobol`, `zos`, `spring-boot`, `internal`, …
- `lang`: `en`, `de`
- `license_tag`: z. B. `APACHE2`, `IBM_COPYRIGHT`, `COMPANY_INTERNAL`
- `top_k`: 1–20 (MCP-Default 8)
- `mode`: `hybrid`, `keyword`, `vector`
- `max_snippet_tokens`: 40–1000 (Default 300)

Bei bekanntem Produkt immer `product` setzen: Es aktiviert die produktspezifischen Gewichte,
Anker und den Doc-Cap.

## Glossar-Expansion

Deutsche Fragen über englischen Handbüchern werden vor BM25 **und** Embedding um englische
Fachbegriffe erweitert. Quelle ist `term_alias`; die Seed-Datei
`src/main/resources/db/seed-term-alias.sql` wird bei jedem Start idempotent nachgezogen
(aktuell ~140 Begriffe). Eigene Synonyme als zusätzliche Zeilen anlegen, nicht Seed-Zeilen
löschen – sie werden beim nächsten Start wieder ergänzt.

```sql
-- product ist optional; NULL = alle Produkte
INSERT INTO term_alias (term_de, term_en, product)
VALUES ('sperre', 'lock', 'db2');
```

Regeln: Whole-Word-Matching (kein Treffer in `Tabellenspalte` für `tabelle`),
case-insensitiv, maximal `kb.search.glossary-max-terms` Ergänzungen, keine Duplikate.
Die Erweiterung landet nur im Suchpfad; `query_log` und MCP-Antwort zeigen die
Originalfrage. Neue Aliase werden beim nächsten Prozessstart geladen.

| Feld | Default | Bedeutung |
|---|---|---|
| `kb.search.glossary-enabled` | `true` | Expansion an/aus |
| `kb.search.glossary-max-terms` | `12` | Obergrenze der Ergänzungen |

## Evaluation

Das Golden-Set liegt in
[`src/test/resources/eval/questions.yaml`](../src/test/resources/eval/questions.yaml)
(30 Spring-Fragen),
[`questions-ibm.yaml`](../src/test/resources/eval/questions-ibm.yaml) (160 IBM-Fragen) und
[`questions-ibm-chunking.yaml`](../src/test/resources/eval/questions-ibm-chunking.yaml)
(29 Struktur-Fragen für Tabellen, Code, Fehler, mehrseitige Abschnitte, Syntax und Headings).

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid
```

Der Lauf misst gegen den **Live-Index**. Fehlende Dokumente werden `invalid` (Exit 2), nicht
still zu null gezählt. Der Warmup wird separat ausgewiesen und zählt nicht in p50/p95.
`--kb.eval.diagnostics=true` schreibt `eval-diagnostics.md` mit den Top-K-Treffern je Frage.

### Fragenschema

```yaml
- id: config-import                 # optional, sonst q-01 …
  question: "How do I load an extra configuration file with spring.config.import?"
  category: identifier              # identifier | en-natural | de-paraphrase |
                                    # table | code | error | multi-page | syntax | heading
  source: spring-boot-docs          # kb.sources[].name
  external_id: features/external-config.adoc   # ODER title_regex
  heading_contains: "Importing Additional Data"
  must_contain_terms: ["spring.config.import"]
```

- `external_id` wird exakt aufgelöst; fehlt die ID, akzeptiert der Runner einen eindeutigen
  Pfad-Suffix. Mehrdeutige Suffixe sind `invalid`, nicht geraten.
- `heading_contains` prüft den gespeicherten Heading-Pfad. Richtige Seite, falscher
  Abschnitt zählt **nicht**.
- `must_contain_terms` wird gegen den vollständigen Chunk-Text geprüft (nicht nur das
  Snippet) und ist ein Präzisions-Diagnosewert, kein Bestandteil von Recall/MRR.
- Unbekannte YAML-Felder sind ein Fehler, damit Tippfehler das Set nicht still schwächen.

### Aktuelle Messwerte (2026-10-25, e5-base + Produktanker)

| Korpus | Recall@10 | MRR@10 | p95 warm |
|---|---|---|---|
| IBM 160 | **0,825** | **0,705** | 130 ms |
| IBM 160, strict Substring | 0,800 | 0,689 | 130 ms |
| Spring 30 | **1,000** | **0,903** | 133 ms |

Kategorien IBM (Recall/MRR): identifier 0,938/0,822, en-natural 0,793/0,662,
de-paraphrase 0,733/0,637. Citation resolvable 100 %.

**Spring-Tradeoff:** Mit e5-small lag der Spring-MRR bei 0,933. Der Rückgang auf 0,903 ist
ein bewusster Tradeoff des e5-base-Upgrades; Recall bleibt 1,000. Rollback: siehe
[PLAN.md Anhang F](../PLAN.md).

### Chunking und Parser (Phase 1)

Das 160er-Set misst vor allem Abschnittstreffer. Für Chunker- und Parser-Änderungen gibt es
deshalb ein separates **Regressionsset**:
[`questions-ibm-chunking.yaml`](../src/test/resources/eval/questions-ibm-chunking.yaml)
mit **29 Fragen** – `table` 7, `code` 6, `error` 4, `multi-page` 5, `syntax` 6,
`heading` 1. Der Eval-Kategorie-Enum kennt diese sechs Werte.

**Baseline** auf dem Default-Index (350-Token-Chunks, Boilerplate-Filter, e5-base, Hybrid):

| Korpus | Fragen | Recall@10 | MRR@10 | p95 warm |
|---|---|---|---|---|
| IBM Chunking | 29 | **0,966** | **0,834** | 169 ms |

| Kategorie | Fragen | Recall@10 | MRR@10 |
|---|---|---|---|
| `table` | 7 | 1,000 | 0,893 |
| `code` | 6 | 1,000 | 0,917 |
| `error` | 4 | 0,750 | 0,625 |
| `multi-page` | 5 | 1,000 | 0,720 |
| `syntax` | 6 | 1,000 | 1,000 |
| `heading` | 1 | 1,000 | 0,333 |

Die schwächsten Stellen sind `error` (Recall), mehrseitige Abschnitte (MRR) und die einzelne
`heading`-Frage. Das Set ist eine Regressionsbasis, kein Tuning-Set.

**IBM-Boilerplate-Filter.** Der Chunker verwirft für IBM-Produkte (`db2`, `cics`, `cobol`,
`zos`) die Abschnitte Contents, Notices, Trademarks, Index, Preface, About this book,
Bibliography sowie TOC-artige Abschnitte. Diese Kapitel enthalten viele Suchbegriffe, aber
keine Antworten.

- Chunks **30 382 → 28 613**, Index ca. 6 % kleiner.
- IBM 160 bleibt **0,825/0,704** – neutral, keine Regression.
- `kb.ingest.drop-boilerplate` (Default `true`) ist produktbezogen; andere Quellen bleiben
  unverändert. Der Filter ändert den Text der verbleibenden Chunks nicht, der
  Embedding-Cache bleibt also gültig.

**Verworfen: reine Linien-Heuristiken.** Tabellen-, Code-, Listen- und Abschnitts-Splits
nur anhand von Textzeilen wurden gemessen und zurückgenommen: Auf dem Db2-Subset fiel der
Hybrid-MRR von **0,835 auf 0,810**. Ohne Font- und X-Positionsdaten lassen sich Tabellen und
Fließtext nicht zuverlässig trennen.

**Experimenteller Layout-Extraktor.** `PdfLayoutExtractor` rekonstruiert mit PDFBox aus
Fontgröße, Fettdruck und X-/Y-Position Blöcke vom Typ `HEADING`, `PROSE`, `CODE`, `TABLE`,
`LIST` und `CAPTION`. Er ist über `kb.ingest.pdf-layout` verdrahtet, Default **`false`**.
In Phase 2 wurde daraus der Abschnittssplit gebaut: `NormBlock.Heading` und
`PdfOutlineParser` teilen eine Seite am passenden Heading, Text davor bleibt beim
vorherigen Abschnitt. Der Db2-Keyword-A/B blieb ohne Gewinn (**0,911 → 0,910**), deshalb
bleibt der Pfad aus. Details: [CHUNKING-PHASE2.md](CHUNKING-PHASE2.md#8-ergebnis-2026-10-25).

#### Phase 2 (2026-10-25)

**WP1 aktiv.** Schema v2 ergänzt `chunk.page_from`/`page_to` (nullable INT). Die Migration
ist idempotent und füllt die Werte aus `section.page_from/page_to` zurück; `schema_version`
steht auf 2. Chunk-Hash und Embeddings ändern sich nicht, der Lucene-Index muss aber neu
gebaut werden. `kb_search` liefert `pages: {"from": N, "to": M}` (oder `null`), die UI
zeigt `S. 1764-1764`; der LOCK-TABLE-Treffer in Dokument 108 ist das Beispiel.

**WP2/WP3 ohne Gewinn.** Layout-Blöcke und Abschnittssplit sind implementiert, aber
`kb.ingest.pdf-layout=false` bleibt Default: Db2-Keyword **0,911 → 0,910**. Budget 500
gegen 350: **0,911 → 0,911**. Wegen des verfehlten Keyword-Gates gab es keinen
Hybrid-Lauf; Default bleibt **350**. Aus Phase 2 wird **kein Retrieval-Gewinn** abgeleitet.

**Messwerte unverändert:** IBM 160 0,825/0,704 im letzten Lauf (der vorherige Lauf zeigte
0,705), Chunking 29 0,966/0,834, Spring 30 1,000/0,903; `mvn test` 325 Tests, 0 Fehler.
Nächster Hebel ist ein anderes Embedding/Chunking, nicht dieser Parser.

## Tuning

| Ziel | Hebel | Wirkung / Risiko |
|---|---|---|
| Mehr Recall | `kb.search.mmr-lambda` ↑ (0,9 → 1,0), Doc-Cap ↑, mehr Kandidaten | weniger Diversität, mehr Near-Duplicates |
| Mehr Abschnittspräzision (IBM) | `heading-vector-boost` ↑ (3,0 → 5,0) | Overfit-Gefahr; COBOL-Dokumentfehler bleiben |
| exakte Identifier | `identifier-boost=true`, Produktfilter setzen | – |
| deutsche Fragen | `term_alias` pflegen, `glossary-max-terms` ↑ | keine Modelländerung nötig |
| anderes Embedding | e5-small (384) / e5-base (768) / bge-m3 (1024) | neuer Index + Neu-Embedding bei Dimensionswechsel |
| Reranking | `kb.rerank.*` (Cross-Encoder) | gemessen negativ, standardmäßig aus |

Jede Änderung gegen das Golden-Set messen, nicht nach Gefühl. Für Tuning/Validierung
80/80 splitten; das 160er-Set nicht gleichzeitig zum Tunen und Validieren verwenden.

## Cross-Encoder (Option B)

Die Infrastruktur liegt bereit (`kb.rerank.*`, `scripts/download-reranker.sh`), ist aber
**deaktiviert**. Gemessene Varianten:

| Modell | MRR@10 | p95 warm |
|---|---|---|
| mMARCO MiniLM L12 (Snippet+Heading) | 0,646 | 294–565 ms |
| mMARCO MiniLM L12 (nur Heading) | 0,664 | 294–565 ms |
| BGE-reranker-base int8 | 0,664 | 1180 ms |
| jina-reranker-v1-tiny-en | 0,664 | 294 ms |

Alle blieben unter 0,705 und/oder über dem p95-Budget von 150 ms. Nicht erneut verfolgen,
solange kein Modell das Budget hält.

## Grenzen

- Kein Query-Cache (Caffeine geplant), kein AppCDS.
- `kb_search` hat keine Offset-Pagination; neue Query statt Schein-Cursor.
- Die Heading-Vektor-Rettung wirkt nur innerhalb eines Dokuments; COBOL-Fehler zwischen
  Language Reference und Programming Guide bleiben.
- Semantische Fragen ohne Fachbegriff („jede Zeile löschen“ → `TRUNCATE`) bleiben schwer.
- `de-paraphrase` ist mit 0,733/0,637 gut, aber nicht auf dem Niveau von `identifier`.
- Ein Modellwechsel auf 1024 dim erfordert neuen Lucene-Index und Neu-Embedding.

## Nächste Hebel

1. **G** Chunking/Parser – Phase 1 umgesetzt: 29-Fragen-Regressionsset, IBM-Boilerplate-Filter,
   Layout-Extraktor (opt-in). Phase 2: Chunk-Seitenbereiche aktiv (Schema v2), Layout-Split
   und Budget 500 ohne Messgewinn und daher aus. Nächster Hebel ist ein anderes
   Embedding/Chunking, kein weiterer Layout-Split an diesem Parser.
2. **F** Gold-Ambiguitäten bereinigen – Bewertungs-Hygiene, max. +0,01.
3. Stärkeres Embedding (bge-m3) – optional, teuer.
4. Spring-MRR zurück auf 0,933: eigenes Embedding oder Dual-Vektor-Index; derzeit bewusst
   offen.

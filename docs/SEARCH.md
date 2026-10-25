# Suche und Evaluation

**Bezug:** [Dokumentations-Hub](README.md) · [PLAN.md §7](../PLAN.md#7-suche-und-index) · [ARCHITECTURE.md](ARCHITECTURE.md)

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
  "citation": "[108:L3583-L3583]"
}
```

`kb_get_document` löst den Bereich auf; die UI nutzt `/document/108#L3583-L3583`. Bei PDFs
sind `page_from`/`page_to` zusätzlich gepflegt, wenn eine Outline vorhanden ist.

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
(30 Spring-Fragen) und
[`questions-ibm.yaml`](../src/test/resources/eval/questions-ibm.yaml) (160 IBM-Fragen).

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
  category: identifier              # identifier | en-natural | de-paraphrase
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

1. **G** Chunking/Parser (PDF-Tabellen, kleinere Chunks) – potenziell hoch, aber Rescan.
2. **F** Gold-Ambiguitäten bereinigen – Bewertungs-Hygiene, max. +0,01.
3. Stärkeres Embedding (bge-m3) – optional, teuer.
4. Spring-MRR zurück auf 0,933: eigenes Embedding oder Dual-Vektor-Index; derzeit bewusst
   offen.

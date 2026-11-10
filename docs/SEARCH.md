---
status: active
updated: 2026-11-10
supersedes: []
---

# Suche und Evaluation

**Bezug:** [Dokumentations-Hub](README.md) · [PLAN.md §7](../PLAN.md#7-suche-und-index) · [ARCHITECTURE.md](ARCHITECTURE.md) · [CHUNKING-PHASE2.md](archive/plans/2026-10-25-chunking-phase2.md) · [PDF-QUALITY.md](PDF-QUALITY.md)

## Suchmodi

| Modus | Verhalten | Wann |
|---|---|---|
| `keyword` | BM25 mit Identifier-Boost, keine Vektoren | ohne Modell; exakte Identifier; Debugging |
| `hybrid` | BM25 + Body-KNN, RRF, Heading-Rerank, MMR | Default für `kb_search` und die UI |
| `vector` | nur Cosine-KNN | semantische Fragen, Modell vorhanden |
| `deep` | `hybrid` + Passage-Rerank-Kaskade (Cross-Encoder) | opt-in für schwierige Fragen; +~0,35 s p95 |

Ohne Query-Vektor (Modell fehlt/deaktiviert) fallen `hybrid` und `vector` sichtbar auf
`keyword` zurück. `structuredContent.mode` bzw. die UI zeigen den tatsächlich verwendeten
Modus. `deep` ist ein rein clientseitiges Opt-in: Es löst zu `hybrid` auf und läuft
unabhängig von `kb.search.passage-rerank.enabled`, Produkt-Scope und Trigger. Fehlt das
Rerank-Modell oder scheitert die Kaskade, bleibt es bei `hybrid`; die Antwort zeigt dann
`requested_mode=deep`, `mode=hybrid`, `passage_reranked=false`. `score_kind` ist bei
erfolgreichem Rerank `passage_rerank` (Sigmoid 0–1), sonst die Skala des aufgelösten
Modus. `score_raw`/`score_boost` entfallen bei `passage_rerank`.

## Query-Pipeline

```
Query
  ├─ Normalisieren (NFKC, strip, ≤ 512 Zeichen)
  ├─ Identifier erkennen (SQLCODE, SQLSTATE, EXEC CICS, DFH*, CODE-803-Muster)
  ├─ User-Text für Lucene escapen (AND/OR/NOT, Klammern, Quotes, Wildcards)
  ├─ Glossar expandieren (Deutsch → Englisch, term_alias)
  ├─ Funktionswörter entfernen (DE+EN; Identifier, Quotes und Lucene-Syntax bleiben)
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
- IBM-Produkte (`db2-luw`, `db2-zos`, `db2` als Alias für beide, `cics`, `cobol`, `zos`)
  nutzen OR plus technische Phrase-Boosts; Spring/andere nutzen AND.
- Identifier werden als exakte Terme erkannt und als MUST verwendet; bei 0 BM25-Treffern
  gibt es einen einmaligen Retry ohne Identifier.
- Nackte SQL-Codes (`-917`) werden ebenfalls erkannt: Katalogzeilen
  (`-917 BIND PACKAGE FAILED …`) erzeugen index-seitig `sqlcode -917`/`sqlcode 917`,
  query-seitig zählt auch ein alleinstehender Code. Wenn der Highlighter den Code nicht
  zeigt, zentriert der Snippet-Extraktor das Fenster auf die Katalogzeile. Nach Änderungen
  an den Identifier-Feldern genügt `--kb.mode=rebuild-index` (kein Re-Parse/Re-Chunking).
- Produktanker (reine Query-Boosts):
  - COBOL-Statement-Namen → `<verb> statement`-Heading + `title:"language reference"`.
  - Db2-SQL-Statements → SQL Reference; Db2-CLP-Kommandos → Command Reference.
  - z/OS-Facility-Begriffe → passende Heading-Phrasen.
  - CICS-Kommandos (`RETURN`, `LINK`, `XCTL`, …) → Heading/Body.
  - Db2 `SQLCODE`/`SQLSTATE` ohne konkreten Code → SQL Reference; konkrete Codes
    (`SQLCODE -803`, `SQLSTATE 42703`) → Title-Anker auf den Code-Katalog
    „Db2 12 for z/OS: Codes“. Der Anker läuft für beide Db2-Plattformen; bei
    `product=db2-luw` filtert die Produktklausel das z/OS-Codes-Book vorher aus.

### Vektoren

- Modell: `multilingual-e5-base`, 768 dim, int8 ONNX, ~266 MB.
- Query-Präfix `query: `, Passagen `passage: `; Vektoren mean-gepoolt und L2-normalisiert.
- Cache in Derby, Schlüssel `(chunk_hash, model)`. Heading-Vektoren: `model` mit Suffix
  `#heading`.
- **Scores:** Lucene meldet COSINE als `(1 + cos) / 2`; ein Wert von 0,92 ist also
  cos ≈ 0,84. `kb_search` weist deshalb `score_kind` (`bm25`, `rrf`, `lucene_cosine`) und
  für Vektortreffer zusätzlich `similarity = 2·score − 1` aus. Die Kosinus-Bänder des
  Korpus liegen bei 0,82–0,86, ein absoluter Schwellwert ist darauf nicht möglich.
- **Ungefilterte KNN:** Ohne Produktfilter dominieren lange, generische PDF-Chunks die
  Nachbarschaft (mean-pooled, nahe am Korpus-Zentroid). Der Vektor-Zweig wird dort auf
  `w=0.4` gedämpft; `mode=vector` bleibt ein Diagnosewerkzeug, kein Default.
- Ohne Modell bleibt `keyword` die stabile Baseline.

### Fusion und Reranking

- **RRF:** `score = Σ w_i / (60 + rank_i)`. Produktgebunden gilt `w_bm25=1.0`
  (IBM und `spring-batch` 5.0), ungefiltert `w_bm25=3.0` und `w_vector=0.4`. Der Grund:
  ein Treffer in beiden Listen sammelt zwei Terme und schlägt sonst jeden reinen
  BM25-Treffer; der lexikalisch beste Chunk verschwände hinter Vektorrauschen. Bei
  Gleichstand bleibt die BM25-Reihenfolge vor der Vektor-Reihenfolge; Chunk-IDs sind kein
  Relevanzsignal.
- **Lexikalischer Anker:** Der BM25-Top-1-Chunk bleibt vom Doc-Cap ausgenommen, aber nur
  wenn die Anfrage **ungefiltert** ist und der Vektor-Zweig ihn **nicht** bestätigt. Genau
  dieser Fall (BM25-only, in beiden Listen nicht vorhanden) wurde vorher vom Cap
  verdrängt. Ein Anker pro Dokument hat die Chunking-Recall von 1,000 auf 0,966 gedrückt
  und wurde deshalb verworfen.
- **Heading-Token-Rerank:** `score *= 1 + |Query ∩ Heading| / |Query|`, IBM-only,
  englisch gestemmt, Identifier-Queries unverändert.
- **Heading-Vektor-Rerank:** Kosinus Query ↔ gespeicherter Heading-Vektor, **pro Dokument**
  min-max-normalisiert, `score *= 1 + 14.0 · norm`, IBM-only. Der Vektor liegt als binäres
  `StoredField` in Lucene, damit jeder Kandidat exakt bewertet wird. Der Boost ist ein
  reiner Skalar (kein zusätzlicher I/O); `KB_SEARCH_HEADING_VECTOR_BOOST` überschreibt ihn.
- **Score-Transparenz:** Jeder Treffer trägt `score_raw` (Fusionswert **vor** den
  Heading-Reranks) und `score_boost` (`score / score_raw`, `1.0` ohne Boost). Der
  Heading-Vektor-Boost ist ein reiner Multiplikator (×1…15), deshalb erreichen IBM-Treffer
  mit Heading-Match typisch 1–2, während ungebuffte Spring-Treffer bei ~0.03 bleiben. Beide
  Werte sind RRF; verglichen wird `score_raw` **innerhalb einer Query**, nicht `score` über
  Produkte hinweg. `keyword`/`vector` setzen `score_raw = score` und `score_boost = 1.0`.
- **Gemischte Queries:** Beide IBM-Heading-Signale laufen nur, wenn `product` selbst ein
  IBM-Produkt ist. Ohne Produktfilter würde z. B. `Spring Batch` ein z/OS-Batch-Kapitel
  gegen Spring-Seiten pushen, die den Boost nie erhalten.
- **Strukturseiten:** `navigation-penalty` (Default 0,5) halbiert Antora-Indexseiten
  (`.../index.adoc`, `.../index.html`); `appendix-penalty` (0,5) dämpft den generierten
  App-Properties-Appendix. Beide wirken nur im Hybrid und nur auf diese URIs. Gemessen:
  Spring MRR 0,795 → 0,835; IBM, Spring Batch und Chunking unverändert. `0` schaltet
  die jeweilige Penalty ab.
- **Vektor-Degeneration:** Chunks mit weniger als zwei Buchstaben (`©`, `5.6`, Datumszeilen)
  bleiben per BM25 auffindbar, erhalten aber keinen Body-/Heading-Vektor. Ihr Mini-Embedding
  ist sonst zu fast jeder Query ähnlich und verdrängt per RRF den korrekten BM25-Treffer.
- **MMR:** `λ=0.9`, Relevanz aus dem Fusions-Score, Ähnlichkeit als Jaccard der Body-Token,
  Doc-Cap 2 (IBM produktbezogen 4). `λ=1.0` schaltet die Diversität ab. Die Auswahl läuft
  bis `MAX_RESULTS` (200), damit `total_matches` fensterunabhängig ist; Snippets werden nur
  für das angeforderte Fenster erzeugt.
- **Trefferzahlen:** `total_matches` zählt die nach dem Doc-Cap **erreichbaren** Treffer
  (fensterunabhängig), `candidate_matches` die Rohtreffer vor dem Cap. Nur so bedeutet
  `offset + returned < total_matches` zuverlässig "es gibt eine weitere Seite".
- **Herkunft pro Treffer:** `keyword_rank` und `vector_rank` (1-basiert, `null` wenn der
  Treffer im jeweiligen Zweig fehlt) machen die RRF-Reihenfolge nachvollziehbar.
- **Score-Skala:** `score_kind` sagt, was `score` bedeutet. `rrf` ist ein Fusionswert,
  kein Ähnlichkeitsmaß: ein Zweig bei Rang *r* trägt `w/(60+r)` bei, also ~0.016 bei
  Rang 1 und ~0.014 bei Rang 10 (produktgebunden, `w=1.0`); mit beiden Zweigen und
  höheren Gewichten liegen typische Werte bei **0.02–0.1**. Ein RRF-Score von 0.03 ist
  daher normal und kein Qualitätsmangel. BM25-, RRF- und Kosinus-Werte sind
  untereinander nicht vergleichbar.
- **Lexik-Guard:** `kb.search.min-lexical-overlap` (Default 0 = aus) entfernt im Hybrid
  **vektor-only** Kandidaten, deren Body weniger als N Query-Inhaltstoken enthält.
  BM25-Treffer bleiben immer. Auf allen Eval-Sets (232 Fragen) ist `1` rangneutral, aber
  eine rein semantische Frage kann null lexikalische Überlappung mit allen Passagen haben —
  dann würde der Vektor-Zweig leer und Hybrid fiele auf Keyword zurück. Deshalb bleibt der
  Guard opt-in; die Herkunft jedes Treffers zeigen stattdessen `keyword_rank`/`vector_rank`.

### Treffer-Provenienz

Jeder Treffer beschreibt sich selbst; die Felder liegen im Lucene-Index und im MCP-Hit:

| Feld | Bedeutung |
|---|---|
| `chunk_kind` | `prose`, `code`, `table` oder `list` (aus `chunk.kind`). |
| `section_ordinal` | 0-basierter Ordinal der Sektion; `null`, wenn der Chunk zu keiner Sektion gehört. Zwei Treffer mit gleichem `doc_id` und gleicher `section_ordinal` sind Geschwister einer Sektion (z. B. Katalogzeile + Prosa-Erklärung), keine Duplikate. |
| `snippets_are_excerpts` | Root-Feld `true`: `snippet` ist ein Ausschnitt des Chunk-Bodys, nie der Volltext. |
| `index_generation`, `indexed_at` | `lucene_gen`/`updated_at` aus `kb_stats`; machen veraltete Chunk-IDs sichtbar. Rein informativ, kein Ersatz für `kb_health`. `lucene_gen` ist ein Wartungszähler, kein Korpus-Fingerprint. |
| `build_sha`, `build_dirty`, `build_time`, `build_branch` | Build-Herkunft aus `git.properties`/Worktree-Marker (überschreibbar per `KB_BUILD_*`); im `kb_search`-Root, in `kb_get_document` und als `build`-Detail unter `/actuator/info`. |
| `corpus_fingerprint` | `chunk_count:document_count:max_document_rev:` plus SHA-256 über sortierte `document.id:content_hash`; in `kb_stats`, `kb_health` und `doctor`. Ändert sich nur bei geändertem Dokument-/Chunk-Inhalt, nicht bei `lucene_gen`. |

`chunk_kind` und `section_ordinal` werden beim Indexieren geschrieben: `IndexedChunk`
trägt beide, `section_ordinal` stammt aus `section.ordinal` (Join in
`JdbcChunkRepository`, **keine** Schemaänderung). Ein Index ohne diese Felder liefert
`null`; `--kb.mode=rebuild-index` reicht, um sie nachzuziehen (kein Re-Parse). Parser-,
Chunker- oder Seitenänderungen brauchen weiterhin `--kb.full-rescan=true`.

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

`kb_get_document` löst den Zeilenbereich auf und akzeptiert dafür `chunk_id` (Feld `id`
eines Treffers) oder `lines` (`L3583-L3583`); der Chunk wird auch dann gefunden, wenn er
hinter dem Standard-Token-Budget liegt. Ein Zeilenbereich ist **best effort**: Passt er
nicht exakt auf einen Chunk, löst der Service per größter Überlappung auf und markiert
das Ergebnis mit `line_range_alignment: "overlap"`, `unaligned_range: true`,
`resolved_citation` und `line_range_warning`. Für stabile Zitate über Re-Ingests hinweg
ist `chunk_id` der exakte Weg; `lines` kann nach einem Re-Ingest auf einen anderen
Chunk zeigen. `kb_get_document` liefert zusätzlich
`doc_rev`, `content_hash`, `chunk_hash`, `index_generation` und `indexed_at`. Ohne
Budget-Abbruch liefert es den
**vollständigen Chunk-Text** und ist damit die Grundlage für Urteile über Parserqualität,
Duplikate und Chunk-Inhalt; das `snippet` aus `kb_search` ist dafür zu kurz. Die Antwort
weist `truncated` und `next_section_ordinal` aus, damit ein Teil-Dokument nicht als
Volltext gilt.
Bei einem fokussierten Read (`chunk_id`/`lines`) sind benachbarte Chunks des Dokuments
standardmäßig enthalten (`include_neighbors` Default `true`; `include_neighbors=false`
liefert den nackten Chunk). Der Fokus-Chunk kommt immer, Nachbarn nur solange das
Token-Budget reicht; statt `next_section_ordinal` liefert die Antwort dann `next_chunk_id`;
`kb_get_document(chunk_id=<next_chunk_id>)` setzt exakt an der Abbruchstelle fort. Ein
`section_ordinal`-Read bleibt unverändert: dort ist `include_neighbors` Default `false`,
weil die Sektion bereits den Kontext liefert. Ein `section_ordinal` außerhalb
`0..total_sections-1` ist ein strukturierter `unknown_section`-Fehler mit gültigem
Bereich; Sektionen ohne Chunks werden
mit `empty: true` markiert und beim Lesen ohne Ordinal übersprungen. Die UI nutzt
für exakte Treffer `/document/108?chunk=<chunkId>&lines=L3583-L3583#chunk-<chunkId>` und
markiert den zitierten Chunk. `?lines=Lx-Ly` bleibt als Fallback kompatibel. Bei PDFs öffnet
`/document/{docId}/pdf/view?page=N` die Originalseite mit allen Grafiken und Vektoren
im seitenweisen Viewer; das vollständige PDF bleibt unter `/document/{docId}/pdf`
erreichbar. `pages` im Suchtreffer ist die physische PDF-Seite.

## Antwortbarkeit

`kb_search` liefert `answerable`, `confidence` und `answerability_reason`
(`no_match`, `identifier_match`, `confident`, `low_coverage`, `offset_exhausted`).
Das Urteil ist eine Eigenschaft der **Query plus der Evidenz der ersten fünf
erreichbaren Treffer**, unabhängig von `top_k` und `offset`. Nur eine Seite, die
allein wegen `offset` leer ist, liefert `answerable=false`, `confidence=0` und den
Hinweis „Offset is past the last hit; start at offset 0 or lower the offset." —
nicht die Filter-Beratung. Das Signal nutzt bewusst
keine Scores (BM25, RRF und Kosinus sind nicht vergleichbar), sondern die Abdeckung der
Query-Inhaltstoken im vollen Text der ersten fünf erreichbaren Treffer (nicht im
Anzeige-Snippet):

```
coverage_v1 = 0.6 · Abdeckung(Top-1) + 0.4 · Abdeckung(Top-5)
answerable  = identifier_anchored || coverage_v1 >= 0.55
```

`confidence` ist der gemeldete Evidenz-Wert (`evidence_confidence` ist derselbe Wert).
Unter der Regel `strict` mit verfügbaren Termstatistiken ist er IDF-gewichtet
(`confidence_basis: "idf_coverage"`, `0.6 · idfCoverageTop1 + 0.4 · idfCoverageTop5`);
sonst bleibt er der alte Skalar (`confidence_basis: "term_coverage_v1"`).
`coverage_v1` wird immer zusätzlich ausgeliefert, damit der alte Wert sichtbar bleibt.
Die Entscheidung `answerable` hängt weiterhin nur am bestehenden Gate — ein
`answerable=true` mit niedriger `confidence` ist deshalb erlaubt und kein Fehler.
Fällt die Statistik im strict-Pfad aus, ist `confidence = coverage_v1` und die Basis
`term_coverage_v1` (dokumentierter Fallback, keine stille Alternative).

Technische Großschreibung: Für `cobol`, `cics`, `jcl` und `db2`/`db2-luw`/`db2-zos`
zählt ein großgeschriebenes Query-Token wie `WHEN`, das sonst ein Stopwort oder kein
Content-Token ist, als technisches Token — aber nur, wenn die Evidenz es
**case-sensitiv** (Code, Syntaxdiagramm) enthält. Prosa-`when` und Queries ohne
Produkt-Scope lösen die Ausnahme nicht aus; die globale Stopwortliste bleibt
unverändert.

Ein exakter Identifier im Top-Treffer (`SQLCODE -803`, `DFHAC2206`, `EXEC CICS LINK`)
überstimmt die Abdeckung; Code-Kataloge, die nur `-803` drucken, zählen ebenfalls als
Anker. Bei `answerable=false` beginnt der MCP-Text mit einem Warnsatz und nennt
Korrekturvorschläge. Off-Corpus-Fragen (Kubernetes, Kafka, React, …) werden damit als
nicht beantwortbar markiert, obwohl BM25 weiterhin Treffer liefert.

Die Abdeckung wird aus **Titel, Heading-Pfad und vollem Chunk-Text** berechnet, nicht aus
dem Anzeige-Snippet: `max_snippet_tokens` ändert das Urteil nicht (40 und 300 Token
liefern denselben Wert).
Deutsche Fragen haben eine eigene Schwelle (0,40 statt 0,55), weil die Belege englisch
sind und die Wortabdeckung dadurch systematisch niedriger liegt; die Off-Domain-Sonden
bleiben auch damit unter der Schwelle.

### Wie eine deutsche Frage erkannt wird

`ZeroHitDiagnosis.looksGerman` entscheidet, ob die deutsche Schwelle (0,40) gilt, ob
`SearchService` zusätzlich die expandierte Form bewertet und ob der Funktionswort-Filter
läuft. Eine Query gilt als deutsch, wenn **eines** der drei Merkmale zutrifft:

- **Funktionswort** (ganzes Wort): `der`, `die`, `das`, `und`, `oder`, `mit`, `für`,
  `ich`, `wie`, `was`, `warum`, `zwischen`, `einen`, `eine`, `einer`, `nicht`, `wird`,
  `sind`.
- **Deutscher Buchstabe** irgendwo in der Query: `ä`, `ö`, `ü`, `ß`
  (case-insensitiv, also auch `Ä`, `Ö`, `Ü`, `ẞ`).
- **Eindeutiges deutsches Fachnomen** als ganzes Wort: `datenbank`, `sperre`, `sperren`,
  `tabelle`, `speicher`, `zeitüberschreitung`, `verriegelung`, `fehler`, `spalte`,
  `zeile`, `datensatz`, `berechtigung`, `konfiguration`, `verarbeitung`,
  `protokollierung`, `wiederaufnahme`, `neustart`.

Die Nomenliste ist bewusst klein und enthält keine Doppelbedeutungen: `index`, `host`,
`job` oder `batch` sind auch Englisch und würden englische Fragen fälschlich als deutsch
markieren. Eine nomen-only Frage wie `Datenbank Sperre Zeitüberschreitung` hat kein
Funktionswort; ohne die Nomenliste bliebe sie englisch, es gälte 0,55 statt 0,40 und der
korrekte Db2-Treffer wäre `answerable=false`. `database lock timeout` bleibt englisch.

Der Funktionswort-Filter läuft damit auch für nomen-only deutsche Fragen, hat dort aber
nichts zu entfernen; Identifier (`SQLCODE -911`, `server.port`) und Phrasen in
Anführungszeichen bleiben unverändert.

Gemessene Wirkung (20 gemischte Fragen, Top-5): **10/10** englische und **5/5** deutsche
Off-Domain-Sonden `answerable=false` (höchste Confidence 0,36 bzw. 0,34). In-Domain
**gefiltert 18/20** (englisch 15/15, deutsch 3/5), ungefiltert 16/20. Die zwei restlichen
deutschen Fragen scheitern an Wortpaaren, die das Glossar nicht übersetzt
(`übergebe … Daten`, `Platzhalter`); der Treffer bleibt sichtbar, der Text warnt und nennt
den englischen Fachbegriff plus Produktfilter.

### Was `confidence` nicht ist

`confidence` ist **Evidenzabdeckung** der Query-Inhaltstoken in `title + heading_path +
body`, keine Korrektheits- oder Relevanzwahrscheinlichkeit. Die Basis steht als
`confidence_basis` im strukturierten Ergebnis: `term_coverage_v1` für den alten
ungewichteten Skalar (`coverage_v1`), `idf_coverage` für die IDF-gewichtete
Abdeckung im strict-Pfad. Konkret:

- Ein hoher Wert heißt nur, dass die Fragewörter im Treffer vorkommen — nicht, dass die
  Passage die Frage beantwortet. Ein falsches Top-1 kann 0,7–0,88 erreichen.
- Niedrige Werte bei korrekten deutschen Treffern sind erwartbar: der Korpus ist
  englisch, die Abdeckung sinkt systematisch.
- Werte sind **nicht query-übergreifend** und nicht zwischen Modi vergleichbar.
- `confidence` ersetzt keinen Volltext-Blick: Parserqualität und Duplikate beurteilt nur
  `kb_get_document`, nicht der Score.

## Tabellen-Retrieval: struktureller Tabellen-Zweig

Tabellen werden über einen eigenen BM25-Zweig gefunden, nicht über einen
Score-Multiplikator. Der Zweig läuft nur für Lookup-förmige Queries
(`What is …?`, `Which …?`, `Where is …?`) mit einem Lookup-Wort, einem
Identifier oder einem zellförmigen Token und nur, wenn der Tabellen-Zweig
einen Treffer mit ausreichender Coverage liefert. Für diese Queries wird der
Heading-Vektor-Rerank der ganzen Query deaktiviert, weil er die Section, nicht
die Tabellenzeile beschreibt; der beste Tabellen-Zweig-Treffer ist
cap-exempt. Alle anderen Queries bleiben byte-identisch.

Metriken (tabellengebunden, nicht `DocTerm@10`):

- `TableSectionTerm@k`: Gold-Dokument + Gold-Heading (inkl. numerischer
  Kind-Sections) + `chunk_kind=table` + Term.
- `TableSection@k`: wie oben ohne Term.
- `TableDocTerm@k`: Gold-Dokument + `chunk_kind=table` + Term.
- `TableSectionTermStrict@k`: reiner Heading-Substring, nur Diagnose.
- `table_target_total`: Fragen mit mindestens einem Gold-Tabellen-Chunk;
  `table_target_anchors` sind content-stabil (`external_id`,
  `heading_contains`, `must_contain_terms`).

Konfiguration (Defaults):

```text
KB_SEARCH_TABLE_BRANCH_ENABLED=true
KB_SEARCH_TABLE_BRANCH_TOP_K=10
KB_SEARCH_TABLE_BRANCH_WEIGHT=-1        # -1 = Produkt-BM25-Gewicht, 0 = aus
KB_SEARCH_TABLE_BRANCH_WEIGHT_UNSCOPED=1.0
KB_SEARCH_TABLE_INTENT_MAX_DOC_FREQ_RATIO=0.002
```

`table-boost` bleibt als Legacy-Multiplikator opt-in (`0.0`). Ein gesetztes
`KB_SEARCH_TABLE_BOOST>0` deaktiviert den strukturellen Zweig beim Start
(`TableBranchConfigGuard`), damit sich beide Signale nicht stapeln.

Messung auf dem 38 095-Chunk-Korpus (`38095:207:10339:d6e7…`), `table-boost=0`:

| Satz | TableSectionTerm@10 ohne Zweig | mit Zweig |
|---|---:|---:|
| blind 36 | 9/36 | **34/36** |
| natural 36 | 13/36 | **30/36** |
| fresh12 | 11/12 | **12/12** |
| tune 24 | – | 23/24 |
| holdout 12 | – | 11/12 |
| headed 36 | – | 35/36 |

Regressionen: IBM `0.981/0.855`, Chunking `1.000/0.898`, Spring
`1.000/0.866`, Spring Batch `1.000/0.964`; Answerability strict TPR 91,7 %,
FPR 1,0 %. Unscoped natural erreicht mit Weight 1,0 29/36.

`kb_search`-Treffer tragen `table_rank` nur, wenn der Tabellen-Zweig den Chunk
gefunden hat; der Key fehlt sonst vollständig. `candidate_matches` ist im
Tabellenmodus die Union inkl. Tabellen-Zweig.

## Tabellen-Boost (Legacy, opt-in)

`kb.search.table-boost` (Default `0.0`) multipliziert nach der Fusion das
`chunk_kind=table`-Signal mit `1 + boost`. Die Gates
`table-boost-products`/`table-boost-query-terms` bleiben für Rollbacks
verfügbar. Die früher empfohlenen `8.0`-Werte sind **überholt**; die
`DocTerm@10`-Zahlen 18/36 → 31/36 sind nicht tabellengebunden und werden
nicht mehr als Tabellenmetrik berichtet.

Die finale Answerability-Messung auf demselben Korpus: 11/12 Paraphrasen
answerable (TPR 91,7 %), FPR 1,0 % auf 300 Sonden. `boot2` und `cobol2` sind
behoben; `cobol1` bleibt als echte lexikalische Paraphrase offen. `confidence`
ist im strict-Pfad IDF-gewichtet (`confidence_basis=idf_coverage`),
`coverage_v1` bleibt der alte Skalar.

## Filter

`kb_search` und die UI unterstützen:

- `product`: `db2-luw`, `db2-zos`, `db2` (Alias für beide), `cics`, `cobol`, `zos`,
  `spring-boot`, `spring-batch`, `home-assistant`, `internal`, …
- `lang`: `en`, `de`
- `license_tag`: z. B. `APACHE2`, `IBM_COPYRIGHT`, `COMPANY_INTERNAL`
- `top_k`: 1–20 (MCP-Default 8)
- `mode`: `auto` (MCP-Default: `keyword` bei Identifier-Queries, sonst `hybrid`),
  `hybrid`, `keyword`, `vector`, `deep`
- `max_snippet_tokens`: 40–1000 (Default 300)

**Db2-Plattform-Alias.** `db2-luw` (Db2 V11.5 LUW) und `db2-zos` (Db2 12 for z/OS)
sind getrennte Produkte; ein exakter Filter liefert nur die jeweilige Plattform.
`product=db2` bleibt als Kompatibilitätsalias gültig und filtert auf
`product in (db2-luw, db2-zos)`. Liefert eine so gefilterte Seite Treffer aus **beiden**
Plattformen, setzt `kb_search` `platform_ambiguous=true` und schlägt
`product=db2-luw` bzw. `product=db2-zos` vor. Glossar-Aliase und kanonische Regeln, die
mit `product='db2'` gespeichert sind, gelten für beide Plattformen.

Die Web-UI bietet `product`, `lang` und `license_tag` als Dropdowns an. Die Werte kommen
aus den `ACTIVE`-Dokumenten (`SELECT DISTINCT`), ergänzt um bekannte Produkte
(`db2-luw`, `db2-zos`, `cics`, `cobol`, `zos`, `spring-boot`, `spring-batch`,
`home-assistant`, `internal`)
und Sprachen (`en`, `de`), damit die Filter auch bei lückenhafter Metadatenlage
vollständig sind. `db2` erscheint bewusst nicht im Dropdown; es ist nur ein Alias.
Das Snapshot wird 60 Sekunden gecacht; ein DB-Fehler fällt auf die Defaults zurück.

Bei bekanntem Produkt immer `product` setzen: Es aktiviert die produktspezifischen Gewichte,
Anker und den Doc-Cap.

**Auto-Scope (Default an).** Bei leerem `product` setzt der Suchpfad das Produkt, das die
Frage eindeutig nennt (Db2, CICS, COBOL, z/OS, Spring Boot, Spring Batch, Home Assistant),
noch vor der Glossar-Expansion. Nennt die Frage mehrere Produkte oder keins, bleibt der
Filter leer; es
wird nicht geraten. `KB_SEARCH_AUTO_SCOPE=false` stellt das alte ungefilterte Verhalten
her; `query_log.product` zeigt das effektive Produkt.

**Auto-Correct (opt-in).** Mit `kb.search.auto-correct=true` prüft der Suchpfad vor der
Suche, ob ein Inhaltstoken im Indexvokabular fehlt (Titel, Heading oder Body). Fehlt eines
und enthält die Query keinen technischen Identifier, wird genau eine eindeutige Korrektur
versucht und einmal neu gesucht. Die korrigierte Query steht in `expanded_query`. Der
Default ist `false`. Übernommen wird die Korrektur nur, wenn jeder Korrekturterm im Top-1
des korrigierten Laufs (Titel, Heading oder Snippet) auftaucht, im Top-1 des Originallaufs
fehlt und die Zahl erreichbarer Treffer nicht sinkt. Sonst bleibt es beim Original: Query,
Ranking und `expanded_query` ändern sich nicht.

## MCP-Vertrag

- **Query-Echo:** `query` und `expanded_query` sind auf 512 Zeichen normalisiert;
  `query_truncated=true` zeigt an, dass die Eingabe länger war. Die Roh-Eingabe wird nicht
  zurückgespiegelt.
- **`expand`** (Default `true`): schaltet die Glossar-Expansion pro Aufruf ab, ohne den
  Server neu zu starten.
- **Fehler** kommen strukturiert als `{code, message}` statt als Rohtext:
  `invalid_query` (Lucene-Parsefehler), `invalid_argument`, `unknown_section`,
  `unknown_document`, `unknown_chunk`, `lines_out_of_range`, `ambiguous_selector`.
- **Unbekanntes Produkt:** `zero_hit_reason=unknown_product` plus Liste der bekannten
  Produkte; ein Tippfehler führt nicht mehr still zu null Treffern.
- **Unbekannte Version:** `zero_hit_reason=unknown_version` plus die Versionen, die für das
  angefragte Produkt tatsächlich indiziert sind (`db2` schließt beide Plattformen ein),
  z. B. `Version "9.9" is not indexed for db2; available versions: 11.5, 12. Try without
  version.` Ein gültiger Versionsfilter behält `filter_mismatch`. Es wird nie still ohne
  Version erneut gesucht.
- **Modus:** `mode=auto` (MCP-Default) löst zu `keyword` auf, wenn
  `IdentifierExtractor.extractQuery(query)` einen Identifier findet, sonst zu `hybrid`.
  `mode=deep` löst immer zu `hybrid` auf und schaltet die Passage-Rerank-Kaskade für
  diese eine Anfrage ein. `requested_mode` echo't den angefragten Modus (`auto`, `deep`),
  `mode` zeigt den aufgelösten Modus; `passage_reranked` sagt, ob die Kaskade die
  Kandidaten tatsächlich neu geordnet hat.
- **Sprachfilter:** `lang` filtert die **Dokument**sprache. Ein leerer Treffer mit
  `lang=de` nennt das ausdrücklich, weil der Korpus englisch ist.
- **Selbstbeschreibung:** Jeder Hit trägt `chunk_kind` und `section_ordinal`; auf
  Root-Ebene stehen `snippets_are_excerpts: true`, `answerability_method` sowie
  `index_generation`/`indexed_at` (aus `kb_stats`). `snippet` ist immer ein Ausschnitt,
  nie der Chunk: Parser-, Duplikat- und Inhaltsurteile erst nach `kb_get_document`.
- **Score:** `score` ist nur innerhalb desselben `score_kind` vergleichbar. RRF-Werte
  liegen konstruktionsbedingt bei ~0.02–0.1 (`1/(60+rank)`), BM25- und Kosinus-Werte auf
  anderen Skalen; siehe „Fusion und Reranking". Zusätzlich nennt jeder Treffer `score_raw`
  (4 Nachkommastellen, Fusionswert vor dem produktbezogenen Heading-Boost) und
  `score_boost` (2 Nachkommastellen, `score / score_raw`). Bei
  `score_kind=passage_rerank` entfallen `score_raw`/`score_boost`: `score` ist dort der
  Cross-Encoder-Sigmoid, kein Fusionswert. Root-`score_note` weist darauf hin. Beispiel
  aus einer Messung: `deadlock…` (db2) 1.832 und `actuator…`
  (spring-boot) 0.033 sind dieselbe RRF-Skala — der erste Wert ist geboostet
  (`score_boost` > 1), der zweite nicht (`score_boost` = 1.0).
  Vergleiche daher `score_raw` innerhalb einer Query, nicht `score` über Produkte hinweg.
- **Health:** `embedded_vectors` (distinct Cache-Zeilen), `covered_chunks`,
  `embedding_coverage_ratio`. `embedded_chunks`/`embedded_coverage` bleiben als
  veraltete Aliase. READY wird nur bei `covered_chunks == chunks` gemeldet; Waisen sind
  informativ.

## Glossar-Expansion

Deutsche Fragen über englischen Handbüchern werden vor BM25 **und** Embedding um englische
Fachbegriffe erweitert. Quelle ist `term_alias`; die Seed-Datei
`src/main/resources/db/seed-term-alias.sql` wird bei jedem Start idempotent nachgezogen
(aktuell rund 170 Begriffe). Eigene Synonyme als zusätzliche Zeilen anlegen, nicht Seed-Zeilen
löschen – sie werden beim nächsten Start wieder ergänzt.

```sql
-- product ist optional; NULL = alle Produkte
INSERT INTO term_alias (term_de, term_en, product)
VALUES ('sperre', 'lock', 'db2');
```

Regeln: Whole-Word-Matching (kein Treffer in `Tabellenspalte` für `tabelle`),
case-insensitiv, maximal `kb.search.glossary-max-terms` Ergänzungen, keine Duplikate.
Die Erweiterung landet nur im Suchpfad; `query_log` speichert Originalfrage
(`query_text`) und expandierte Fassung (`expanded_query`), die MCP-Antwort zeigt die
Originalfrage. Der Seed wird beim Start idempotent nachgezogen; direkte Änderungen an
`term_alias` greifen nach dem nächsten Cache-Reload (siehe unten).

`QueryExpander` hält die Muster in einem Cache und lädt ihn nach
`kb.search.glossary-refresh-seconds` (Default `300`) unter Lock neu; direkte Änderungen an
`term_alias` wirken damit ohne Neustart. Mit `0` bleibt der Cache für die Lebensdauer des
Prozesses stehen (altes Verhalten: Änderung erst nach Neustart). Änderungen an
`seed-term-alias.sql` brauchen weiterhin einen Neustart, weil der Seed nur beim Start
eingespielt wird. Produktgebundene Aliase greifen nur, wenn `product` gesetzt ist;
für fremde Produkte werden sie ignoriert. Ein mit `product='db2'` gespeicherter Alias gilt
für `db2`, `db2-luw` und `db2-zos`; plattformspezifische Aliase bleiben auf ihre Plattform
beschränkt (ein `db2`-Request deckt beide ab).

| Feld | Default | Bedeutung |
|---|---|---|
| `kb.search.glossary-enabled` | `true` | Expansion **und** Funktionswort-Filter an/aus |
| `kb.search.glossary-max-terms` | `12` | Obergrenze der Ergänzungen |
| `kb.search.glossary-refresh-seconds` | `300` | Cache-TTL in Sekunden; `0` = nie neu laden |

### Funktionswörter (Query-Filter)

Nach der Expansion entfernt `QueryExpander` deutsche und englische Funktionswörter aus
der Query. BM25 und Embedding sehen dieselbe gefilterte Form; `query_log` speichert die
Originalfrage und die gefilterte Fassung (`expanded_query`), die MCP-Antwort zeigt
weiterhin die Originalfrage, nur `expandedQuery` ist gefiltert.

Regeln (bewusst konservativ, damit der Filter nichts zerstört):

- Nie entfernt werden Tokens mit Ziffer (`SQLCODE -803`, `DFHAC2206`, `v12`), Tokens mit
  internem Identifier-Trennzeichen (`server.port`, `LOGIN#1`, `exactly-once`) und Tokens
  mit Lucene-Syntax (`(`, `)`, `*`, `:`, `+`, `[1 TO 5]`, `AND`/`OR`/`NOT`). Kleingeschriebene
  `and`/`or` sind normale Wörter und werden gefiltert, Großbuchstaben sind Syntax.
- Text in doppelten Anführungszeichen (Phrasen) bleibt unverändert, inklusive der
  Leerzeichen innerhalb der Phrase.
- Besteht die Query nur aus Funktionswörtern, bleibt sie unverändert; es entsteht nie eine
  leere Query.
- Die Wortliste liegt einmal in `Answerability` (`isStopword`) und wird von Coverage-Gate
  und Filter gemeinsam genutzt, damit Retrieval und Antwortbarkeit nicht auseinanderlaufen.

Beispiel: `Tabelle ist gesperrt, was tun?` wird nach Expansion und Filter zu
`Tabelle gesperrt, locked table`; `ist`, `was` und `tun` erzeugen keine BM25-Treffer und
keine Highlight-Spans mehr.

Neue Alias-Zeilen (2026-10-29, global außer den bereits vorhandenen): `speicher`→`memory`,
`bufferpool`→`buffer pool`, `verriegelung`→`lock`, `zeitüberschreitung`→`timeout`,
`berechtigung`→`authorization`, `zeile`→`row`, `datensatz`→`record`. `tabelle`, `spalte`,
`sperre`/`sperren`, `gesperrt` und `fehler` existierten bereits; `index` wird bewusst nicht
ergänzt, weil das Wort in beiden Sprachen identisch ist. `speicher` hat zusätzlich den
z/OS-Alias `storage`; bei `product=zos` greifen beide, was wegen OR-BM25 unkritisch ist.

Der Alias-Cache wird nach `kb.search.glossary-refresh-seconds` neu geladen (Default
`300`); `0` lädt ihn nur einmal und verlangt für Änderungen einen **Neustart** von
`serve`.

## Evaluation

Das Golden-Set liegt in
[`src/test/resources/eval/questions.yaml`](../src/test/resources/eval/questions.yaml)
(30 Spring-Fragen),
[`questions-ibm.yaml`](../src/test/resources/eval/questions-ibm.yaml) (160 IBM-Fragen) und
[`questions-ibm-chunking.yaml`](../src/test/resources/eval/questions-ibm-chunking.yaml)
(29 Struktur-Fragen für Tabellen, Code, Fehler, mehrseitige Abschnitte, Syntax und Headings)
sowie
[`questions-spring-batch.yaml`](../src/test/resources/eval/questions-spring-batch.yaml)
(22 Fragen zur Spring-Batch-6.0-Referenz).

Spring Batch 6.0, hybrid, Top-10: Recall **1,000**, MRR **0,854**, p95 **152 ms**.
Mit Cross-Encoder-Rerank (`kb.rerank.enabled=true`, Top-10): MRR **0,938**, p95 **778 ms**.
Der Default nutzt den Reranker nur für `spring-batch` und nur auf dem Top-N
(`top-n=5`, p95 284 ms); die Top-10-Messung ist der Voll-Rerank-Vergleich.

Dazu kommt das Set
[`questions-home-assistant.yaml`](../src/test/resources/eval/questions-home-assistant.yaml)
(14 Fragen zu Integrationen, Docs, Dashboards, Templates und Actions). Die Gold-Pfade sind
bestätigt: Alle 14 `external_id`s wurden am 2026-11-09 gegen
`git ls-tree -r --name-only HEAD -- source` des echten
`home-assistant/home-assistant.io`-Checkouts (Branch `current`) geprüft, 14/14 sind
vorhanden. Die Admin-Whitelist (`AdminEvalService`) führt `questions-home-assistant.yaml`
als gebündeltes Eval-Set.

**Erste HA-Baseline** (2026-11-10, hybrid, Top-10, Branch `current`, Commit
`f7e0841f1ce2c7139a29abc4bf681d5a9bddd04e`, Korpus 25 462 Chunks / 3 608 Dokumente):
Recall@10 **0,571**, strict Recall@10 **0,571**, MRR@10 **0,403**, strict MRR@10
**0,403**, p50 **70 ms**, p95 **132 ms**; `section_rate` 0,571, `doc_term_rate` 0,357,
`termMatched` 3/3, `citationResolvable` 8, 14/14 Fragen gültig aufgelöst. Der
Cross-Encoder ist für `home-assistant` **nicht** aktiv (`kb.rerank.products` führt nur
`spring-batch`); die Werte sind ohne Rerank gemessen. Wegen des eigenen
`corpus_fingerprint` (`25462:3608:7216:8333d284edb82d74c8b96412c11c2dc044c3d6a7467f5f9f36208470f958186a`)
sind sie **nicht** mit den IBM-/Spring-Korpora vergleichbar:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/home-assistant-docs.yml \
  --kb.mode=eval \
  --kb.eval.file=src/test/resources/eval/questions-home-assistant.yaml \
  --kb.eval.mode=hybrid
```

Nach einer Änderung am Markdown-Parser zuerst `--kb.full-rescan=true` laufen lassen
([SOURCES.md](SOURCES.md#home-assistant)); `rebuild-index` parst nicht neu.

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid
```

Der Lauf misst gegen den **Live-Index**. Fehlende Dokumente werden `invalid` (Exit 2), nicht
still zu null gezählt. Der Warmup wird separat ausgewiesen und zählt nicht in p50/p95.
`--kb.eval.diagnostics=true` schreibt `eval-diagnostics.md` mit den Top-K-Treffern je Frage.

`kb.eval.split` teilt den geladenen Fragensatz deterministisch in `tune` und `validate`;
`off` (Default) behält alle Fragen. Die Zuordnung pro `id` ist
`SHA-256(kb.eval.split-seed + ":" + id)`, erstes Byte gerade → `tune`, ungerade →
`validate`; gleicher Seed und gleiche ID landen immer in derselben Hälfte. Beide Hälften
sind disjunkt und decken zusammen den vollständigen Satz ab. Ein unbekannter Wert bricht mit
einer Fehlermeldung ab. Beispiel:
`--kb.eval.split=tune --kb.eval.split-seed=42`.

`pi-sample` schreibt eine leere `supported`-Spalte; ein Mensch trägt `1/0/true/false/yes/no`
ein. `--kb.mode=pi-report` liest dieses CSV (Spalten per Header, Quotes/Kommas/CRLF erlaubt),
ignoriert leere Labels und schreibt `$KB_HOME/eval/pi-support.md` plus `.json` mit
`supported_rate` gesamt, je `top_product`, je `answerable_mixed` und der Konfusionsmatrix
`answerable_mixed × supported`. Unbekannte Label-Werte brechen mit Zeilen-ID ab, statt still
als 0 zu zählen. Der Modus läuft vor Spring, ohne Datenbank und ohne Suchlauf; er nimmt
keinen Instanz-Lock und funktioniert deshalb auch bei laufendem `serve`.

Mit `--kb.eval.pi-queries=<csv>` sucht `pi-sample` statt der Log-Stichprobe eine feste
Query-Liste erneut gegen den aktuellen Index. Das CSV wird per Header gelesen (UTF-8-BOM,
CRLF, Quotes und Kommas in Feldern sind erlaubt) und braucht mindestens `id,query`; eine
optionale `mode`-Spalte überschreibt `kb.eval.mode`. Die Ausgabe hat dieselben Spalten wie
die Stichprobe, inklusive einer leeren `supported`-Spalte, und eignet sich damit direkt für
`pi-report`. Fehlt die `query`-Spalte, bricht der Lauf mit einer Fehlermeldung ab. So lässt
sich die Support-Rate nach einem Index- oder Chunking-Umbau auf denselben IDs neu
annotieren.

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=pi-sample \
  --kb.eval.pi-queries=data/eval/pi-label-sheet.csv \
  --kb.eval.pi-out=data/eval/pi-sample-post.csv
```

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=pi-report \
  --kb.eval.pi-labels=data/eval/pi-sample.csv
```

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

### Aktueller Stand 2026-11-01 (wichtig)

> Der Dev-Index hat inzwischen **205 Dokumente / 35 837 Chunks**: 118
> `spring-boot` (89 Reference, 28 How-to auf `main`, 1 App-Properties-Appendix),
> 63 `spring-batch`, 24 IBM. Die Tabellen in diesem Abschnitt stammen aus Runde 4
> (2026-10-29, 178 Dokumente / 35 371 Chunks) und sind **historisch**.
>
> Aktuell gemessen: IBM 162 **0,981/0,865**, Spring 33 **1,000/0,856**,
> Spring Batch 22 **1,000/0,964**, Chunking 29 **1,000/0,899**, Deutsch 35
> **0,971/0,710**. Der reine Review-Code war auf allen fünf Sets identisch; die
> Spring-Verbesserung kommt aus der Navigation-/Appendix-Penalty und der
> Gold-Hygiene (`profile-specific-files`), nicht aus Ranking-Gewichten. Die
> Differenz zu den Tabellen unten ist Korpuswachstum, kein Ranking-Regress.

### Messwerte Runde 4 (2026-10-29, historisch)

Hybrid, Top-10, nach `--kb.mode=batch --kb.full-rescan=true` (Gutter- und
Fehlerkodtabellen-Fix, Db2-Split) und `--kb.mode=rebuild-index`
(1 Segment, **35 371 Chunks**, Coverage 100 %, Waisen 0):

| Korpus | Fragen | Recall@10 | MRR@10 | p95 warm |
|---|---|---|---|---|
| IBM 162 (Split) | 162 | **0,988** | **0,858** | 86 ms |
| IBM 162, strict Substring | 162 | 0,969 | 0,845 | 86 ms |
| Chunking-Set | 29 | **1,000** | 0,899 | 121 ms |
| Spring 33 | 33 | **1,000** | **0,902** | 123 ms |
| Spring Batch 22 | 22 | **1,000** | **0,941** | 284 ms (Rerank) |
| Gemischt 20 (ungefiltert) | 20 | 0,850 | 0,662 | 102 ms |

**Was Runde 4 geändert hat:**
- **Parser:** Zweite Ursache behoben — gerechtfertigte Zwei-Spalten-Fehlerkodseiten
  (Explanation / System action / Programmer response) wurden als eine Spalte gelesen.
  Lint jetzt `fused=0 labels=1 duplicated=73` (vorher 145 duplicated). Der Korpus
  schrumpft dadurch auf 35 371 Chunks; Seite 6272 ist fusionfrei.
- **Deutsch:** Deutsche Stoppwörter werden nur noch bei deutschen Fragen entfernt
  (englische Fragen behalten sie, weil sie bei AND als Präzisionsklammer wirken — sonst
  fiel Spring Batch von 1,000 auf 0,864). Sieben neue Glossar-Nomen. Das Gate bewertet
  deutsche Fragen zusätzlich auf der expandierten englischen Form und behält das besser
  gestützte Urteil; „Tabelle ist gesperrt" und „Bufferpool" sind jetzt `answerable=true`,
  deutsche und englische Off-Domain-Fragen bleiben `false`.
- **UX:** `mode=auto` (Identifier → keyword, sonst hybrid), `unknown_version` mit Liste
  gültiger Versionen, neues `kb_list_documents` (6 Read-only-Tools).
- **Bekannte Verschiebung:** `cobol-de-redefines` fällt durch die Filter-/Korpusänderung
  von Rang 1 auf >10 (IBM-Recall 0,994 → 0,988); `chunk-db2-lock-modes` bleibt bei 5.
- **Rerank:** Der Cross-Encoder ist jetzt standardmäßig **nur für `spring-batch`** an
  (`kb.rerank.products`). Gemessen: Spring Batch 0,854 → **0,941** bei p95 284 ms;
  IBM 0,858 → 0,843 bei p95 370 ms — deshalb bleibt IBM aus.
- **Score-Transparenz:** Jeder Treffer liefert `score_raw` (RRF vor Boost) und
  `score_boost`; bei IBM kann der Heading-Boost den Wert um Faktor ~15–25 anheben.
  Innerhalb einer Query ist `score_raw` die vergleichbare Zahl.
- **Ungefiltert:** Spring 0,967/0,662 (vorher 0,651), Spring Batch 0,909/0,675,
  gemischt 0,850/0,662. Vektor ungefiltert bleibt durch die Korpusgröße begrenzt
  (Spring 0,500/0,383).

#### Gefiltert vs. ungefiltert (MCP-Default)

Der MCP-Default ruft `kb_search` **ohne** `product` auf. Diese Matrix trennt beide Pfade
(`--kb.eval.ignore-product=true` misst denselben Fragenkatalog ohne Produktfilter):

| Korpus | Modus | gefiltert | ungefiltert |
|---|---|---|---|
| IBM 162 | hybrid | 0,994/0,867 | 0,994/0,865 (160) |
| IBM Chunking 29 | hybrid | 1,000/0,899 | 1,000/0,899 |
| Spring 33 | hybrid | 1,000/0,902 | 0,967/0,651 (30) |
| Spring Batch 22 | hybrid | 1,000/0,854 | 0,909/0,675 |
| Gemischt 20 (`questions-unscoped`) | hybrid | – | 0,850/0,650 |
| Gemischt 20 | keyword | – | 0,750/0,571 |

Vor dem Umbau lag ungefiltertes Hybrid bei Spring bei 0,767/0,630 und bei Spring Batch bei
0,864/0,617; ungefiltertes `vector` bei Spring bei 0,300/0,222 (nach dem Full-Rescan
0,733/0,603). Keyword bleibt für
Identifier die präziseste Einzelabfrage (IBM 0,906/0,751, Spring 0,967/0,814 gefiltert),
Hybrid ist aber jetzt auch ungefiltert die bessere Default-Wahl.

Die p50/p95-Werte sind Mediane aus 3 Läufen (IBM/Chunking) bzw. 2 Läufen
(Spring/Spring Batch) auf demselben Host und derselben Indexkopie, interleaved gegen den
Vorher-Stand `cdf5bc2`. Vorher: IBM 67/149 ms, Chunking 131/201 ms, Spring 103/164 ms,
Spring Batch 92/148 ms. Die Qualitätsmetriken sind gegenüber `14,0` unverändert; die
Performance-Arbeit ist rangneutral (0 Diffs in allen vier Eval-Sets).

**Performance-Änderungen (modellfrei):**
- **MMR:** inkrementelle `bestSimilarity`-Aktualisierung statt vollständigem Rescan;
  bodies werden einmal tokenisiert. Exakt dieselbe Auswahl (Property-Test), ~12,5 → ~5 ms.
- **Heading-Rerank:** Query-Stems einmal pro Suche, Heading-Stems im 4096er-LRU;
  gleiche Formel, ~3,1 → ~0,2–1 ms.
- **ONNX:** `kb.embedding.threads` Default 4 → 2 (`KB_EMBEDDING_THREADS` überschreibt);
  auf dem 4-Kern-Host sinkt der Embedding-p95 von ~138 auf ~83 ms, Ranking unverändert.
  Aktueller Default ist `0` (AUTO, `min(2, max(1, CPUs/2))`): 4 Kerne → 2, ≤3 Kerne → 1,
  weil 2 Threads auf 1 Kern ~2x langsamer sind; explizite `1`/`2` bleiben maßgeblich.
- **Query-Vektor-Cache:** LRU, Default 256 Einträge (`KB_SEARCH_QUERY_CACHE_SIZE`, 0 = aus,
  ~0,8 MB); wiederholte Fragen sparen ~32 ms, eindeutige Eval-Queries sind unverändert.

**`heading-vector-boost` 3,0 → 14,0 (Rank-Fix).** Nach dem Rescan war
`cics-abend-handling` („How does CICS handle abends in an application program?“) von
Rang 1 auf Rang 2 gerutscht: Der Gold-Chunk (`Handling abends and program level abend
exits`, Doc 90) stand im BM25-Kandidatenfeld weit hinten (Rang 50, bisheriger Top-1:
Rang 13), und die Kandidaten lagen nach der Fusion fast gleichauf. Die Analyse zeigte
keinen Logikfehler – frische Rebuilds mit alter und neuer Version liefern identische
Ränge; geändert haben sich die BM25-Statistiken des Korpus. Der Heading-Vektor-Rerank
trennt die beiden Chunks: Gold hat Cosine 0,8693 (doc-normalisiert 1,0), der neue Top-1
0,8518 (0,751). Bei `boost=3` gewinnt der falsche Chunk (0,5129 gegen 0,4849 für Gold),
ab `boost=14` der Gold-Chunk. Der Umschlagpunkt liegt **zwischen 13 und 14**; die Marge
ist mit ca. 0,2 % (1,818 vs. 1,815) dünn. Das ist ein Tuning-Punkt, keine strukturelle Lösung.

Gemessener Sweep (IBM 160, hybrid, Top-10, dieselben Daten):

| `heading-vector-boost` | Recall@10 | MRR@10 | strict MRR@10 | `cics-abend-handling` |
|---|---|---|---|---|
| 3,0 (alt) | 0,9875 | 0,86335 | 0,84876 | Rang 2 |
| 12,0 | 0,9875 | 0,86793 | 0,85418 | Rang 2 |
| 13,0 | 0,9875 | 0,86793 | 0,85418 | Rang 2 |
| **14,0 (neu)** | **0,9875** | **0,87106** | **0,85731** | **Rang 1** |
| 16,0 | 0,9875 | 0,87106 | 0,85731 | Rang 1 |

14 und 16 sind per Frage identisch; 14 ist der kleinste getestete Wert, der die Frage
dreht, und bleibt Default. Die anderen Sets sind bei 3 vs. 14 ranggleich (Chunking-,
Spring- und Spring-Batch-MRR unverändert). Auf dem IBM-Set ändern sich neun Fragen:
`cics-abend-handling`, `cics-de-racf` und `db2-cmd-runstats` je 2 → 1, drei weitere
Treffer bleiben auf demselben Rang mit präziserem Heading im selben Dokument. Drei
COBOL-Fragen rutschen innerhalb der Top-5: `cobol-nat-elementary-moves` 3 → 4,
`cobol-nat-picture-editing` 3 → 5, `cobol-nat-declaratives` 4 → 5 (bleibt HIT).

Der Dev-Index-Stand dieses Abschnitts (2026-10-28) war **178 Dokumente / 34.791
aktive Chunks**, inklusive **Db2 12 for z/OS Codes** (Sidecar: `product=db2-zos`,
`version=12`) und der **Spring-Batch-6.0-Referenz** (63 Dokumente / 439 Chunks).
Aktueller Stand: siehe [Aktueller Stand 2026-11-01](#aktueller-stand-2026-11-01-wichtig)
(205 Dokumente / 35 837 Chunks). Zwei IBM-Misses bleiben:
`cics-define-file` und `db2-ha-hadr` (Heading-/Rangproblem, kein Korpusverlust).
Eval-Reports: `data/eval/summary-2026-10-27/{ibm-fixed,spring,spring-batch,chunking}`
(lokal, `data/` ist gitignored); der 2026-10-28-Lauf mit 3,0 liegt unter
`data/eval/eval-report.md`.

Die frühere 2026-10-25-Baseline (IBM **0,994/0,870**, strict 0,975/0,856,
Chunking 0,966/0,888, Spring 1,000/0,903, p95 145/216/148 ms) bleibt als
Vorher-Stand dokumentiert.

Kategorien IBM (Recall/MRR): identifier 1,000/0,921, en-natural 0,976/0,827,
de-paraphrase 1,000/0,912. Die Gold-Hygiene korrigierte **19 Labels**, entfernte
**keine** Frage, änderte keinen Fragetext, keine Gewichte, keinen Index und keine
Chunk-Größe. Der Parser-Fix entfernte laufende Kopf-/Fußzeilen und korrigierte die
Seitennummerierung; der Re-Ingest lief mit `--kb.full-rescan=true` (27.497 Chunks).
Die Gruppen-Fixes umfassen option-qualifizierte CICS-Identifier (SHOULD statt
MUST), kanonische Begriffe (TRUNCATE/SAVEPOINT/LISTAGG/EXTERNAL/nested),
gezielte Heading-Begriffe (comment lines/hard links/mounting zFS) und einen
Outline-Prosa-Fallback für die übersehene `RETURN IMMEDIATE`-Heading-Zeile.
Zitationen werden weiterhin über `doc_id` und Zeilenbereich aufgelöst.

**Vorher-Stände getrennt ausweisen:**

| Stand | Korpus | Recall@10 | MRR@10 |
|---|---|---|---|
| Layout/Multi-Heading (vor Gold) | IBM 160 | 0,881 | 0,745 |
| Layout/Multi-Heading, strict | IBM 160 | 0,856 | 0,728 |
| Gold-bereinigt | IBM 160 | 0,913 | 0,802 |
| Gold-bereinigt, strict | IBM 160 | 0,888 | 0,786 |
| Gold + Parser-Fix + CICS-Alias | IBM 160 | 0,925 | 0,817 |
| Gold + Parser-Fix + CICS-Alias, strict | IBM 160 | 0,900 | 0,801 |
| Gold + Parser-Fix + Gruppen-Fixes | IBM 160 | **0,994** | **0,870** |
| Gold + Parser-Fix + Gruppen-Fixes, strict | IBM 160 | 0,975 | 0,856 |

Die frühere Phase-1-Baseline (IBM 0,825/0,704, Chunking 0,966/0,834) bleibt als
Vorher-Stand dokumentiert; den Layout-Gewinn brachte der Multi-Heading-Split
([PDF-QUALITY.md](PDF-QUALITY.md)), den restlichen Sprung die Gold-Hygiene
([QUALITY-REPORT.md](archive/reports/2026-10-25-quality-report.md)).

**Korpus-Duplikate:** 0 Dokumente mit identischem `content_hash`, 0
dokumentübergreifende `chunk_hash`-Gruppen. Drei Intra-Dokument-Paare liegen in Dokument
101 (`SNAPDB`) und sind wiederholte Tabellenzeilen, keine Korpus-Duplikate.
Near-Duplicates über Handbücher sind legitim und bleiben erhalten.

**Spring-Tradeoff:** Mit e5-small lag der Spring-MRR bei 0,933. Der Rückgang auf 0,903 ist
ein bewusster Tradeoff des e5-base-Upgrades; Recall bleibt 1,000. Rollback: siehe
[PLAN.md Anhang F](../PLAN.md).

### Chunking und Parser (Phase 1/2)

Das 160er-Set misst vor allem Abschnittstreffer. Für Chunker- und Parser-Änderungen gibt es
deshalb ein separates **Regressionsset**:
[`questions-ibm-chunking.yaml`](../src/test/resources/eval/questions-ibm-chunking.yaml)
mit **29 Fragen** – `table` 7, `code` 6, `error` 4, `multi-page` 5, `syntax` 6,
`heading` 1. Der Eval-Kategorie-Enum kennt diese sechs Werte.

**Phase-1-Baseline (historisch)** auf dem Default-Index (350-Token-Chunks,
Boilerplate-Filter, e5-base, Hybrid):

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

Die schwächsten Stellen waren `error` (Recall), mehrseitige Abschnitte (MRR) und die
einzelne `heading`-Frage. Die aktuellen Werte nach dem Multi-Heading-Split stehen unten.

**IBM-Boilerplate-Filter.** Der Chunker verwirft für IBM-Produkte (`db2-luw`,
`db2-zos`, `db2` als Alias, `cics`, `cobol`, `zos`) die Abschnitte Contents, Notices,
Trademarks, Index, Preface, About this book, Bibliography sowie TOC-artige Abschnitte. Diese Kapitel enthalten viele Suchbegriffe, aber
keine Antworten.

- Chunks **30 382 → 28 613** in Phase 1 (Index ca. 6 % kleiner); nach dem vollständigen
  Layout-Re-Ingest (Stand vor Parser-Fix) **27 617**, davon **26 785 mit Seitenmetadaten**.
  Der aktuelle Parser-Fix-Re-Ingest hat **27 497 Chunks** (aktuelle Baseline:
  [PDF-QUALITY.md §10.4](PDF-QUALITY.md#104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline)).
- IBM 160 blieb in Phase 1 bei **0,825/0,704** – neutral, keine Regression.
- `kb.ingest.drop-boilerplate` (Default `true`) ist produktbezogen; andere Quellen bleiben
  unverändert. Der Filter ändert den Text der verbleibenden Chunks nicht, der
  Embedding-Cache bleibt also gültig.

**Tabellen.** AsciiDoc-Tabellen mit einer Zelle pro Zeile (`| Tag`, `| Description`) werden
zu echten Markdown-Zeilen zusammengesetzt; die Spaltenzahl kommt aus `[cols=...]` oder aus
der ersten Tabellenzeile. Der Chunker hält `TABLE`-Blöcke für IBM-Produkte als eigene
Chunks; bei Nicht-IBM-Dokumenten (Spring/HTML) bleibt eine kurze Prosa-Einleitung mit der
Tabelle im selben `PROSE`-Chunk, damit der AND-Kontext für BM25 erhalten bleibt. Der
Dokumentleser erkennt Markdown-Tabellen auch in `PROSE`-Chunks und rendert sie als Tabelle.
PDF-Tabellen werden aus den
spaltenweisen Leerzeichen heuristisch erkannt und als HTML-Tabelle ausgegeben, wenn eine
klare Kopfzeile und eine dominante Spaltenzahl vorliegen; sonst bleibt der vorformatierte
Block mit erhaltenen Spalten.

**Mehrseitige PDF-Tabellen:** `PdfTableMerger` läuft vor der Chunk-Bildung und fügt
TABLE-Fragmente zusammen, die durch Seitenumbruch, wiederholte Kopfzeile oder eine
`(continued)`-Caption getrennt wurden. Wiederholte Kopfzeilen werden entfernt; Notizen,
Überschriften und längere Prosa stoppen den Merge. Ergebnis ist ein logischer TABLE-Chunk
mit durchgehendem Zeilenbereich und Seitenbereich. Bei unsicherer Spaltenstruktur bleibt
der `<pre>`-Fallback. Nach Parser-/Chunker-Änderungen ist ein Re-Ingest der betroffenen
Quelle nötig; reines `rebuild-index` ändert den Text nicht.

**Kleine Prosa-Chunks und leere Abschnitte (2026-10-29).** `StructureAwareChunker` führt
einen Prosa-Chunk unter `MIN_CHUNK_TOKENS` (80) in den benachbarten Prosa-Chunk **derselben
Sektion** zusammen, solange der zusammengeführte Chunk `kb.ingest.chunk-tokens` (Default
350) nicht überschreitet. `CODE`, `TABLE` und `LIST` bleiben atomar, und ein Merge über
eine Sektionsgrenze findet nicht statt. Einzelne Identifier-Zeilen aus Code-/Tabellen-
katalogen (`42703`, `10708 XMLMODIFY scalar function`) bleiben damit als exakte Treffer
erhalten.

Sektionen ohne Chunk werden nicht mehr in die `section`-Tabelle geschrieben; das behebt
leere Einträge wie „Page 1“ (Dokument 113) mit 0 Chunks. Der gespeicherte `ordinal` bleibt
der Original-Index aus `NormDoc.sections()`, damit Zitate und `section_ordinal`-Links
stabil bleiben; Kinder einer übersprungenen Sektion hängen am nächsten persistierten
Vorfahren. Bereits ingestierte Dokumente behalten die alten Zeilen, bis sie neu
geschrieben werden.

Beide Änderungen wirken **erst nach einem Re-Ingest**:
`--kb.mode=batch --kb.full-rescan=true`. `rebuild-index` nutzt die gespeicherten Chunks
und wendet weder Parser- noch Chunker-Änderungen an.

**Verworfen: reine Linien-Heuristiken.** Tabellen-, Code-, Listen- und Abschnitts-Splits
nur anhand von Textzeilen wurden gemessen und zurückgenommen: Auf dem Db2-Subset fiel der
Hybrid-MRR von **0,835 auf 0,810**. Ohne Font- und X-Positionsdaten lassen sich Tabellen und
Fließtext nicht zuverlässig trennen.

**Layout-Extraktor (aktiv).** `PdfLayoutExtractor` rekonstruiert mit PDFBox aus Fontgröße,
Fettdruck und X-/Y-Position Blöcke vom Typ `HEADING`, `PROSE`, `CODE`, `TABLE`, `LIST` und
`CAPTION`. Er ist über `kb.ingest.pdf-layout` verdrahtet und seit `5a0169a` Default
**`true`**. Der erste Abschnittssplit teilte eine Seite nur am tiefsten Heading; er blieb
im Db2-Keyword-A/B flach (**0,911 → 0,910**). Der **Multi-Heading-Split** teilt eine Seite
an jedem Outline-Heading, das auf ihr beginnt; Text davor bleibt beim vorherigen Abschnitt.
Er ist aktiv und die erfolgreiche Variante. Details:
[CHUNKING-PHASE2.md](archive/plans/2026-10-25-chunking-phase2.md#8-ergebnis-2026-10-25),
[PDF-QUALITY.md](PDF-QUALITY.md).

#### Phase 2 (2026-10-25)

**WP1 aktiv.** Schema v2 ergänzt `chunk.page_from`/`page_to` (nullable INT). Die Migration
ist idempotent und füllt die Werte aus `section.page_from/page_to` zurück; `schema_version`
steht auf 2. Chunk-Hash und Embeddings ändern sich nicht, der Lucene-Index muss aber neu
gebaut werden. `kb_search` liefert `pages: {"from": N, "to": M}` (oder `null`), die UI
zeigt `S. 1764-1764`; der LOCK-TABLE-Treffer in Dokument 108 ist das Beispiel.

**WP2 aktiv.** Der Multi-Heading-Split füllt die zuvor leeren Leaf-Abschnitte. Analyse vor
dem Fix: 27 von 28 IBM-Misses hatten das Gold-Dokument in den Top-10, aber 0 den
Gold-Abschnitt; 13 der 28 hatten den Gold-Abschnitt ohne Chunks, weil die Seite komplett dem
tiefsten Outline-Abschnitt zugeordnet wurde. Ergebnis der Layout-Runde: IBM 160
**0,825/0,704 → 0,881/0,745**, Chunking-Set MRR **0,834 → 0,925**, Spring unverändert
1,000/0,903. Nach der Gold-Hygiene steht IBM bei **0,913/0,802** (strict 0,888/0,786).
Der Parser-Folgefix (Kopf-/Fußzeilen im Layout-Pfad, absolute Seitennummern bei leeren
Seiten) und der Re-Ingest hoben IBM auf **0,925/0,817** (strict 0,900/0,801); Chunking
blieb bei 0,966 Recall, MRR 0,888. Die Gruppen-Fixes (CICS-Identifier, kanonische
Begriffe, gezielte Heading-Begriffe, Gold-Label `cobol-nat-nested-if` sowie ein
Outline-Prosa-Fallback für `RETURN IMMEDIATE`) hoben IBM auf **0,994/0,870**
(strict 0,975/0,856); Chunking blieb unverändert. Das Flag ist Default `true`; der
alte Single-Heading-Split bleibt als verworfen dokumentiert.

**WP3 ohne Gewinn.** Budget 500 gegen 350: **0,911 → 0,911** (Db2, keyword). Kein Gewinn,
Default bleibt **350**. Die finalen Korpuswerte stehen in den aktuellen Messwerten oben.

| Chunking-Kategorie | Fragen | Recall@10 | MRR@10 |
|---|---|---|---|
| `table` | 7 | 1,000 | 0,857 |
| `code` | 6 | 1,000 | 1,000 |
| `error` | 4 | 1,000 | 0,812 |
| `multi-page` | 5 | 0,800 | 0,800 |
| `syntax` | 6 | 1,000 | 1,000 |
| `heading` | 1 | 1,000 | 0,500 |

IBM-Kategorien nach Gold-Hygiene, Parser-Fix, CICS-Alias und Gruppen-Fixes
(Recall/MRR, Stand Phase 2, vor dem Boost-Fix): identifier 1,000/0,910,
en-natural 0,988/0,829, de-paraphrase 1,000/0,917. `mvn test`: **438 Tests, 0 Fehler**. Nächster Hebel ist nur noch
`db2-ha-hadr`; der Single-Heading-Split wird nicht erneut verfolgt. bge-m3 bleibt
zurückgestellt (2,5–4× langsamer, p95-Risiko > 150 ms).

## Tuning

| Ziel | Hebel | Wirkung / Risiko |
|---|---|---|
| Mehr Recall | `kb.search.mmr-lambda` ↑ (0,9 → 1,0), Doc-Cap ↑, mehr Kandidaten | weniger Diversität, mehr Near-Duplicates |
| Mehr Abschnittspräzision (IBM) | `heading-vector-boost` ↑ (Default 14,0) | Overfit-Gefahr, dünne Margen (siehe Rank-Fix oben); COBOL-Dokumentfehler bleiben |
| exakte Identifier | `identifier-boost=true`, Produktfilter setzen | – |
| deutsche Fragen | `term_alias` pflegen, `glossary-max-terms` ↑ | keine Modelländerung nötig |
| anderes Embedding | e5-small (384) / e5-base (768) / bge-m3 (1024) | neuer Index + Neu-Embedding bei Dimensionswechsel |
| Reranking | `kb.rerank.*` (Cross-Encoder) | für IBM gemessen negativ; Default nur `spring-batch` |

Jede Änderung gegen das Golden-Set messen, nicht nach Gefühl. Für Tuning/Validierung
80/80 splitten (`--kb.eval.split=tune|validate --kb.eval.split-seed=42`); das 160er-Set
nicht gleichzeitig zum Tunen und Validieren verwenden.

## Cross-Encoder (Option B)

Die Infrastruktur liegt bereit (`kb.rerank.*`, `scripts/download-reranker.sh`). Für IBM
ist sie **deaktiviert** (gemessen negativ); für `spring-batch` ist sie standardmäßig auf
dem Top-N aktiv. Gemessene IBM-Varianten:

| Modell | MRR@10 | p95 warm |
|---|---|---|
| mMARCO MiniLM L12 (Snippet+Heading) | 0,646 | 294–565 ms |
| mMARCO MiniLM L12 (nur Heading) | 0,664 | 294–565 ms |
| BGE-reranker-base int8 | 0,664 | 1180 ms |
| jina-reranker-v1-tiny-en | 0,664 | 294 ms |

Alle blieben unter 0,705 und/oder über dem p95-Budget von 150 ms. Nicht erneut verfolgen,
solange kein Modell das Budget hält.

## Passage-Rerank (opt-in)

Die Passage-Kaskade ist produktionsreif, aber **standardmäßig aus**:
`kb.search.passage-rerank.enabled=false` (`KB_SEARCH_PASSAGE_RERANK_ENABLED`). Nur im
`hybrid`-Modus und nur für die konfigurierten Produkte (`products`, leer = alle) werden
die Top-`candidates` (Default 5) Chunks in Passagen geschnitten, lexikalisch auf
`max-passages-per-chunk` (Default 2) vorselektiert und mit dem Cross-Encoder bewertet.
Der beste Passage-Score (Sigmoid) sortiert die Kandidaten; `snippet` ist die beste
Passage. Fehlt das Modell oder schlägt das Scoring fehl, bleibt die Retrieval-Reihenfolge
unverändert.

Gemessen mit jina-reranker-v1-tiny-en (Top-5 Chunks × 2 Passagen): **Support@1 0,505**
bei **279 ms p50 / 365 ms p95**. Wegen dieser Latenz und des noch nicht Default-reifen
Support@1 bleibt der Pfad opt-in; MCP-Schema und Default-Ranking sind unverändert.

### Trigger für unsichere Queries (2026-11-02)

`kb.search.passage-rerank.trigger-margin` (`KB_SEARCH_PASSAGE_RERANK_TRIGGER_MARGIN`,
Default `1.0`) begrenzt die Kaskade auf Queries mit kleiner Fusions-Marge:
`<= 0` rerankt immer, `> 0` nur wenn `(top1 - top2) / top1 <= trigger-margin`.
`kb.search.passage-rerank.min-hits` (Default 2) erzwingt den Rerank bei weniger
Treffern, weil die Marge dann nicht berechenbar ist. Der Default 1.0 behält das
alte Immer-Rerank-Verhalten, weil eine relative Marge bei nicht-negativen Scores
nicht über 1 liegt. Der Harness schreibt pro Query `triggered`, `margin`,
`baseline_top1_score` und `baseline_top2_score` und überspringt Split/Score für
nicht getriggerte Queries.

Sweep auf denselben 99 Queries (jina-tiny, `threads=3`, `max-length=192`); die
Support-Schätzung nimmt pro Query das Kaskaden-Label, wenn getriggert, sonst das
Baseline-Label aus der vorhandenen blinden A/B-Annotation:

| trigger-margin | Trigger | p50 / p95 | Support@1 |
|---:|---:|---:|---:|
| 0 (immer) | 99/99 | 241 / 370 ms | 0,505 |
| 0,02 | 51/99 | 146 / 373 ms | 0,343 |
| 0,05 | 74/99 | 214 / 392 ms | 0,444 |
| 0,10 | 89/99 | 245 / 371 ms | 0,475 |
| 0,20 | 94/99 | 232 / 337 ms | 0,485 |

Die Marge ist ein schlechter Qualitäts-Trigger: Bei 0,02 werden 48 Queries
übersprungen, davon sind nur 9 mit der Baseline unterstützt (Rerank: 25). Sie
senkt vor allem den p50; der p95 bleibt bei ~370 ms, weil mehr als 5 % der
Queries weiterhin die Kaskade treffen. `0,05` ist der beste Kompromiss für
latenzempfindliche Aufrufer (−11 % p50, −6,1 pp Support), verfehlt aber das
Support-Ziel von 0,50. Default bleibt daher `enabled=false` und
`trigger-margin=1.0`.

### Uneinigkeit der Retrieval-Zweige (2026-11-02, W22)

`kb.search.passage-rerank.trigger-mode`
(`KB_SEARCH_PASSAGE_RERANK_TRIGGER_MODE`, Default `margin`) wählt den Trigger:
`margin` ist das W21-Verhalten, `always` rerankt immer, `disagreement` rerankt,
wenn BM25- und Vektor-Zweig uneins sind. `disagreement` triggert, wenn der
Top-1 in einem Zweig fehlt (`keyword_rank`/`vector_rank` null), wenn
`|keyword_rank - vector_rank| >= disagreement-rank-gap` (Default 5) oder wenn
weniger als `disagreement-min-overlap` (Default 3) der Top-5 beide Ranks
tragen. Unbekannte Werte fallen auf `margin` zurück; `min-hits` gilt in allen
Modi. Der Harness schreibt zusätzlich `top1_keyword_rank`, `top1_vector_rank`
und `rank_overlap` pro Query in CSV und MD.

Sweep auf denselben 99 Queries (jina-tiny, `threads=3`, `max-length=192`,
Top-5 × 2); Support-Schätzung wie oben (getriggert → Kaskaden-Label, sonst
Baseline-Label):

| trigger-mode | gap / overlap | Trigger | p50 / p95 | Top-1 geändert | Support@1 |
|---|---|---:|---:|---:|---:|
| always | – | 99/99 | 249 / 371 ms | 53/99 | 0,505 |
| margin 0,05 | – | 74/99 | 233 / 356 ms | 41/99 | 0,444 |
| disagreement | 3 / 2 | 72/99 | 216 / 342 ms | 43/99 | 0,404 |
| disagreement | 3 / 3 | 80/99 | 225 / 386 ms | 47/99 | 0,424 |
| disagreement | 3 / 4 | 89/99 | 242 / 356 ms | 47/99 | 0,485 |
| disagreement | 5 / 2 | 60/99 | 196 / 355 ms | 37/99 | 0,354 |
| disagreement | 5 / 3 | 68/99 | 196 / 340 ms | 41/99 | 0,374 |
| disagreement | 5 / 4 | 81/99 | 218 / 365 ms | 45/99 | 0,434 |
| disagreement | 10 / 2 | 48/99 | 90 / 379 ms | 29/99 | 0,323 |
| disagreement | 10 / 3 | 58/99 | 167 / 372 ms | 34/99 | 0,354 |
| disagreement | 10 / 4 | 76/99 | 219 / 374 ms | 41/99 | 0,404 |

Die Uneinigkeit zeigt in die falsche Richtung. Bei `5 / 3` (68/99 getriggert,
Support 0,374) haben die 31 übersprungenen Queries, bei denen beide Zweige den
gleichen Top-1 finden, mit Kaskade 22/31 Support gegenüber 9/31 ohne; die 32
Rank-Gap-Trigger kommen von 5/32 auf 17/32. Die Kaskade hilft also gerade dann,
wenn die Fusion einig ist; jede Einsparung kostet Support. Über alle 99 Queries
gibt es nur 2 Rerank-Verluste gegen 32 Gewinne. `3 / 4` hält mit 89/99 noch
0,485, spart aber nur 10 Queries und bringt keinen p50-Gewinn (242 ms).
`10 / 2` spart 51 Queries, fällt aber auf 0,323. Kein Punkt erreicht 0,50;
gegenüber `margin 0,05` ist `disagreement` bei ähnlicher Trigger-Rate schlechter
(0,404 vs. 0,444 bei 76 bzw. 74 Queries).

Empfehlung: `disagreement` nicht als Gate verwenden. Default bleibt
`trigger-mode=margin`, `trigger-margin=1.0` und `enabled=false`; für
latenzempfindliche Aufrufer bleibt `margin 0,05` der beste, einfachere
Kompromiss.

## Grenzen

- Kein AppCDS. Query-Vektoren liegen in einem kleinen LRU (Default 256, nur `queryVector`,
  keine Passage-Vektoren); der Chunk-Embedding-Cache bleibt Derby-basiert.
- `kb_search` hat keine Offset-Pagination; neue Query statt Schein-Cursor.
- Die Heading-Vektor-Rettung wirkt nur innerhalb eines Dokuments; COBOL-Fehler zwischen
  Language Reference und Programming Guide bleiben. Der `heading-vector-boost=14`
  repariert `cics-abend-handling` nur über eine dünne Score-Marge (Umschlag zwischen
  13 und 14); jede Korpus-/Tokenisierungsänderung kann die Frage erneut kippen.
- Semantische Fragen ohne Fachbegriff („jede Zeile löschen“ → `TRUNCATE`) bleiben schwer.
- `de-paraphrase` ist mit 0,867/0,795 deutlich besser als vor der Gold-Hygiene
  (0,833/0,735), aber nicht auf dem Niveau von `identifier`.
- COBOL bleibt schwach, weil Gold und Top-1 oft in verschiedenen Handbüchern liegen
  (Language Reference vs. Programming Guide); die Gold-Hygiene akzeptiert beide
  autoritativen Stellen.
- Ein Modellwechsel auf 1024 dim erfordert neuen Lucene-Index und Neu-Embedding.

## Nächste Hebel

1. **G** Chunking/Parser – Phase 1 umgesetzt: 29-Fragen-Regressionsset, IBM-Boilerplate-Filter,
   Layout-Extraktor. Phase 2: Chunk-Seitenbereiche aktiv (Schema v2), **Multi-Heading-Split
   aktiv** (Layout 0,881/0,745, nach Gold 0,913/0,802, nach Parser-Fix 0,925/0,817,
   nach Gruppen-Fixes 0,994/0,870; Chunking MRR 0,888); Single-Heading-Split und
   Budget 500 ohne Gewinn. Nächster Hebel ist nur noch `db2-ha-hadr`, nicht ein weiterer
   Layout-Split an diesem Parser.
2. **F** Gold-Ambiguitäten bereinigen – **umgesetzt** (19 Labels, 0,881/0,745 →
   0,913/0,802, keine Frage entfernt). Weitere Gold-Arbeit nur mit belegter Mehrdeutigkeit.
3. **COBOL-Dokumentfehler** adressieren (Language Reference vs. Programming Guide), z. B.
   über ein dokumentübergreifendes Signal; der Heading-Rerank wirkt nur innerhalb eines
   Dokuments.
4. Stärkeres Embedding (bge-m3) – optional, zurückgestellt (2,5–4× langsamer,
   p95-Risiko > 150 ms).
5. Spring-MRR zurück auf 0,933: eigenes Embedding oder Dual-Vektor-Index; derzeit bewusst
   offen.

## Messinvarianten (2026-10-29)

Audit und Reproduktionen: `docs/archive/reports/2026-10-29-mcp-audit.md`. Diese Eigenschaften
sind jetzt Test-verankert und dürfen nicht wieder aufgeweicht werden:

1. `total_matches` ist unabhängig von `top_k` und `offset`: fester BM25-Kandidatenpool
   (60 = historisches 6×-Fenster bei `top_k=10`, per `bm25-top-k` nur anhebbar) und
   feste KNN-Breite (`vector-top-k`). Ranking-Parität: IBM-Hybrid 0,988/0,858.
2. Ein Produktfilter kann `total_matches` erhöhen, weil der Per-Dokument-Cap
   produktabhängig ist (`max-chunks-per-doc-by-product`) — dokumentiert, kein Bug.
3. Das Answerability-Fenster ist auf die ersten fünf *reachable* Chunks fixiert;
   `confidence` und `answerable` dürfen nicht mit `top_k`, `offset` oder `mode` kippen.
4. `include_neighbors` liefert höchstens zwei Chunks vor und zwei nach dem Fokus und
   beschriftet jeden Nachbarn mit seiner eigenen Sektion.
5. Ein abgeschnittener Section-Read setzt `next_chunk_id`.
6. `embedding_coverage_ratio = covered_chunks / chunks`; `embedded_vectors` sind
   distinkte Vektoren (Content-Hash-Dedup), `dedup_factor = covered/vectors ≥ 1`.

### Answerability-Messung

Negativ-Sonden: `src/main/resources/eval/answerability-negatives.yaml` (300:
130 off-corpus inkl. 40 deutsch, 170 near-miss; jede Sonde ohne Zuhilfenahme des
Gates gegen den Live-Index geprüft, `-Dkb.verify.probes=true`). Messung aller
Gates in einem Lauf:

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid \
  --kb.eval.negatives=src/main/resources/eval/answerability-negatives.yaml
```

Gate-Auswahl: `kb.search.answerability-rule` = `v1`, `v2`, `mixed`, `strict`
(Default) oder `calibrated` (`KB_SEARCH_ANSWERABILITY_RULE`); `calibrated`
nutzt `src/main/resources/eval/answerability-model.properties` und fällt ohne
Modell oder Index-Statistik auf v1 zurück. `kb_search` meldet das antwortende
Gate in `answerability_method`.

Gemessen (IBM 162, hit@10-Teilmenge 160): v1 FPR 27,7 % / TPR 91,3 %;
v2 FPR 5,0 % / TPR 75,0 %; calibrated (10:1-Kostenschwelle 0,9091)
FPR 0,7 % / TPR 40,6 %, Brier 0,0768, AUROC 0,9551. Bestpunkt bei FPR ≤ 5 %:
TPR 80,0 % (Schwelle 0,6375). Details und CV-Tabelle in
`docs/archive/reports/2026-10-29-mcp-audit.md`.

### Online-Metriken

`kb_stats` aggregiert `query_log` global und pro Produkt (NULL als `unscoped`).
`zero_hit_rate = zero_hit / queries`, `answerable_rate = answerable / rows_with_verdict`;
alte Zeilen ohne Urteil zählen deshalb nicht in den Answerability-Nenner. `latency_p50_ms`
und `latency_p95_ms` werden in Java als Nearest-Rank-Perzentile aus den nicht-NULL
`latency_ms` berechnet, nicht in SQL. Ist ein Nenner leer, liefert `kb_stats` `null`
statt einer stillen 0; die strukturierten Felder heißen `zero_hit_rate`, `answerable_rate`,
`latency_p50_ms`, `latency_p95_ms`, `search_p50_ms`, `search_p95_ms` und
`query_metrics_by_product`.

`latency_p50_ms` bleibt der **Search-Core** (Query-Expansion, Cache, Embedding,
Lucene/Fusion, Rerank, Answerability) und ist eine gemischte Population aus Modi und
Cache-Zuständen über die letzten 20 000 Zeilen. `search_p50_ms` ist derselbe Wert
unter explizitem Namen. Zusätzlich liefert `kb_stats`:

- `resolve_p50/p95_ms`, `embedding_p50/p95_ms`, `lucene_p50/p95_ms`,
  `passage_rerank_p50/p95_ms`, `cross_encoder_p50/p95_ms`,
  `answerability_p50/p95_ms` aus den Stage-Spalten (Schema v8; alte Zeilen `NULL`),
- `mcp_search_tool_p50/p95_ms`, `mcp_http_post_p50/p95_ms`,
  `stats_refresh_p50/p95_ms` und die jeweiligen `*_sample_count` aus dem
  In-Memory-Ring.

Stage-Perzentile sind **nicht additiv**; jede Stufe hat eine eigene Population
(nur Zeilen, in denen die Stufe lief). `mcp_http_post` umfasst alle POST `/mcp`
(initialize, tools/list, tools/call, 401), nicht GET-SSE-Streams. Nach einem Neustart
sind die Ring-Werte weg; die Stage-Spalten in `query_log` bleiben erhalten.

`query_log` hat in diesem Stand **keine** automatische Retention-Implementierung;
die 20 000 Zeilen sind ein Recency-Fenster, kein Zufallssample. Die Docs-Flags unter
`--kb.retention.query-log-*` sind derzeit nicht im Code vorhanden und dürfen nicht als
funktionierend angenommen werden.

## Cross-Encoder IBM: Eingabeformat-Experiment (2026-10-30)

Frage aus `docs/plans/2026-10-30-answerability.md` (Phase 4): Wird der vorhandene
Cross-Encoder für IBM nutzbar, wenn er statt des langen Chunks ein kompaktes
Query/Passage-Paar sieht? Gemessen mit `--kb.mode=rerank-eval`
(`RerankFormatEvaluator`), Modell `mmarco-mMiniLMv2-L12-H384-v1` (vorhanden unter
`$KB_HOME/models`).

**Methode.** 162 IBM-Goldfragen, Hybrid-Top-20 vor dem Rerank, Passagen mit der
expandierten Query bewertet (wie in Produktion). Formate:

| Format | Passage |
|---|---|
| A | erste 200 Körper-Wörter |
| B | Heading-Pfad + erste 200 Körper-Wörter |
| C | bestes 200-Wort-Fenster im Chunk (Query-Überdeckung) |
| D | kein Rerank (Baseline) |
| E | Referenz: aktueller Produktionsinput (Titel + Heading-Pfad) |

„Token“ = whitespace-getrennte Wörter; das Modell trunkiert bei `max-length=256`.
Metriken @10, gepaarter Bootstrap über Fragen (10 000 Resamples, Seed 42,
95-%-Perzentilintervall). nDCG@10 ist hier gleich MRR@10, weil jede Frage genau
eine binäre Gold-Sektion hat (IDCG = 1). Rerank einmal über Top-20 und einmal nur
über Top-5 (Produktions-`top-n`).

**Gesamt, Rerank Top-5 (Produktionseinstellung):**

| Format | Recall@10 | MRR@10 | nDCG@10 | ΔnDCG@10 vs. D [95 % CI] | p95 Score@5 |
|---|---|---|---|---|---|
| D | 0,988 | 0,858 | 0,890 | +0,000 | – |
| A | 0,988 | 0,793 | 0,841 | −0,049 [−0,080, −0,018] | 644 ms |
| B | 0,988 | 0,855 | 0,887 | −0,003 [−0,027, +0,023] | 717 ms |
| C | 0,988 | 0,802 | 0,848 | −0,042 [−0,073, −0,010] | 667 ms |
| E | 0,988 | 0,843 | 0,878 | −0,012 [−0,041, +0,018] | 208 ms |

**Gesamt, Rerank Top-20:**

| Format | Recall@10 | MRR@10 | nDCG@10 | ΔnDCG@10 vs. D [95 % CI] | p95 Score@20 |
|---|---|---|---|---|---|
| D | 0,988 | 0,858 | 0,890 | +0,000 | – |
| A | 0,963 | 0,707 | 0,770 | −0,120 [−0,161, −0,078] | 2049 ms |
| B | 0,975 | 0,823 | 0,861 | −0,029 [−0,064, +0,006] | 2155 ms |
| C | 0,969 | 0,720 | 0,781 | −0,109 [−0,150, −0,067] | 2324 ms |
| E | 0,969 | 0,808 | 0,846 | −0,044 [−0,083, −0,006] | 548 ms |

**B vs. D je Produktstratum, Rerank Top-5:**

| Stratum | n | D nDCG@10 | B nDCG@10 | ΔB vs. D [95 % CI] | B p95 Score@5 |
|---|---|---|---|---|---|
| db2-luw | 53 | 0,902 | 0,910 | +0,008 [−0,041, +0,059] | 409 ms |
| db2-zos | 2 | 1,000 | 1,000 | +0,000 | 275 ms |
| cics | 43 | 0,878 | 0,865 | −0,013 [−0,059, +0,030] | 808 ms |
| cobol | 32 | 0,803 | 0,805 | +0,002 [−0,065, +0,069] | 539 ms |
| zos | 32 | 0,965 | 0,955 | −0,010 [−0,057, +0,028] | 789 ms |

**Entscheidung: negativ.** Kein Format erreicht nDCG@10 +3 pp mit einem
Intervall ohne 0. B ist das beste Kandidatenformat, liegt aber mit −0,3 pp
(Top-5) bzw. −2,9 pp (Top-20) unter der Baseline; beide Intervalle enthalten 0.
Die Latenz ist zusätzlich außerhalb des Budgets: 717 ms p95 für Top-5 gegenüber
208 ms beim heutigen Kurzinput (und dem dokumentierten Produktionswert von
284 ms). Der Harness reproduziert die bekannte Produktionsmessung über Format E
(0,843), was die Messkette validiert. `kb.rerank.products` bleibt unverändert
(`spring-batch`); IBM bleibt aus. Kein neues Modell, kein neues Flag.

Reproduktion:

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=rerank-eval \
  --kb.eval.file=src/main/resources/eval/questions-ibm.yaml
```

Der volle Bericht landet unter `$KB_HOME/eval/rerank-formats.md` (nicht im Repo).
Grenzen: p95 ist die reine Scoring-Stufe ohne Retrieval; Top-20-Rerank ist keine
Produktionseinstellung und dient nur der Frage, ob ein besseres Eingabeformat die
Kandidatenliste insgesamt verbessert.

### Mixed-Gate (Default 2026-10-31 bis 2026-11-05)

`kb.search.answerability-rule=mixed`: v1-Coverage für Prosa, v2-Identifier- und
Phrasenregeln nur für identifier-förmige Fragen. Paired-Messung (162 IBM + 300
Sonden): v1 27,7 %/91,3 %, **mixed 10,7 %/90,0 %**, v2 5,0 %/75,0 %,
calibrated 0,7 %/40,6 % (FPR/TPR). Mixed entfernt 51 der 83 v1-False-Positives
für 2 zusätzliche False-Negatives und ist damit Default.

### Mixed-Gate, Stand 2026-10-31 (nach Spring-Ingest)

v1 29,3 %/91,3 %, **mixed 15,3 %/91,3 %**, v2 7,0 %/76,9 %, calibrated
0,7 %/34,4 % (FPR/TPR, 300 Sonden + 162 Gold). Die Sonden wurden vor dem Ingest
verifiziert und müssen mit `-Dkb.verify.probes=true` neu geprüft werden.

### Strict-Gate (Default seit 2026-11-05)

`kb.search.answerability-rule=strict` baut auf `mixed` auf und prüft zusätzlich
die **technische Entität**, die die Frage nennt, gegen die Evidenz. Das ist die
Antwort auf den eigentlichen Near-Miss: Bei `spring.jpa.ddl-auto` matcht eine
Passage über `spring.jpa.hibernate.ddl-auto` fast jedes Wort; nicht die Prosa
fehlt, sondern der genannte Key.

Erkannt werden dotted keys/Pfade (`spring.config.import`, `logging.group` auch
als Präfix von `logging.group.web`), Underscore-Identifier
(`DB2_PARALLEL_SCAN_LEVEL`), Zuweisungen (`DISP=HOLD`), Kommando-Phrasen
(`EXEC CICS DELETE FILE`, `TSO RECOVER DATASET`), lowerCamelCase
(`passwordEncoder`), Produkt-/Eigennamen (`Helidon`, nicht bei deutschen
Fragen), Codes (`COMP-7`) und qualifizierte Nummern (`SMF record type 512`).
Ein technisch geformtes Query-Token, das im ganzen Korpus nicht vorkommt, ist
ebenfalls ein hartes Negativ; reine Prosa-Wörter sind ausgenommen, weil die
Body-Termstatistik Bindestriche nicht splittet. Kommandos dürfen auch über die
Option ohne `EXEC CICS`-Präfix belegt sein (Überschrift `RETURN IMMEDIATE`,
Prosa "the immediate option on the RETURN command"), sonst ginge eine echte
CICS-Antwort verloren.

Paired-Messung (300 Sonden + 159 IBM-Gold mit Top-10-Treffer, Hybrid; Korpus
35 835 Chunks, 207 Dokumente, `derbyRev` 9436, Index-Generation 180,
2026-11-05T21:07:06Z):

| Gate | TP | FP | FN | TN | FPR | TPR |
|---|---:|---:|---:|---:|---:|---:|
| v1 | 144 | 89 | 15 | 211 | 29,7 % | 90,6 % |
| mixed | 144 | 47 | 15 | 253 | 15,7 % | 90,6 % |
| **strict** | **144** | **3** | **15** | **297** | **1,0 %** | **90,6 %** |
| v2 | 120 | 22 | 39 | 278 | 7,3 % | 75,5 % |
| calibrated | 60 | 1 | 99 | 299 | 0,3 % | 37,7 % |

Kalibriertes Modell (out-of-fold): Brier 0,0762, AUROC 0,9565, PR-AUC 0,9245,
Risk-Coverage-AUC 0,3167; bester Punkt bei FPR ≤ 5 % ist Schwelle 0,6439 mit
TPR 81,1 %, das 10:1-Kostenziel bleibt bei 37,7 %. `strict` hält die TPR von
`mixed` auf IBM (144/159), Spring Boot (26/33) und Spring Batch (20/22) und
senkt die FPR von 15,7 % auf 1,0 %. Es braucht keinen
zusätzlichen Retrieval-Aufruf, kein Modell und keinen Cross-Encoder; die
Termstatistik wird bereits für `v2`/`calibrated` berechnet. Die drei
Rest-False-Positives (`off-en-47`, `off-en-90`, `nm-zos-09`) sind
Near-Miss-Grenzfälle; `nm-sb-15` wurde nach der Revalidierung durch eine
erfundene Suffix-Variante ersetzt. Die Sondenprüfung
(`-Dkb.verify.probes=true`) meldet 300/300 `valid`; die drei ersetzten Sonden
(`nm-sb-09`, `nm-sb-15`, `nm-sb-47`) stehen mit Grund im Plan. Der
Holdout-/Shadow-Teil aus
[2026-11-05-answerability-strict.md](plans/2026-11-05-answerability-strict.md)
bleibt offen; die 300 Sonden sind Regressionsschutz, kein unabhängiges
Testset.

`scripts/answerability-gate.sh <run-dir> [baseline-dir]` prüft FPR ≤ 10 % und
TPR ≥ 90 % auf der `answerability.json` eines Eval-Laufs (Exit 2 bei Verletzung,
fehlendem Artefakt oder Corpus-Drift; `--allow-corpus-drift` erzwingt den
Vergleich). `--rule=<name>` wählt die Gate-Zeile (Default `strict`).

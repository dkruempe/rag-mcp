# 03 — W2 Retrieval-Architektur

## W2-1 Query-Planer — PASS

`search/QueryPlanner` ist regelbasiert, ohne LLM und ohne Indexzugriff. Er liefert
`language`, `products`, `db2Platform`, `intents` (`identifier`, `howto`,
`compare`, `config`, `definition`, `table_lookup`), `entities`, `subQuestions`,
`ambiguities` und `comparison`. `kb_search` gibt den Plan unter `plan` zurück;
`planner=false` schaltet ihn ab. Latenz: reine String-/Regex-Arbeit, kein
messbarer Zusatz (Eval-p95 unverändert).

Tests: `QueryPlannerTest` (6 Fälle: Deutsch, Db2, Mehrprodukt, Vergleich,
Identifier, Determinismus) und `KbToolCatalogContractTest` (Plan vorhanden /
abschaltbar).

**Grenze:** Der Plan steuert derzeit die Teilfragen und die Antwortdaten, nicht
das Ranking. Das ist bewusst, damit bestehende Metriken nicht still umgestellt
werden.

## W2-2 Multi-Query und Evidenz-Cluster — PARTIAL

- `kb_search clusters=true` gruppiert Treffer nach `doc_id` + `section_ordinal`.
  Jeder Cluster trägt `key`, `doc_id`, `product`, `version`, `heading_path`,
  `chunk_ids`, `also_in` (weitere Chunks), `best_citation` und `support`
  (Anteil der Query-Inhaltstoken, die in Snippet/Heading des Clusters
  vorkommen).
- Cluster sind additiv; `hits` bleibt unverändert. Opt-in, weil der Brief-Payload
  sonst über das W0-2-Budget wächst.
- Ein echtes Multi-Query-RRF (2–4 Varianten) ist **nicht** umgesetzt; der Plan
  liefert die Struktur, die Ausführung bleibt eine Retrieval-Passage.

## W2-3 Quellenkonflikte — PARTIAL

- Metadatenkonflikt (Stufe 1): gleiche `heading_path`, unterschiedliche
  `product`/`version` → `conflict: {type: metadata, with: [...], reason: ...}`.
  Es wird nie entschieden, welche Quelle richtig ist.
- Werte-/Aussagenkonflikte (Stufe 2) sind **nicht** umgesetzt; sie brauchen eine
  Claim-Extraktion und ein belastbares Evaluationsset.

## W2-4 Follow-ups — PARTIAL

`plan.ambiguities` und die bestehenden `suggestions` (fehlendes Produkt,
Plattform, Version, Identifier) decken die quellenbasierten Hinweise ab. Eine
eigene Suchhistorie oder Server-Persistenz wurde bewusst nicht eingebaut.

## W2-5 Sektionsnavigation — PARTIAL

`kb_get_document` liefert `section_overview`, `available_section_ordinals`,
`next_section_ordinal` und `next_chunk_id`. Ein explizites „mehr aus dieser
Sektion“/`also_in` auf Dokumentebene fehlt noch; die Cluster aus W2-2 liefern
die Chunk-Ebene.

## Evaluierung

Die neuen Felder sind Vertragstests, keine Retrieval-Metrik. Ein Multi-Query-A/B
auf dem Holdout ist offen und in `09_remaining_work.md` beschrieben. Bestehende
Metriken (IBM scoped 0,969/0,852; Mixed 0,900/0,800) bleiben unverändert, weil
das Ranking nicht angefasst wurde.

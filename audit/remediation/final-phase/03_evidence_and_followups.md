# 03 — Evidenzqualität und Rechercheführung (W2-3, W2-4, W2-5, W1-4)

## W2-3 — Wertkonflikte Stufe 2

`search/EvidenceClusters` ersetzt die reine Cluster-Berechnung im MCP:

- **Claim-Extraktion** aus Snippets, konservativ: Einheiten (`255 bytes`, `30 seconds`),
  Versionsnummern (`11.5`), technische Codes (`SQLCODE -803`) und nackte Zahlen nur dann,
  wenn die Entitätsphrase eine konfigurierbare Größe nennt (`port`, `timeout`, `limit`,
  `length`, …). Die Entität sind die letzten bis zu drei Inhaltswörter vor dem Wert.
- **Stufe 1 (Metadaten):** gleiche `heading_path`, unterschiedliches Produkt/Version.
- **Stufe 2 (Wert):** gleiche Entität, unterschiedlicher normalisierter Wert. Typ:
  `product` (Produkte unterscheiden sich), `version` (Versionen unterscheiden sich) oder
  `value` (gleicher Scope, andere Aussage). Jeder Konflikt trägt `with`, `entity`,
  `value`, `other_values`, `context`, `reason` und `resolved=false`.
- Es wird **keine Wahrheitsentscheidung** getroffen; der MCP liefert weiterhin den
  Legacy-`conflict` (Metadaten) und additiv `conflicts[]`.

Grenzen: Die Heuristik arbeitet auf Snippets, nicht auf vollständigen Chunks; sie kann
Zahlen in unterschiedlichen Kontexten übersehen (kein NLP). Sie erfindet keine
Konflikte, wenn Entität oder Wert fehlen. Eine Precision-Messung auf einem gelabelten
Konfliktset ist noch offen (siehe `13_remaining_work.md`).

## W2-4 — Einheitliche Follow-ups

`search/FollowUps` klassifiziert jede Quelle (`set_product`, `clarify`, `verify_evidence`,
`search`, `narrow`), dedupliziert nach normalisiertem Text, ersetzt kürzere durch längere
Formulierungen derselben Aktion und begrenzt auf sechs Vorschläge. Quellen:
Zero-Hit-Diagnose, Answerability-Verdikt, Plattform-Ambiguität, mehrere Produktkandidaten,
Planer-Ambiguitäten und unbeantwortete Teilfragen. Der generische Db2-Hinweis entfällt,
wenn der Aufrufer `product=` gesetzt hat. `suggestions` bleibt der String-Vertrag;
`suggestions` und das additive `follow_ups[]` (mit `action`) kommen aus derselben Liste,
damit sie nicht widersprechen.

## W2-5 — Mehr aus Dokument/Sektion

`DocumentService.sectionContext` liefert:

- `also_in`: die geordneten restlichen Chunk-IDs der fokussierten Sektion (ohne die in
  diesem Read bereits gelieferten),
- `section_chunk_count`,
- `neighbour_sections`: die Sections mit Ordinal ±1, inklusive leerer Sections.

`kb_get_document` gibt das als `also_in`, `section_chunk_count` und
`neighbour_sections[]` aus und hängt eine Textzeile („More in section …“, „Adjacent
sections …“) an. Die Funktion liefert keine beliebigen Dokument-Chunks; sie bleibt
innerhalb der Sektionsgrenzen und der Ordinal-Reihenfolge.

## W1-4/B4 — Mehrprodukt-Evidenz

`search/MultiProductEvidence` ist die gemeinsame Kernimplementierung:

- `sub(product, query, SearchResult)` hält bis zu drei Referenzen, `coverage` (1,0
  answerable, 0,5 Evidenz ohne Verdikt, 0 sonst) und Status/Grund.
- `aggregate(primaryAnswerable, subs)` setzt `complete` nur, wenn das Primärergebnis und
  **alle** Teilfragen answerable sind. `covered`, `missingProducts` und `status`
  (`complete`/`partial_evidence`/`insufficient_evidence`) sind explizit.
- Der MCP setzt `multi_product_complete=false` und `missing_sub_questions`, sobald eine
  wesentliche Teilfrage fehlt; `answerable` bleibt nur dann true, wenn eine Teilfrage
  answerable ist. Eine Gesamtfrage gilt damit nie als vollständig, wenn eine Teilfrage
  unbeantwortet ist.

## Tests

`EvidenceClustersTest` (7: gleicher Wert, Wert-/Versions-/Produktkonflikt, andere
Entitäten, Support/also_in, Claim-Entität), `FollowUpsTest` (5),
`MultiProductEvidenceTest` (5), `DocumentServiceTest` (+2 Sektionskontext),
`KbToolCatalogContractTest` (Subfragen, Follow-ups, Clusters, Codes-only).

## Status

- W2-3: **PASS** (Heuristik + Tests; Precision-Messung offen)
- W2-4: **PASS**
- W2-5: **PASS**
- W1-4: **PASS** (Kernaggregation + Vertragstests; kein eigener Multi-Produkt-Metriksatz)

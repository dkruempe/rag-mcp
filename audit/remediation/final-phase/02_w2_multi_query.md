# 02 — W2-2: Multi-Query-Planung und RRF

**Finding:** W2-2 (INT-02/03) — es gab nur eine Retrieval-Passage; Cluster waren additiv,
aber keine Varianten und keine Fusions-Provenienz.

## Implementierung

- `search/MultiQueryPlanner` leitet aus dem deterministischen `QueryPlanner`-Plan nur
  Varianten mit konkretem Auslöser ab:
  - `identifier`: nur die extrahierten technischen Identifier, `keyword` (dedupliziert
    nach Kleinschreibung; `SQLCODE -803` wird nicht zu `-803 sqlcode 803`).
  - `product:<name>`: derselbe Text mit Produktfilter, eine Liste je genanntem Produkt.
  - Keine `normalized`-Variante mehr: sie wurde gemessen und verworfen (siehe unten).
  - Dedupe nach (Text, Produkt, Modus); Budget `kb.search.multi-query-max-variants`
    (Default 3, ohne Original).
- `search/MultiQueryFusion` fusioniert per RRF: `Σ weight / (k + rank)` mit
  Original 1,0, Identifier 0,8 (nur unterstützend), Produkt 0,8. Jeder Treffer wird über
  `chunk_id` dedupliziert; der Repräsentant behält den Snippet der zuerst rankenden
  Variante. Provenienz: `variants`, `ranks`, `agreement`; `matchedVariant()` ist
  deterministisch (Tie = Ausführungsreihenfolge, nicht Map-Iteration).
- Der Original-Top-Treffer wird im fusionierten Kopf verankert (Position ≤ 3), damit die
  Erweiterung die ursprüngliche Evidenz nicht verdrängt. Eine fehlgeschlagene Variante
  wird übersprungen, nie zum Fehler.
- MCP: `query_variants` auf Root-Ebene; pro Treffer `matched_variant`,
  `matched_variants`, `variant_ranks`, `multi_variant`. Zähler
  `kb.search.variants` je Variante.
- Konfiguration: `kb.search.multi-query-enabled` (**Default false**),
  `multi-query-max-variants`.

## Messung A3 (identischer Fingerprint, hybrid, unscoped)

| Set | Single Query | Multi-Query | p95 |
|---|---|---|---|
| IBM 162 | 0,747 / 0,565 | 0,735 / 0,550 | 160 → 150 ms |
| Spring Boot 33 | 0,818 / 0,656 | 0,818 / 0,624 | 161 → 154 ms |
| Spring Batch 23 | 0,826 / 0,743 | 0,826 / 0,743 | 161 → 160 ms |
| IBM chunking 29 | 0,862 / 0,759 | 0,862 / 0,759 | 243 → 221 ms |
| Deutsch 35 | 0,657 / 0,493 | 0,657 / 0,474 | 171 → 193 ms |
| Mixed 20 | 0,900 / 0,800 | 0,900 / 0,805 | 230 → 208 ms |

Zusätzliche Messgrößen: 1 Original + bis zu 3 Varianten (deterministisch); Dedupe
`uniqueCandidates`/`duplicatesRemoved` im Debug-Log und im `Merged`-Record; keine
Vervielfachung der Embedding-Kosten, weil Produktvarianten denselben Text und damit den
Query-Embedding-Cache nutzen.

## Ursachenanalyse

Die Varianten duplizieren überwiegend denselben Kandidatensatz. Jeder zusätzliche
RRF-Beitrag kann den Original-Rang-1-Chunk überholen; die Anker-Regel rettet ihn nur in
die Top 3, nicht auf Rang 1. Deshalb sinkt MRR, ohne dass Recall steigt. Die
`normalized`-Variante (Stopwort-Stripping) wurde zuerst entfernt, weil sie nur die
Reihenfolge umsortiert (IBM −0,015, Spring Boot −0,032, Deutsch −0,027); danach blieb der
Identifier-Effekt negativ, bis sein Gewicht auf 0,8 gesenkt wurde. Ein echter
Recall-Gewinn bräuchte Varianten, die den Kandidatensatz erweitern (z. B. andere
Tokenisierung oder ein anderes Feld), nicht eine weitere Rangliste desselben Feldes.

## Status: **PASS** (implementiert, getestet, gemessen; bewusst opt-in)

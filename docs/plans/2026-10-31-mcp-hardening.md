---
status: active
updated: 2026-10-31
supersedes: []
---

# Plan: MCP-Härtung nach Black-Box-Audit (2026-10-31)

Grundlage: externes Audit mit ~50 Aufrufen. Zwei Befunde sind reproduziert und
echt, zwei sind Fehllesungen der Metriken. Der Plan sortiert nach Schaden, nicht
nach Auffälligkeit.

## Verifiziert

**1. Ungültiger Zeilenbereich liefert den Dokumentanfang.**
`kb_get_document(doc_id=104, lines="L999999-L1000000")` → Chunk 436451, Zeile 1,
`truncated=true`. Erwartet: Fehler. Ein Agent, der sich auf die Zeilenangabe
verlässt, zitiert damit die falsche Passage.

**2. `answerable` hängt vom Offset ab.**
Gleiche Query, `total_matches` 23 in beiden Fällen:

| offset | answerable | confidence |
|---|---|---|
| 0 | true | 1,00 |
| 20 | false | 0,50 |

Ursache im Code: `SearchService` nutzt die volle Evidenz nur für `from == 0`;
tiefere Seiten fallen auf ihre eigenen Snippets zurück. Das war als Kompromiss
gedacht, ist aber falsch: das Urteil ist eine Eigenschaft der Query, nicht der
Seite.

**3. Cross-Source-Duplikate mit Versionsdrift.**
Doc 50 „AOT Cache" stammt aus `reference/pages/packaging/aot-cache.adoc` auf
Branch **main**, Doc 414 aus `how-to/pages/aot-cache.adoc` auf **v4.0.9**.
Gleicher Titel, zwei Quellen, zwei Versionen. Beide in Top-10.

## Fehlgelesen

- **„Nur 7 % Verdict-Logging"**: `query_log_verdict_fill_rate` ist kumulativ.
  5 204 von 73 952 Zeilen haben ein Verdict, weil 68 748 Altzeilen NULL sind.
  Neue Zeilen werden zu 100 % geloggt.
- **„Coverage 1.0 trotz 35 750 < 35 795"**: korrekt, Content-Hash-Dedup.
  `dedup_factor` steht seit dem Fix daneben.
- **„max_tokens ist weich"**: der Fokus-Chunk wird per Vertrag immer komplett
  geliefert. Die Property-Beschreibung sagt das nicht deutlich genug — Doku-Fix,
  kein Bug.

## P0 — Korrektheit (1–2 Tage)

1. **`lines` validieren.** Liegt der Bereich außerhalb `1..lineCount` oder
   schneidet er keinen Chunk, kommt `lines_out_of_range` mit dem gültigen
   Bereich zurück. Kein Fallback auf den Dokumentanfang. Test: drei Fälle
   (hinter dem Ende, vor dem Anfang, umgekehrt).
2. **`answerable` offset-unabhängig.** Evidenz immer aus dem
   `SearchOutcome` (Top-5 der reachable-Ordnung), nie aus der Seite. Test:
   dieselbe Query mit offset 0/5/10/20 → identisches Verdict und identische
   Confidence.
3. **Nebenläufigkeit messen, nicht raten.** 8 parallele Suchen: 0 Fehler, aber
   p95 2,5–2,9 s (~2,7 qps). Ursache eingrenzen (ONNX-Encoding vs. Lucene) und
   als Kapazitätsgrenze dokumentieren; kein Optimieren vor der Messung.

## P1 — Verträge (1 Tag)

4. **`max_tokens`** in der Beschreibung als „Soft-Budget, Fokus-Chunk immer
   vollständig" formulieren; optional `hard_budget=true` für Clients, die hart
   kürzen wollen.
5. **Score-Doku**: `score` ist der finale, geboostete Wert, `score_raw` der
   Fusionswert, `score_boost` das Verhältnis. In die Tool-Beschreibung, nicht
   nur in `score_note`.
6. **Selektor-Ambiguität**: `chunk_id` + `section_ordinal` gleichzeitig →
   `ambiguous_selector` statt stiller Priorität.
7. **Fehlertext** „No document 104 or chunk 1 found" trennen in
   `unknown_document` und `unknown_chunk`.

## P2 — Korpus-Hygiene (1–2 Tage)

8. **Doppelte Seiten**: gleicher Titel aus `reference` und `how-to` (AOT Cache,
   Packaging u. a.). Regel: bei identischem Inhalt Cross-Source-Dedup über
   Content-Hash; bei abweichendem Inhalt Source-Priorität (version-pinned
   `v4.0.9` vor `main`).
9. **Versionsdrift**: die bestehende `spring-boot-docs`-Quelle liest `main`,
   die neue `spring-boot-howto` `v4.0.9`. Auf eine Version festnageln und im
   Source-Editor dokumentieren.

## P3 — Kapazität (1 Woche, optional)

10. **Durchsatz**: 2,7 qps bei 8 Clients. Kandidaten: Query-Vektor-Cache
    (existiert, 256), ONNX-Threads (2 ist gemessen besser als 4), Batching,
    oder eine dokumentierte Warteschlange mit 503 oberhalb der Grenze.
    Acceptance: p95 ≤ 1 s bei 4 parallelen Clients oder eine belastbare
    Kapazitätsaussage.

## Reihenfolge

P0 → P1 → P2. P3 nur, wenn mehrere Clients parallel arbeiten sollen.

## Messprotokoll

- Jede Änderung mit Test, der ohne den Fix fehlschlägt.
- P0.2 mit Offset-Serie, nicht mit einem Einzelaufruf.
- P2 mit einem Duplikat-Report (`title` + `content_hash` gruppiert) vor dem
  Löschen; nichts ohne Beleg entfernen.

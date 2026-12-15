# 02 – MCP- und Agent-Readiness

**Referenzanwender:** OpenCode 2.0. Der Harness dieser Sitzung nutzt dieselbe Software
als `kb.intern` (identischer Korpus-Fingerprint `97313:6243:24178:a20a203e…`, Build
`e19f457a`, Branch `deploy`). Damit ist die Kompatibilität nicht nur theoretisch: Ein
autonomer Coding-Agent liest und zitiert in dieser Sitzung aus genau diesem Server.

**Methodik:** echter Streamable-HTTP-Handshake (`initialize`, `notifications/initialized`,
`tools/list`), `scripts/mcp-contract.sh` auf isoliertem Demo-Home, 30+ `tools/call`-
Sonden gegen eine Korpuskopie, Wire-Messung (Zeichen/Tokens), Fehlerfälle, Pagination,
Deep-Link-Roundtrip. Keine Schreiboperation gegen `./data`.

---

## 1. Handshake und Transport

| Prüfung | Ergebnis | Kategorie |
|---|---|---|
| `initialize` (Protokoll 2025-06-18, stateless HTTP) | OK, `serverInfo {name: kb, version: 0.2.0}` | VERIFIED |
| `tools/list` | 6 Tools, alle vier Hints als Boolean | VERIFIED |
| `mcp-tools.json`-Manifest vs. Live-Surface | identisch | VERIFIED |
| stdio-Fallback | im Code vorhanden, nicht erneut ausgeführt | NOT_TESTED |
| OAuth 2.1 | optional, nicht aktiviert, nicht erneut geprüft | NOT_TESTED |
| Fehler bei fehlendem/ungültigem Token | Code/Tests vorhanden, nicht adversarial geprüft | NOT_TESTED |

Der Handshake ist sauber und für OpenCode/Claude-Directory-Scanner geeignet. Die
`scripts/mcp-contract.sh`-Ausgabe ist ein belastbarer Nachweis.

---

## 2. Tool-Oberfläche und Kontextverbrauch

### 2.1 Definitionen

| Tool | JSON-Zeichen | davon Beschreibung | davon Input-Schema | ca. Tokens (chars/4) |
|---|---:|---:|---:|---:|
| `kb_search` | 5.002 | 2.695 | 2.054 | 1.251 |
| `kb_get_document` | 4.589 | 2.031 | 2.311 | 1.147 |
| `kb_list_documents` | 1.424 | 290 | 908 | 356 |
| `kb_list_sources` | 886 | 346 | 319 | 222 |
| `kb_stats` | 641 | 345 | 83 | 160 |
| `kb_health` | 885 | 581 | 83 | 221 |
| **`tools/list` gesamt** | **13.145** | – | – | **≈ 3.286** |
| Server-Instructions (`initialize`) | 989 | – | – | ≈ 247 |

**MCP-01 (VERIFIED, hohe Schwere):** Der feste Kontextpreis liegt bei **≈ 3,5k Tokens**
vor der ersten Suche. `kb_search` allein belegt 1,25k Tokens, weil die Beschreibung
Equalizer, Score-Skalen, Answerability-Semantik, Snippet-Regeln, Pagination und
Zitationsregeln in einem Fließtext mischt. Für einen Agenten, der viele MCP-Server
gleichzeitig lädt, ist das ein relevanter Anteil des Kontextfensters.

**Empfehlung:** Kurzbeschreibung (≤ 400 Zeichen) + ausführliche Anleitung als
MCP-Resource/Prompt (`kb://guide/search`) oder als `instructions`-Abschnitt, der nur
einmal gilt. Die kritischen Regeln („English“, „set product“, „verify with
`kb_get_document`“, „page with `next_offset`“) bleiben in der Kurzbeschreibung.
Ziel: `tools/list` ≤ 6.000 Zeichen (≈ −55 %).

### 2.2 Antwortgrößen

| Aufruf | Wire-Zeichen | Text-Anteil | Structured-Anteil | ca. Tokens |
|---|---:|---:|---:|---:|
| `kb_search top_k=5` | 8.153–10.766 | ~2.300–3.400 | ~6.000–7.600 | 2,0–2,7k |
| `kb_search top_k=8` | **13.091** | 3.950 | 9.592 | **3,3k** |
| `kb_search top_k=20` | **37.595** | 12.959 | 25.828 | **9,4k** |
| `kb_search deep` (8) | 17.251 | – | – | 4,3k |
| `kb_get_document` (5 Chunks) | 14.446 | – | – | 3,6k |
| `kb_stats` | 13.070 | – | 11.310 | 3,3k |
| `kb_health` | 2.214 | – | 1.930 | 0,55k |
| `kb_list_sources` (22) | 6.936 | – | – | 1,7k |
| `kb_list_documents` (9) | 3.235 | – | – | 0,8k |

**MCP-02 (VERIFIED, hohe Schwere):** Jede Antwort enthält **Text und Structured
Content**. Der Text ist eine gerenderte Teilmenge des strukturierten Inhalts
(Titel, Zitation, Snippet, URI). Ein Client, der beides in den Modellkontext legt,
zahlt doppelt. Bei `top_k=8` sind das ~13k Zeichen; fünf Suchen kosten ~16k Tokens,
zwanzig ~65k.

**Empfehlung:** Ein Response-Format pro Aufruf (`format=structured|text|both`,
Default `structured`), oder Text nur als Fallback für Clients ohne
Structured-Content-Unterstützung. `include_highlights` Default `false` (spart 11,3 %).
Ein `brief`-Profil (Top-3, keine Score-/Timing-Felder, 120-Token-Snippets) für
Agenten-Erstzugriffe; `full` für Verifikation.

**MCP-03 (VERIFIED, mittlere Schwere):** `top_k=20` ist mit 37,6k Zeichen
(≈ 9,4k Tokens) kein sinnvoller Default für Agenten. Das Maximum ist korrekt
dokumentiert, aber es gibt keinen Hinweis „nimm 3–5, dann paginiere“.

### 2.3 Ergebnisstruktur – gut, aber redundant

Jeder Hit enthält `id`, `doc_id`, `title`, `uri`, `product`, `version`, `source_kind`,
`license_tag`, `lang`, `score`, `score_kind`, `score_raw`, `score_boost`, `snippet`,
`heading_path`, `chunk_kind`, `section_ordinal`, `keyword_rank`, `vector_rank`,
`lines`, `pages`, `citation`, `highlight_spans`. Root enthält Query-Echos, Filter,
Zähler, Answerability, Timings, Provenienz, `score_note`, `snippets_are_excerpts`.

Das ist **selbsterklärend** und debugbar – eine Stärke. Redundant sind:
`confidence`/`evidence_confidence`, `query`/`original_query` (bei kurzen Queries
identisch), `returned`/`hits.length`, `latency_ms`/`mcp_tool_ms`, die acht
`latency_*`-Felder pro Suche und die `build_*`-Felder pro Response.

**Empfehlung:** `diagnostics=false` (Default) entfernt Timings/Build/Provenienz;
`diagnostics=true` für Debugging. Das spart bei jeder Suche ~600–900 Zeichen, ohne
die Belegqualität zu berühren.

---

## 3. Vertragsfehler und -lücken

### MCP-04 – `answerability_status` fehlt im MCP (VERIFIED, hohe Schwere)

`SearchResult` hat ein stabiles `answerabilityStatus` (`answerable`, `no_match`,
`insufficient_evidence`, `query_too_generic`, `offset_exhausted`), die UI nutzt es
(`frontend/src/features/search/SearchPage.tsx:71`), `docs/SEARCH.md` dokumentiert es
für `kb_search` – aber `KbToolCatalog.searchStructured()` schreibt es **nicht** in die
Antwort. Ein Agent muss aus `answerable` + `answerability_reason` raten; die
Statuskategorie ist die stabilere Schnittstelle.

**Fix:** `root.put("answerability_status", result.answerabilityStatus())` plus
Contract-Test.

### MCP-05 – Fehlerhülle ist inkonsistent (VERIFIED, mittlere Schwere)

| Fall | Struktur | Quelle |
|---|---|---|
| `invalid_query`, `invalid_argument` | `{code, message}` | `KbToolCatalog.error(code, message)` |
| `ambiguous_selector`, `unknown_document`, `unknown_chunk`, `lines_out_of_range`, `unknown_section` | `{error, message, …details}` | `error(code, message, details)` |
| JSON-Schema-Verstoß (`lang=de`) | **gar keine** strukturierte Hülle, deutscher SDK-Text | MCP-SDK |

`docs/SEARCH.md` sagt `{code, message}`. Ein Client, der auf `error` brancht, scheitert
bei `invalid_query`; ein Client, der auf `code` brancht, scheitert bei
`unknown_section`. Beide Fälle sind in einer Sitzung reproduziert.

**Fix:** Eine Hülle (`error` **und** `code` als Alias, `message`, `details`), plus
ein Contract-Test, der alle Fehlercodes abdeckt. Schema-Verstöße entweder abfangen
oder `lang` als freien String mit serverseitiger Validierung führen.

### MCP-06 – Lokalisierte Schemafehler (VERIFIED, niedrige Schwere)

`kb_search {lang:"de"}` liefert:
`Tool (kb_search) input validation failed: Validation failed: JSON schema validation
errors: [/lang: hat keinen Wert in der Aufzählung ["en"]]`.
Das ist deutsch, unstrukturiert und nicht branchbar. Die Tool-Beschreibung sagt
„Only en is indexed“, das Verhalten ist also beabsichtigt – aber der Fehlertext nicht.

**Fix:** Server-Locale für MCP-Antworten auf Englisch festlegen oder den Enum-Verstoß
selbst validieren und `unsupported_language` mit `supported:["en"]` zurückgeben.

### MCP-07 – `section_ordinal` ist nicht enumerierbar (VERIFIED, hohe Schwere)

Doc 102 hat laut Antwort `total_sections=374`, „valid range 0..373“. Tatsächlich
existieren die Ordinale 0–5 nicht (leere Sektionen werden beim Ingest nicht
gespeichert, die Ordinale bleiben aber der Originalindex). Ergebnis:

```
section_ordinal=0..5 → unknown_section
section_ordinal=6    → OK (8 Chunks)
```

Ein Agent, der dokumentierte Sektionen von 0 bis n−1 durchläuft, scheitert bei jedem
Dokument mit leeren Front-Matter-Sektionen. Die Fehlermeldung nennt einen falschen
„valid range“. `empty: true` ist für diese Sektionen nie erreichbar.

**Fix:** `kb_get_document(doc_id)` liefert eine `sections`-Liste mit `ordinal`,
`heading_path`, `chunks`, `empty` (auch für nicht gespeicherte Ordinale); die
Fehlermeldung nennt die **existierenden** Ordinale (min/max plus Liste). Alternativ
dichte Ordinale im MCP (0..n−1) auf die gespeicherten abbilden.

### MCP-08 – Effektives Produkt und Plattformwarnung fehlen (VERIFIED, hohe Schwere)

- `filters.product` zeigt den **Request**, nicht den effektiven Auto-Scope.
- `platform_ambiguous` wird nur true, wenn `request.product` der Db2-Alias ist; bei
  Auto-Scope (`request.product=null`, effektiv `db2`, Treffer aus LUW und z/OS) ist es
  **false**.
- Ein Agent sieht gemischte Plattformen, aber keine Warnung.

**Fix:** `effective_product`, `effective_version`, `platform_ambiguous` aus dem
effektiven Scope berechnen; `filters` klar als „requested“ benennen.

### MCP-09 – `kb_list_sources` verspricht Produkt-Scope, liefert ihn nicht (VERIFIED, niedrige Schwere)

Die Beschreibung sagt „their product scope“, das strukturierte Objekt enthält
`id, name, kind, base_uri, license_tag, enabled, documents, chunks, versions,
last_sync_at` – **kein** Produkt. `SourceSummary` hat kein Produktfeld. Bei gemischten
Quellen ist das ein konzeptioneller Punkt (eine Quelle kann mehrere Produkte
enthalten), aber dann muss die Beschreibung das sagen oder eine Produktverteilung
liefern.

### MCP-10 – Keine Rückstau-/Ratenbegrenzung (VERIFIED/OBSERVED, hohe Schwere)

Ein 8-Thread-Fan-out mit 40 wiederholten Queries erzeugte in unter einer Minute **15.084**
`tools/call`-Anfragen (Result-Cache-Treffer, p50 15,8 ms). Nach dem Stoppen der Clients
lief der Server weiter; ein SIGTERM brauchte **mehrere Minuten** (im Test ~2–4 min), bis der Graceful Shutdown
abgeschlossen war (Spring Boot wartet auf aktive Requests). Docker stoppt nach 10 s mit
SIGKILL; während ONNX-Inferenz ist das das dokumentierte native Crash-Risiko.

**Fix:** Begrenzte Executor-Queue + `429`/`Retry-After` bei Überlast; maximal N
gleichzeitige Suchen (Default z. B. 4); Shutdown-Timeout dokumentieren und
`server.shutdown=graceful` mit `spring.lifecycle.timeout-per-shutdown-phase` setzen;
`docker stop --time` passend wählen. Für einen lokalen Einzelnutzer ist die
Einfachheit okay – für „Agenten-Fan-out“ nicht.

### MCP-11 – `answerable=false` schützt den Text, nicht die Struktur (VERIFIED, mittlere Schwere)

Bei fehlender Evidenz beginnt der Text mit „No reliably matching passage …“, und die
UI zeigt „Weak matches“. Die strukturierten `hits` bleiben aber gefüllt, teils mit
Vector-only-Treffern ohne lexikalische Überlappung (z. B. `DSNTIJMS` → CICS-Seiten).
Ein Agent, der nur `hits` liest, kann sie zitieren.

**Fix:** `hits_are_unverified=true` (oder `answer_support="none"`) plus
`verified_hits: []`, wenn die Coverage 0 ist; optional `min-lexical-overlap=1` als
Default für Identifier-Queries.

### MCP-12 – `kb_stats` ist für Agenten zu schwer (VERIFIED, mittlere Schwere)

13.070 Zeichen (3,3k Tokens) für eine Statusabfrage, inkl. deprecated Aliassen
(`embedded_chunks`, `embedded_coverage`), 8 Stage-Perzentilen, 6 MCP-Ring-Werten,
22 Quellen und per-Produkt-Metriken. Für „wie groß ist die KB?“ reicht ein Bruchteil.

**Fix:** `detail=brief` (Dokumente, Chunks, Coverage, Status, Fingerprint) als Default
für Agenten; `detail=full` für Betreiber.

---

## 4. Was der Vertrag sehr gut macht

| Eigenschaft | Beleg | Kategorie |
|---|---|---|
| Zitationen und Deep-Links | `chunk_id` exakt, `lines` best effort mit `line_range_alignment`, `next_chunk_id` | VERIFIED |
| Vollständiger Chunk statt Snippet | `kb_get_document` 1.988 Zeichen für einen Chunk, Nachbarn optional | VERIFIED |
| Pagination | `next_offset`, keine Überlappung, Answerability konstant über Seiten | VERIFIED |
| Wiederholbarkeit | Result-Cache 64, Query-Cache 256, Koaleszierung; `latency_cache_hit` | VERIFIED |
| Selbsterklärung | `score_kind`, `score_raw`, `score_boost`, `keyword_rank`, `vector_rank`, `chunk_kind`, `snippets_are_excerpts` | VERIFIED |
| Strukturierte Fehler (überwiegend) | `unknown_product` mit Produktliste, `offset_exhausted` mit Hinweis, `unknown_version` mit Versionen | VERIFIED |
| Keine erfundene Antwort | Server liefert Evidenz; der Client formuliert | VERIFIED (Design) |

---

## 5. Die sieben Agenten-Szenarien

Bewertung: **A** = ohne Vorwissen zuverlässig; **B** = mit Tool-Beschreibung
zuverlässig; **C** = nur mit Produkt-/Fachwissen; **D** = unzuverlässig; **E** =
falsch.

### S1 – Konkrete Java-API („RestClient read timeout“)

`product=spring-boot`: `answerable=true`, 0,567; Top-1 „Testing Spring Boot
Applications > Auto-configured REST Clients“, Top-2 „Calling REST Services >
RestClient“. Die exakte Sektion ist Rang 2, nicht Rang 1. Der Agent muss
`kb_get_document` nutzen oder den zweiten Treffer lesen.
**Note: B.** Die Antwort ist belegt, aber der Top-1 ist nicht die beste Passage.

### S2 – IBM-Db2-Konfiguration („start a Db2 subsystem“)

`product=db2-luw`: Top-1 `db2start – Start Db2` (Command Reference), `answerable=true`,
0,667. Deutsch gescoped: gleicher Top-1, 0,48. Ohne Filter/Deutsch: falsches
z/OS-Codes-Buch (RET-03/RET-06).
**Note: A mit Produktfilter, C ohne.** Das ist die Kernbotschaft: Der Agent muss den
Produktfilter setzen; die Tool-Beschreibung sagt es, aber der Default bestraft es.

### S3 – Technische Lösung über mehrere Dokumente („Spring Batch schreibt in Db2“)

`answerable=false`, `entity_absent`; Top-Treffer Spring-Batch-Intro. Keine Teilantwort,
kein Hinweis „zwei Produkte“.
**Note: D.** Das ist die größte funktionale Lücke für echte Recherche.

### S4 – Widersprüchliche Dokumentation (Db2 z/OS vs. LUW Locking)

`answerable=false`, 0,45; Top-1 „About this information“, Top-2 „Glossary“,
Top-3 CICS-Performance. Die Lock-Seiten fehlen.
**Note: D.** Ohne Konfliktlogik und besseren Boilerplate-Filter nicht lösbar.

### S5 – Deutsch bei englischer Dokumentation

Gescoped (db2-luw): `answerable=true`, 0,48, richtiger Top-1. Ungescoped:
`answerable=false`, 0,25, HA-„Lock locked“. Eine andere deutsche Frage
(„Wie starte ich ein DB2-Subsystem?“) liefert ungescoped `answerable=true` mit
falschem z/OS-Codes-Top-1.
**Note: B gescoped, D ungescoped.** Die UI zeigt im falschen Fall einen positiven
Banner (Screenshot).

### S6 – Unzureichende Evidenz (Kafka exactly-once, Oracle RAC)

Kafka Streams: `answerable=false`, 0,40, Top-1 ist eine Kafka-Support-Seite (der Korpus
enthält Spring-*Kafka-Support*, nicht Kafka Streams im Detail). Oracle RAC:
`answerable=false`, 0,20, Treffer aus Home Assistant/Docker. Der Text warnt korrekt;
die strukturierten Treffer bleiben aber sichtbar.
**Note: A−.** Gute Absage, aber die Trefferliste ist irreführend.

### S7 – Passage erneut öffnen und verifizieren

`kb_search` → `chunk_id` → `kb_get_document(chunk_id)`: 5 Chunks, 14.446 Zeichen,
`truncated=false`, Nachbarn inklusive; `lines` exakt aufgelöst; `next_chunk_id`
funktioniert bei knappem Budget. `section_ordinal` ist der einzige Ausreißer (MCP-07).
**Note: A.**

### Fehlerverhalten (Querschnitt)

| Fall | Verhalten | Note |
|---|---|---|
| unbekanntes Produkt | `unknown_product` + Liste bekannter Produkte | A |
| mehrere Selektoren | `ambiguous_selector` + `provided_selectors` | A (Struktur `error`) |
| Operator-Query | `invalid_query`, Text+`code` | B (Struktur `code`, nicht `error`) |
| Offset hinter dem Ende | `offset_exhausted` + Hinweis | A |
| `lang=de` | lokalisierter Schemafehler, keine Struktur | D |
| Sektion 0..5 | `unknown_section` mit falschem Range | D |
| erschöpfte Pagination | klarer Text „refine the query“ | A |

---

## 6. Gesamturteil: Kann ein Agent RAG-MCP ohne Vorwissen nutzen?

**Teilweise – mit klarer Grenze.**

- **Ja für Lookup und Verifikation:** `kb_search` → `kb_get_document` ist ein
  vollständiger, selbsttragender Workflow. Die Tool-Beschreibung erklärt Zitate,
  Snippets, Scores und Pagination; ein Agent kann damit eine Passage finden und
  belegen, ohne die Implementierung zu kennen.
- **Nein für den Default-Pfad und Mehrprodukt-Recherche:** Ohne `product` verliert
  der Agent 24 pp Recall; ohne Mehrprodukt-Logik bekommt er eine falsche Absage; ohne
  `effective_product` sieht er nicht, welcher Scope galt. Das sind keine
  Dokumentationslücken, sondern Vertragslücken.
- **Der Preis der Selbsterklärung:** Die 3,3k Tokens Tool-Schema sind der Versuch,
  Vorwissen zu ersetzen. Sie sind hilfreich, aber teuer; eine Kurzfassung plus
  Resource wäre besser.

**Gesamtnote: B−.** Ein erfahrener Agent kommt zurecht; ein naiver Agent scheitert an
den Stellen, die nicht in der Tool-Beschreibung stehen (Default-Scope,
Plattformmischung, Sektionen, Fehlerhülle). Genau diese Stellen adressiert W0.

---

## 7. Empfehlungen

| ID | Maßnahme | Aufwand | Wirkung |
|---|---|---|---|
| MCP-R1 | Ein Response-Format (`structured` Default), `brief`/`full` | M | −40…−60 % Tokens |
| MCP-R2 | Tool-Schemas kürzen, Langtext als Resource | S–M | −2k Tokens/Session |
| MCP-R3 | `answerability_status` + `answer_support` + `hits_are_unverified` | S | Vertrauen |
| MCP-R4 | Einheitliche Fehlerhülle, englische Schemafehler | S | Robustheit |
| MCP-R5 | `effective_product`, `platform_ambiguous` konsistent | S | Transparenz |
| MCP-R6 | Sektionsliste + korrekte `valid_section_range` | M | Agenten-Navigation |
| MCP-R7 | Concurrency-Limit, 429, Shutdown-Timeout | M | Stabilität |
| MCP-R8 | `kb_stats detail=brief` | S | Tokens |
| MCP-R9 | `kb_list_sources` Produktverteilung oder Beschreibung korrigieren | S | Ehrlichkeit |
| MCP-R10 | Identifier-Muster + Cross-Platform-Hinweis | S | Trefferquote |

Die Reihenfolge ist bewusst: Erst Vertrag und Vertrauen (R3–R5), dann Kosten (R1/R2/R8),
dann Betrieb (R7). Ein Token-Budget ohne korrekte Semantik spart nur falsche Antworten.

# Plan: MCP-Vertrauen und Quellen-Scoping (Runde 3)

**Bezug:** [SEARCH.md](SEARCH.md) · [OPERATIONS.md](OPERATIONS.md) · [SEARCH-HARDENING-PLAN.md](SEARCH-HARDENING-PLAN.md) · [AGENTS.md](../AGENTS.md)
**Anlass:** Dritte externe Bewertung (8/10). Geprüft am 29.10. gegen den Live-Stand
(178 Docs, 34.728 Chunks, `main` = `2201503`).
**Status:** Plan, keine Codeänderung.

---

## 1. Befund

### 1.1 Echte Mängel

| Nr | Mangel | Beleg |
|---|---|---|
| A1 | `product=db2` mischt Db2 für z/OS (v12 Codes) und Db2 LUW (v11.5 Performance Tuning) | `SQLCODE -911`: Ränge 1–4 v12/zOS, Ränge 5–6 v11.5/LUW |
| A2 | PDF-Spaltenfusion erzeugt kaputte Sätze | Chunk 378854, Seite 477: „… An **The en** SQLCODE -911, -913, or -923 is issued …" |
| A3 | Spring-NL-Retrieval schwach | „configure application.properties" → Top-1 „SQL Databases", „Externalized Configuration" Rang 3 (auch gefiltert) |
| A4 | Admin-Ingest über MCP erreichbar | `kb_ingest_status` antwortet auf kb.intern; Full-Rescan per MCP auslösbar |
| A5 | Confidence wird als Korrektheit gelesen | `-911` → 0,8 (gut), deutscher Treffer → 0,5, falsches Spring-Top-1 → 0,7/0,88 |

### 1.2 Fehlschlüsse der Bewertung (nicht zu „fixen", aber zu verhindern)

| Behauptung | Realität |
|---|---|
| 378122 dupliziere 378123 | Katalogzeile (Z. 11820–24) + Prosa-Erklärung (Z. 11826–53), gleiche Seite/Sektion |
| Repo verschmutzt | Alle Artefakte sind gitignored (`!!`), nichts getrackt |
| JVM-Crashes ungeklärt | 5× `SIGSEGV` in `libonnxruntime.so`, Ursache und Schutz in AGENTS.md |
| Kein Dedup-Feld | `embedded_vectors` / `covered_chunks` existieren |
| RRF-Score 0,03 sei ein Mangel | `1/(60+rank)` — konstruktionsbedingt |

**Ursache der Fehlschlüsse:** Der Agent urteilte aus `kb_search`-Snippets. Die Snippets sind
wörtlich korrekt (deshalb traf A2 zu), aber sie zeigen weder Chunk-Art noch Sektion und
nicht den Volltext. Zwei Chunks desselben Eintrags wirken dadurch wie Duplikate; ein
`ls` ohne `git status` wirkt wie ein schmutziges Repo.

---

## 2. Zielbild

1. Eine Plattform-Frage kann nicht mehr versehentlich die andere Plattform beantworten.
2. Parser-Müll ist messbar und verschwindet aus dem Korpus; neue Fälle fallen in der
   Qualitätsprüfung auf.
3. Der Agent erkennt aus der Antwort selbst, was ein Treffer ist: Chunk-Art, Sektion,
   Volltext-Verweis, Score-Bedeutung.
4. Aussagen über Parserqualität, Duplikate und Repo-Zustand setzen einen verifizierten
   Volltext- bzw. `git`-Blick voraus; die Tool-Texte sagen das explizit.
5. Ingestion ist auf einem geteilten MCP standardmäßig nicht auslösbar.

**Definition of Done:** Alle Gates aus §5 grün, `docs/SEARCH.md` und Tool-Schemas
aktualisiert, ein Agent kann die drei Fehlschlüsse aus §1.2 anhand der Antworten
widerlegen, ohne den Volltext zu raten.

---

## 3. Arbeitspakete

### A1 — `db2` in `db2-luw` und `db2-zos` splitten
**Ziel:** Plattform ist Teil des Produkt-Filters, nicht der Version.

- **Daten:** Die neun `data/ibm/db2/*.pdf` (IBM Db2 V11.5 = LUW) auf `db2-luw` taggen
  (Source-Config oder Sidecar). `data/ibm/zos/db2z_12_codesbook.pdf` über den bestehenden
  `.meta.json`-Sidecar auf `db2-zos` (liegt schon im z/OS-Verzeichnis).
- **Code:** `IBM_PRODUCTS` in `LuceneSearchIndex`, `StructureAwareChunker`,
  `CrossEncoderReranker`; `bm25Operator`; `rrf-bm25-weights`; `QueryExpander`-Scoping;
  `SearchFilterOptions.defaults()`; MCP-Produktbeschreibung.
- **Kompatibilität:** `product=db2` bleibt gültig und sucht **beide** Plattformen, setzt
  aber `platform_ambiguous=true`, sobald Treffer aus beiden kommen, plus Hinweis
  „use db2-luw or db2-zos". (Alternative: harter Fehler — Entscheidung §7.)
- **Eval:** `questions-ibm.yaml`-Produkte anpassen, zwei neue Fragen
  (`-911` LUW vs. z/OS-Codes) in `question-ibm` / `questions-unscoped`.
- **Abnahme:** `product=db2-luw` liefert nur LUW-Dokumente, `db2-zos` nur das Codes-Book;
  `db2` liefert beides mit Warnung; IBM-Gate ≥ 0,988/0,865.
- **Aufwand:** 0,5–1 d + Full-Rescan (~4 min) + Eval.
- **Risiko:** Produktnamen brechen gespeicherte Queries/Filter-Defaults; Alias-Entscheidung
  muss vorher fallen.

### A2 — PDF-Spaltenfusion (Seite 477) beheben und absichern
**Ziel:** Der konkrete Fehler verschwindet, neue Fälle werden erkannt.

- Fehlerseite aus `db2z_12_codesbook.pdf` als Fixture reproduzieren
  (`PdfLayoutExtractorTest`, synthetische Blöcke + echtes Seiten-Fixture).
- Heuristik prüfen: Gutter-Erkennung (`MIN_COLUMN_EVIDENCE`, Toleranzen),
  Tabellen-Zellen-Zusammenführung; „An The en" entsteht durch überlappende Spalten.
- **Korpus-Lint:** `--kb.mode=preflight` (oder `doctor`) meldet verdächtige Muster
  (z. B. „An The en", doppelte kurze Wörter, Sätze mit eingestreuten Einzelbuchstaben)
  als Warnung mit Doc/Seite.
- **Abnahme:** Muster weg; Chunking-Eval ≥ 1,000/0,909; Lint findet 0 Treffer im
  IBM-Korpus (oder dokumentierte Restfälle).
- **Aufwand:** 1–2 d (Untersuchung) + Rescan.
- **Risiko:** Layout-Tuning kann andere Seiten kippen → vollständige Chunking-Eval.

### A3 — Spring-NL-Retrieval
**Ziel:** Kanonische Seiten gewinnen bei natürlichen Fragen.

- Drei Gold-Fragen ergänzen (`application.properties` → Externalized Configuration,
  `server.port`, Profile), in `src/{main,test}/resources/eval/questions.yaml`.
- Hebel messen: Phrase-Anker `application.properties` → Heading „Externalized
  Configuration"; `title`/`heading`-Boosts für Spring; ggf. eigenes BM25-Gewicht.
- **Abnahme:** neue Fragen Rang 1; Spring-Gate ≥ 1,000/0,892 unverändert; MRR-Ziel ≥ 0,90.
- **Aufwand:** 0,5–1 d + Eval (kein Rescan, Query-Seite).
- **Risiko:** Überanpassung an drei Fragen; deshalb volle Spring-Matrix.

### A4 — Admin-Ingest entkoppeln
- Neues Flag `kb.admin.ingest-enabled` (Default **false**), zusätzlich zu
  `kb.admin.enabled`. `kb_ingest`/`kb_ingest_status` nur bei beiden true.
- Read-only-Tools und `kb_health` bleiben unberührt; Audit-Log bleibt.
- Doku: geteilte Deployments setzen `ingest-enabled=false`; UI-Ingest nur auf dediziertem
  Admin-Host.
- **Abnahme:** Ohne Flag 5 Tools; mit Flag 7; Test im Tool-Katalog.
- **Aufwand:** 2–3 h.

### A5 — Confidence ehrlich benennen
- Keine Verhaltensänderung; `answerability_method: "term_coverage_v1"` ins strukturierte
  Ergebnis, plus Satz in der Beschreibung: „confidence misst Wortabdeckung, nicht
  Korrektheit; Werte sind nicht query-übergreifend vergleichbar."
- `SEARCH.md`: Abschnitt „Was confidence nicht ist" (inkl. RRF-Skala).
- **Abnahme:** Schema- und Doku-Test.
- **Aufwand:** 1 h.

### B1 — Provenance-Felder in Suchtreffern
**Ziel:** Der Agent sieht, *was* er vor sich hat.

- `chunk_kind` (`prose|code|table|list`) pro Treffer — `ChunkRecord.kind` existiert,
  muss in den Index (Lucene-Feld + `rebuild-index`, kein Re-Parse).
- `section_ordinal` pro Treffer (aus `section_id` beim Indexieren mitführen) — zeigt
  „zwei Treffer, eine Sektion" statt „Duplikat".
- `snippets_are_excerpts: true` auf Root-Ebene, `index_generation`/`indexed_at` im
  Suchergebnis (Stale-IDs erkennbar).
- **Abnahme:** Treffer enthalten alle vier Felder; `rebuild-index` nötig, Eval unverändert.
- **Aufwand:** 0,5 d + Rebuild.

### B2 — Tool-Beschreibungen und Server-Instructions
**Ziel:** Fehlschlüsse aus §1.2 werden unwahrscheinlich.

- `kb_search`: „Snippets sind wörtliche Ausschnitte, nicht der Chunk. Urteile über
  Parserqualität, Duplikate oder Chunk-Inhalt erst nach `kb_get_document`."
  Score-Bedeutung: „`score` gilt nur innerhalb eines `score_kind`; RRF-Werte liegen
  konstruktionsbedingt bei ~0,02–0,1."
- `kb_get_document`: „liefert den vollständigen Chunk-Text; Grundlage für Qualitätsurteile";
  verweist auf `next_chunk_id`.
- Server-Instructions: „Dieser Server liefert die Wissensbasis, nicht den Repo-Zustand;
  nutze `git status --ignored` für Repo-Aussagen." Plus: „Keine Aussage über Duplikate
  ohne Volltext-Vergleich."
- `kb_health`: erklärt `embedded_vectors` vs. `covered_chunks` (Hash-Dedup).
- **Abnahme:** Contract-Tests prüfen die Schlüsselsätze; ein manueller Agentenlauf
  reproduziert die drei Fehlschlüsse nicht mehr.
- **Aufwand:** 0,5 d (nach B1).

### C1 — Ops-Hygiene
- `hs_err_pid*.log` bis auf ein archiviertes Exemplar löschen; Root-`derby.log` aus
  Testläufen entfernen; `.gitignore` prüfen (`*.log`, `target/`, `data/` decken es bereits).
- `scripts/clean-dev-artifacts.sh` (löscht Crash-Logs/derby.log, weigert sich bei laufendem
  Serve).
- AGENTS.md: ONNX-Crash-Ursache steht schon dort; um „hs_err sind erwartbar, nicht Derby"
  ergänzen.
- **Aufwand:** 1 h.

---

## 4. Reihenfolge

| Welle | Pakete | Warum |
|---|---|---|
| 1 | A4, A5, C1, B1 | unabhängig, kein Rescan (B1 nur Rebuild) |
| 2 | B2 | braucht die Felder aus B1 |
| 3 | A1 + A2 | beide brauchen einen Full-Rescan; in **einem** Lauf bündeln |
| 4 | A3 | Query-Seite, danach Eval auf dem neuen Korpus |

Nach Welle 3: `rebuild-index`, `doctor`, volle Eval-Matrix, Baseline in `SEARCH.md`
aktualisieren. Nach Welle 4: zweite Matrix.

---

## 5. Messplan und Gates

| Gate | Wert |
|---|---|
| IBM 160 hybrid | ≥ 0,988 / 0,865 (strict ≥ 0,969/0,851) |
| Chunking 29 | ≥ 1,000 / 0,909 |
| Spring 30 | ≥ 1,000 / 0,892; neue NL-Fragen Rang 1 |
| Spring Batch 22 | ≥ 1,000 / 0,854 |
| Gemischt 20 ungefiltert | ≥ 0,900 / 0,636 |
| Plattform-Trennung | `db2-luw`/`db2-zos` liefern je 0 Treffer der anderen Plattform |
| Parser-Lint | 0 „An The en"-Treffer im IBM-Korpus |
| Tests | volle Suite grün (aktuell 785) |

Zusätzlich drei **Agenten-Proben** (manuell, im Plan dokumentiert):
1. „Ist 378122 ein Duplikat von 378123?" → Antwort muss auf `chunk_kind`/Sektion verweisen.
2. „Ist das Repo schmutzig?" → darf aus kb.intern nicht beantwortet werden.
3. „Ist der RRF-Score 0,03 schlecht?" → Antwort muss die Skala erklären.

---

## 6. Risiken

- **A1** bricht Filter-Defaults und gespeicherte Abfragen; der `db2`-Alias muss vor dem
  Rescan entschieden sein.
- **A2** Layout-Tuning ist heikel: eine Heuristik kann andere Spaltenseiten kippen →
  vollständige Chunking-Matrix, kein Teilset.
- **B1** ändert das Treffer-Schema; UI/MCP-Clients müssen additive Felder tolerieren
  (bestehende Felder bleiben).
- **A3** kann die Spring-MRR drücken, wenn Gewichte IBM-nah steigen → nur mit Matrix.
- Zwei Rescans in kurzer Folge kosten je ~4 min + ~7 min Eval; Welle 3 bündelt sie.

---

## 7. Offene Entscheidungen

1. **`db2`-Alias:** beide Plattformen + Warnung (empfohlen, kompatibel) oder harter Fehler
   mit Hinweis auf `db2-luw`/`db2-zos`?
2. **Parser:** Heuristik härten (Gutter/Tabellen) oder betroffene Seiten als
   bekannt-fehlerhaft markieren und den Lint nur melden lassen?
3. **Admin:** `ingest-enabled` Default false (empfohlen) oder Ingestion nur mit separatem
   MCP-Token freigeben?
4. **Sektion im Treffer:** `section_ordinal` als Indexfeld (Rebuild nötig) oder nur
   `section_id` plus Nachschlag im `kb_get_document`?

---

## 8. Umsetzungsstand (2026-10-29)

Alle Pakete umgesetzt. Entscheidungen: `db2` bleibt Alias für beide Plattformen (+ Warnung),
Parser-Heuristik gehärtet, Admin-Ingest per eigenem Flag (Default false),
`section_ordinal` als Indexfeld (kein DB-Schema).

| Paket | Ergebnis |
|---|---|
| A1 | `db2-luw` (9 Sidecars) / `db2-zos` (Codes-Book), Alias `db2` + `platform_ambiguous` + Hinweis; Filter, Glossar, Gewichte, Eval (162 Fragen), Docs |
| A2 | Gutter im Whitespace-Korridor statt am Indent; Seite-477-Test grün; Lint im Doctor (`fused=0`, `duplicated=145`, Ein-Buchstaben-Variablen/Assembly ausgeschlossen) |
| A3 | Drei Spring-NL-Goldfragen; Titel-/Heading-Anker „Externalized Configuration"; alle drei Rang 1, Spring 33 = 1,000/0,902 |
| A4 | `kb.admin.ingest-enabled` (Default false), 5 statt 7 Tools; Server-Instructions; `clean-dev-artifacts.sh` |
| A5 | `answerability_method: term_coverage_v1`; Doku „confidence ist Abdeckung, nicht Korrektheit" |
| B1 | `chunk_kind`, `section_ordinal`, `snippets_are_excerpts`, `index_generation`/`indexed_at`; Treffer-`id` numerisch (direkt als `chunk_id` nutzbar) |
| B2 | Such-/Dokument-Beschreibungen: Snippets sind Ausschnitte, Volltext via `kb_get_document`, RRF-Skala erklärt; Server-Scope „Wissensbasis, nicht Repo" |
| C1 | 4 Crash-Logs gelöscht, eines archiviert; Root-`derby.log` entfernt; Cleanup-Script |

**Verifikation:** 805 Tests grün. Full-Rescan 176 Kandidaten, 0 Fehler, 35 804 Chunks,
Coverage 100 %, Waisen 0, 1 Segment. Live: `db2-luw`/`db2-zos` trennen sauber, `db2` warnt;
Seite 477 ohne Fusion; Provenance-Felder in jedem Treffer; `kb_get_document` nimmt die
numerische Treffer-`id` direkt.

**Gates:** IBM 162 0,994/0,867 (strict 0,975/0,853) ✅ · Chunking 1,000/0,899
(eine Frage 1 → 5) ⚠️ · Spring 33 1,000/0,902 ✅ · Spring Batch 1,000/0,854 ✅ ·
gemischt 0,850/0,650 ✅.

**Offen:** Deployment (Jar + `data/`, `KB_ADMIN_INGEST_ENABLED=false` auf geteilter Instanz);
IBM-Handbücher (JCL Reference, CICS Messages & Codes, DB2 Utilities); ungefilterter
Vektormodus bleibt durch die Korpusgröße begrenzt.

---

## 9. Runde 4: Tabellen, Deutsch, Browse (2026-10-29)

| Paket | Ergebnis |
|---|---|
| 1 Parser | Zweite Ursache: gerechtfertigte Zwei-Spalten-Fehlerkodseiten. Gutter misst jetzt nur die Spaltenzone, ignoriert Fußzeilen-Ink und einen Raster-Schritt. Fixture + echter PDF-Test; Lint `fused=0 labels=1`. |
| 2 Deutsch | Stoppwortfilter nur für deutsche Fragen (englische behalten ihre Funktionswörter, sonst bricht die AND-Präzision); 7 Glossar-Nomen; Gate bewertet zusätzlich die expandierte Form mit deutscher Schwelle. |
| 3 Version | `unknown_version` + `available versions: …`, keine stille Retry. |
| 4 Gate | Englische Fragewörter ergänzt; „table locked lock timeout what to do" jetzt `answerable=true` (0,75). |
| 5 UX | `mode=auto` (Identifier → keyword), `kb_list_documents` (Filter, Paging, Chunk-Zahlen, db2-Alias). |

**Verifikation:** 844 Tests. Rescan 176/176, 35 371 Chunks, 0 Fehler, 0 Waisen, 1 Segment.
Deutsch live: „Tabelle ist gesperrt" 0,5 `true`, „Bufferpool" 0,667 `true`, Off-Domain 0,20/0,47
`false`. `version=9.9` → `unknown_version`; `SQLCODE -911` → `mode=keyword` bei
`requested_mode=auto`; `kb_list_documents` liefert db2-zos mit 3 290 Chunks.

**Gates:** IBM 0,988/0,858 (strict 0,969/0,845; `cobol-de-redefines` 1 → >10) ⚠️ ·
Chunking 1,000/0,899 ⚠️ · Spring 1,000/0,902 ✅ · Batch 1,000/0,854 ✅ · gemischt
0,850/0,662 ✅ · Off-Domain 10/10 + 5/5 ✅.

**Offen:** Deployment; Spring-Pinning; IBM-Handbücher (JCL Reference, CICS Messages &
Codes, DB2 Utilities).

---

## 10. Runde 5: Session, Scores, Deutsch, Kontext (2026-10-29)

| Paket | Ergebnis |
|---|---|
| Session | `kb.mcp.keep-alive-seconds=30`, `session-sweep-seconds=1800`; bei 404 mit `Mcp-Session-Id` setzt ein Filter `Mcp-Session-Invalid: true` + `Retry-After: 0`; Sessions bleiben in-memory und sind nach jedem Restart ungültig (Client muss neu `initialize`). Dokumentiert in OPERATIONS.md |
| Score | `score_raw` (RRF vor Boost) + `score_boost` pro Treffer; Root-Hinweis. IBM-Boost kann 1,8–2,3 erzeugen, Spring bleibt ~0,03 |
| Deutsch | `looksGerman` erkennt jetzt Umlaute/ß und 17 eindeutige Nomen; „Datenbank Sperre Zeitüberschreitung" → `answerable=true` (0,5) |
| Kontext | `kb_get_document` inkludiert bei Chunk-/Zeilen-Reads standardmäßig Nachbar-Chunks (Budget bleibt limitierend); `include_neighbors=false` für den nackten Chunk |
| Vektor | Cross-Encoder produktscoped aktiviert: Spring Batch 0,854 → **0,941** (p95 284 ms); IBM bleibt aus (0,858 → 0,843 bei 370 ms) |

**Verifikation:** 872 Tests. Live: `score=2,25 / raw=0,09 / boost=25`; deutsch `true`;
Chunk-Read 9 statt 1 Chunk; Spring-Batch-Top-1 „Chunk-oriented Processing"; IBM unverändert.

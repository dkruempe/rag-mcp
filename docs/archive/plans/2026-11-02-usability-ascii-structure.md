---
status: archived
updated: 2026-11-02
supersedes: []
---

# Usability: ASCII-Quelle und strukturierte Suchtreffer

**Stand:** 2026-11-02
**Status:** Umgesetzt (Schema v5); alte Daten fallen ohne Full-Rescan auf das bisherige Verhalten zurück.
**Ziel:** Spring-AsciiDoc-Handbücher direkt an der zitierten Stelle als Original öffnen
und Suchtreffer mit erhaltener Struktur (Einrückung, Code, Listen, Tabellen, Bilder)
anzeigen – ohne Änderung der Retrieval-Qualität oder der Suchlatenz.

## 1. Ist-Zustand und Ursache

- `AsciiDocParser` normalisiert Prosa zu einer Zeile, entfernt Inline-Markup und
  reduziert Bilder auf `Image: <alt>`. Der Chunk-Text ist damit ein gutes
  Retrieval-Format, aber kein gutes Anzeigeformat.
- `SnippetExtractor` liefert einen Plain-Text-Ausschnitt. Der Reader rendert nur
  `CODE`, `TABLE` und `LIST` strukturiert; gemischte Chunks werden zu Prosa.
- `lineStart`/`lineEnd` sind **simulierte Zeilen des normalisierten Dokuments**,
  nicht Zeilen der Originaldatei. Ein Quelltext-Link kann damit nicht exakt springen.
- Für Spring-Dokumente liegt die Originaldatei bereits als Roh-Blob unter
  `$KB_HOME/raw/<2>/<sha256>`; es fehlt nur ein Endpunkt und die Zuordnung
  Chunk → Originalzeile.

## 2. Leitentscheidungen

1. **Retrieval-Text bleibt unverändert.** Chunk-Text, Chunk-Hash, Embeddings und
   Lucene-Analyse werden nicht angefasst. Die bestehenden Eval-Baselines bleiben
   gültig. Struktur und Quellposition werden additiv daneben gespeichert.
2. **Anzeige wird beim Ingest vorberechnet.** Kein AsciiDoc-Parsing und kein
   Rohdatei-Scan im Such-Hotpath. Die Suche liest weiterhin nur Lucene; die
   HTML-Suche lädt für die angezeigten Treffer zusätzlich ein vorberechnetes
   HTML-Fragment per Sammelabfrage.
3. **Original bleibt Original.** Der Quelltext-Viewer zeigt die Rohdatei
   zeilennummeriert und springt per `#L<n>` exakt zur Zeile. Er ist bewusst keine
   Asciidoctor-Neuimplementierung.
4. **Bilder werden lokal mitgeliefert.** Beim Ingest werden referenzierte Bilder
   aus dem lokalen Git-Checkout in den BlobStore kopiert und über eine
   dokumentgebundene Asset-Tabelle ausgeliefert. Kein externer CDN-Zugriff.
5. **Alte Daten bleiben benutzbar.** Neue Spalten/Indizes sind nullable; ohne
   Rescan fällt die UI auf das bisherige Verhalten zurück. Für die neuen Daten ist
   ein `--kb.full-rescan=true` nötig, weil Parser- und Chunk-Metadaten neu
   entstehen.

## 3. Datenmodell (additiv, Schema v5)

### 3.1 `chunk`

| Spalte | Typ | Bedeutung |
|---|---|---|
| `source_line_start` | `INT NULL` | 1-basierte erste Originalzeile des Chunks |
| `source_line_end` | `INT NULL` | 1-basierte letzte Originalzeile des Chunks |
| `presentation` | `CLOB NULL` | sicheres, vorgerendertes HTML-Fragment für die Anzeige |

`line_start`/`line_end` bleiben unverändert die normalisierten Zeilen für
Zitationen und MCP. `source_line_*` setzt der `AsciiDocParser`; der Viewer kann auch
Markdown/`text/plain` anzeigen, dann ohne Zeilensprung.

### 3.2 `document_asset`

| Spalte | Typ | Bedeutung |
|---|---|---|
| `doc_id` | `BIGINT` | Dokument |
| `logical_path` | `VARCHAR(1000)` | Pfad aus dem AsciiDoc, z. B. `chunk.png` |
| `blob_path` | `VARCHAR(1000)` | relativer Pfad im bestehenden `raw/`-BlobStore |
| `mime` | `VARCHAR(100)` | `image/png`, `image/jpeg`, … |
| `size` | `BIGINT` | Bytes |
| Primärschlüssel | `(doc_id, logical_path)` | ein Asset pro Dokument/Pfad |

Erlaubt werden nur rasterbasierte Bilder (`png`, `jpg/jpeg`, `gif`, `webp`) bis
10 MB. SVG wird in v1 bewusst nicht ausgeliefert (aktive Inhalte).

### 3.3 Lucene

Nur zwei zusätzliche **StoredFields**: `source_line_start`, `source_line_end`.
Keine Analyse, kein Vektor, keine Änderung an BM25/KNN/RRF. `presentation` kommt
nicht in den Index, um Indexgröße und Rebuild-Zeit nicht zu verdoppeln.

## 4. Ingest-Pipeline

```
fetch → parse → chunk → present → persist
```

1. **Parser:** `AsciiDocParser` merkt sich pro `NormBlock` die Originalzeilen
   (`NormSection.BlockSource`). Der Blocktext selbst bleibt unverändert.
2. **Chunker:** `ChunkDraft` erhält `sourceLineStart`/`sourceLineEnd` aus den
   beitragenden Blöcken (Minimum/Maximum). Bei geteilten Prosa-Blöcken wird der
   Blockbereich übernommen; der Sprung landet damit mindestens am richtigen Block.
   Keine Änderung an Chunk-Grenzen, Reihenfolge oder Text.
3. **Bild-Assets:** `SourceAssetService` löst `image::…` relativ zur lokalen
   Quelldatei auf (inkl. Antora-Kandidaten `images/` und `assets/images/`),
   prüft Pfadgrenzen und kopiert erlaubte Bilder in den BlobStore.
4. **Präsentation:** `AsciiDocPresentationRenderer` rendert den Quellbereich des
   Chunks in ein sicheres HTML-Fragment:
   - Code-/Literalblöcke als `<pre><code>` mit exakter Einrückung,
   - Listen mit Einrückungstiefe,
   - Tabellen als echte `<table>`,
   - Bilder als `<figure><img>` über den Asset-Endpunkt,
   - Überschriften, Absätze, Admonitions,
   - unbekannte Direktiven als sichtbarer, harmloser Hinweis.
   Alles wird escaped; es gibt kein Roh-HTML aus der Quelle.
5. **Persistenz:** `DocumentIngestWriter` schreibt Chunk-Metadaten und
   Präsentation sowie die Asset-Zeilen in derselben Transaktion. Die
   Asset-Tabelle wird pro Dokument ersetzt.

Nicht-AsciiDoc-Quellen behalten `presentation = NULL` und werden wie bisher
gerendert.

## 5. Web-UI

### 5.1 Quelltext-Viewer

- `GET /document/{id}/source?line=N` – zeilennummerierte Rohdatei, aktueller
  Bereich hervorgehoben, Anker `#L<n>`.
- `GET /document/{id}/source/raw` – Original als `text/plain; charset=utf-8`.
- Erlaubte Quellen: `text/asciidoc`, `text/markdown`, `text/plain` bzw.
  `.adoc/.asciidoc/.ad/.md/.txt`; Größenlimit 16 MB.
- Links:
  - Suchtreffer: „Open ASCII source at line N“
  - Reader: pro Chunk „Source Lx–Ly“, im Dokumentkopf „Open original ASCII source“
- Sicherheit: `text/plain`, `X-Content-Type-Options: nosniff`,
  `Content-Disposition: inline`, kein HTML-Rendern der Rohdatei.

### 5.2 Strukturierte Treffer

- `SearchPageController` sammelt die Chunk-IDs der Treffer und lädt
  `presentation` in **einer** `IN (…)`-Abfrage.
- `SearchPageRenderer` rendert bei vorhandener Präsentation das HTML-Fragment;
  sonst bleibt der bisherige Snippet-Pfad aktiv.
- `DocumentPageRenderer` nutzt `presentation` für den Chunk-Body, falls vorhanden.
- CSS ergänzt `.chunk-presentation`, `.source-lines`, `.source-line`,
  `.source-figure`; keine Inline-Scripts, keine externen Assets.

### 5.3 Assets

- `GET /document/{id}/asset?path=<logicalPath>` liefert nur Zeilen aus
  `document_asset`; der Pfad wird nie direkt im Dateisystem aufgelöst.
- Antwort mit `Content-Type` aus der DB, `ETag`, `Cache-Control`,
  `X-Content-Type-Options: nosniff`, `Cross-Origin-Resource-Policy: same-origin`.

## 6. Performance und Qualität

| Bereich | Auswirkung |
|---|---|
| Retrieval | unverändert: gleicher Chunk-Text, gleicher Hash, gleiche Analyzer, gleiche Vektoren |
| Suche | `SearchService`/Lucene unverändert; nur `/search` lädt Präsentationen für ≤ 20 Treffer in einer Abfrage |
| Reader | liest `presentation` mit den ohnehin geladenen Chunks; Altzeilen `NULL` fallen zurück |
| Quelltext-Viewer | liest einen Roh-Blob und rendert Text; keine Volltextsuche, kein PDF-Parsing |
| Ingest | zusätzliches Rendern und Bildkopieren nur beim Batch; kein Einfluss auf `serve` |
| Index | +2 StoredFields pro Chunk; `presentation` bleibt außerhalb von Lucene |
| Qualität | keine Änderung an Chunk-Grenzen/Text; Eval-Sets müssen unverändert bleiben |

## 7. Umsetzungsschritte

1. **Fundament:** Schema v5 + Migration, `ChunkRecord`/`ChunkDraft`/
   `IndexedChunk`/`SearchHit`, JDBC, Lucene-Felder, Parser-Quellbereiche,
   Chunker-Propagation.
2. **Präsentation:** `AsciiDocPresentationRenderer`, `SourceAssetService`,
   `DocumentAsset`-Persistenz, Ingest-Verdrahtung.
3. **Web:** Quelltext-Controller + Renderer, Asset-Controller,
   Such-/Reader-Integration, CSS.
4. **Tests:** Parser-Quellbereiche, Chunker, Renderer (Escaping, Code, Listen,
   Tabellen, Bilder), Schema/Repository, Web-Endpunkte, Migration, Fallbacks.
5. **Verifikation:** gezielte Tests, kompletter Testlauf, `package`, Eval-Smoke
   mit unveränderten Golddaten; danach optional Rescan eines Spring-Testhomes.

## 8. Bewusst nicht in v1

- Vollständiger Asciidoctor-Renderer (Includes, Attribute, Makros, Diagramme).
- SVG-Auslieferung und externe Bild-URLs.
- Änderung der MCP-Snippet-Ausgabe (MCP bleibt Plain-Text, die UI wird reich).
- Automatischer Rescan bestehender Installationen; erforderlich ist ein
  expliziter `--kb.full-rescan=true`.

## 9. Verifikation (2026-11-02)

- `mvn -B -ntp test`: **1192 Tests, 0 Fehler, 16 übersprungen**.
- `mvn -B -ntp -DskipTests package`: `target/kb.jar` gebaut.
- End-to-End mit einem lokalen AsciiDoc-Git-Repo:
  - `batch --kb.full-rescan=true` schreibt Quellzeilen, `presentation` und
    `document_asset`.
  - `/search` zeigt Code, Liste, Tabelle und Bild aus der Präsentation sowie
    „Open ASCII source at line 7“.
  - `/document/1/source?line=8#L8` liefert die zeilennummerierte Rohdatei mit
    Highlight; `/source/raw` liefert `text/plain`.
  - `/document/1/asset?path=diagram.png` liefert `image/png`.
  - Die Antwort trägt `Content-Security-Policy`, `X-Content-Type-Options: nosniff`
    und `Cross-Origin-Resource-Policy: same-origin`.
- Retrieval-Text, Chunk-Hash und Analyzer wurden nicht verändert; die
  Schema-Migration v4→v5 ist durch `DatabaseBootstrapTest` abgedeckt.

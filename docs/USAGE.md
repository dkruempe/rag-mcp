---
status: active
updated: 2026-11-09
supersedes: []
---

# Verwendung

**Bezug:** [README.md](../README.md) · [Dokumentations-Hub](README.md) · [SOURCES.md](SOURCES.md) · [SEARCH.md](SEARCH.md)

## Wofür?

`kb` beantwortet Fragen zu technischer Dokumentation **mit prüfbaren Belegen**. Ein
LLM-Client wie OpenCode oder Claude Desktop fragt den MCP-Server, der Server liefert
Abschnitte mit `doc_id`, Zeilenbereich und bei PDFs Seitenbereich; die Antwort bleibt beim
Client.

Typische Fälle:

- „Wie sperre ich in Db2 eine Tabelle explizit?“ → SQL Reference, Abschnitt `LOCK TABLE`.
- „Wie funktioniert `EXEC CICS LINK`?“ → CICS Developing Applications/Intercommunication.
- „Was bedeutet SQLCODE -803?“ → Db2 SQL Reference.
- „Wie initialisiere ich eine COBOL-Struktur?“ → Language Reference, `INITIALIZE statement`.
- Interne Confluence-Seiten, PDF-Handbücher und HTML-Dokumentation durchsuchen.
- Im Client nachvollziehen, **wo** eine Aussage steht, statt nur eine Antwort zu erhalten.

**Nicht** gedacht als: Cloud-Suche, Multi-Tenant-Dienst, Chatbot mit eigener
Antwortsynthese, Ersatz für ein vollständiges CMS oder für OCR-Scans ohne Textlayer.

## Voraussetzungen

- JDK 21
- Maven 3.9+
- Optional: ~266 MB ONNX-Modell für die Vektorsuche (`scripts/download-model.sh`)
- Ein lokaler Rechner; keine externen Dienste im Betrieb

## Schnellstart in fünf Minuten

```bash
mvn package

# 1) Layout, kommentierte YAML und Demo-Korpus anlegen
java -jar target/kb.jar --kb.mode=init --kb.home=/tmp/kb-demo

# 2) Demo-Korpus einlesen (der init-Befehl nennt den exakten Aufruf)
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-demo/application.yml \
  --kb.home=/tmp/kb-demo --kb.mode=batch

# 3) Server starten (terminal 1)
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-demo/application.yml \
  --kb.home=/tmp/kb-demo

# 4) Client-Snippets und Health prüfen (terminal 2)
java -jar target/kb.jar --kb.mode=connect --kb.home=/tmp/kb-demo
java -jar target/kb.jar --kb.mode=probe
```

Danach:

- UI: <http://127.0.0.1:8080/> (Dashboard als Landeseite; `/status`, `/search`,
  `/document/{docId}`)
- MCP: `http://127.0.0.1:8080/mcp`
- Erste Suche im Client: „How do I configure a Spring Boot application?“

`init` ist idempotent und überschreibt keine vorhandene Datei. Es legt `derby/`, `lucene/`,
`raw/`, `logs/`, `backup/`, `models/`, drei Demo-HTML-Seiten und eine kommentierte
`application.yml` an.

Eine bestehende Datenbank wird beim Start automatisch und idempotent auf **Schema 8**
gebracht: Additive, idempotente Schritte ergänzen fehlende Tabellen und Spalten —
`admin_job`, `skipped_item`, die Answerability-Spalten in `query_log`,
`chunk.source_line_start`/`source_line_end`/`presentation`, `document_asset` inklusive
`description` für Diagrammtexte und `metric_snapshot`; fehlende Seitenbereiche werden aus
`section` nachgefüllt. `schema_version` zeichnet danach 8 auf. Chunk-Hashes
und Embeddings bleiben unverändert; für die Anzeige im Lucene-Index danach
`--kb.mode=rebuild-index` ausführen. Quellzeilen, Präsentation, Assets und Diagrammtexte
entstehen beim Parsen und benötigen für bestehende Dokumente einmalig
`--kb.full-rescan=true`.

## Docker (optional)

```bash
export KB_ADMIN_PASSWORD="$(openssl rand -base64 32)"   # Compose verlangt sie
docker compose up -d --build
curl -fsS http://127.0.0.1:8080/actuator/health
```

Compose startet genau einen `serve`-Container mit `kb-data:/data`, Loopback-Port
`127.0.0.1:8080`, `KB_ADMIN_ENABLED=true` und Derby als Default. H2 ist optional:

```bash
KB_DB_URL='jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE'
```

Ohne `KB_DB_URL` bleibt es bei Derby. Ein zweiter Container auf demselben Volume ist wegen des
Lucene-Schreibers verboten; für Offline-Arbeit den Dienst stoppen und
`docker compose run --rm kb --kb.mode=…` verwenden. Modell, Backup und Registry:
[DOCKER.md](DOCKER.md).

## Datenbank: Derby oder H2

Derby bleibt der Default. Für H2 die URL setzen, entweder als Umgebungsvariable oder als
CLI-Flag:

```bash
KB_DB_URL='jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE' java -jar target/kb.jar
java -jar target/kb.jar --kb.db.url='jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE'
```

- Der Treiber wird aus der URL abgeleitet; weitere Properties sind nicht nötig.
- H2 braucht ein **frisches `KB_HOME`**. Ein Wechsel Derby ↔ H2 migriert keine Daten.
- Benutzer/Passwort sind derzeit leer; der Schutz ist der Datei-/Volume-Zugriff.
- `AUTO_SERVER=TRUE` erlaubt mehrere DB-Prozesse, aber **nicht** mehrere Lucene-Writer.
  Es bleibt bei einem `serve`-Prozess pro `KB_HOME`.
- Backup: H2 nutzt `BACKUP TO` und schreibt `kb.zip`; der Restore-Drill ist für H2 noch
  offen ([H2-SPIKE.md](decisions/2026-10-25-h2-vs-sqlite.md), [OPERATIONS.md](OPERATIONS.md#backup)).

## Quellen anbinden

Quellen werden deklarativ unter `kb.sources[]` registriert. Die vollständige Referenz steht
in [SOURCES.md](SOURCES.md). Kurz:

```yaml
kb:
  sources:
    - kind: HTML_DIR
      name: interne-handbuecher
      baseUri: /srv/handbuecher
      licenseTag: COMPANY_INTERNAL
      configJson: '{"product":"internal","lang":"de","recursive":true}'
```

```bash
# Ingestion; der Daemon muss gestoppt sein
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-local.yml \
  --kb.mode=batch --kb.source=interne-handbuecher
```

Unterstützte Quellen:

| Quelle | `kind` | Details |
|---|---|---|
| Git-Repository | `GIT_REPO` | öffentliche HTTPS-Repos, AsciiDoc/Markdown/HTML/PDF |
| HTML-/PDF-Verzeichnis | `HTML_DIR`, `PDF_DIR` | lokale Handbücher, optional Sidecar-Metadaten |
| Confluence Data Center/Server | `CONFLUENCE` | REST v1, PAT/Basic, inkrementell |
| IBM Docs | `IBM_DOCS` | Sitemap-basiert, HTML |
| IBM-PDF-Handbücher | `PDF_DIR` | empfohlener stabiler IBM-Weg |
| Öffentliche Web-Doku | `PUBLIC_WEB` | Sitemap-basiert, HTML/PDF, Bot-/Lizenzregeln beachten ([`examples/public-web.yml`](../examples/public-web.yml)) |
| Home Assistant | `GIT_REPO` | [`examples/home-assistant-docs.yml`](../examples/home-assistant-docs.yml); Branch `current`, CC BY-NC-SA 4.0, ~620 MB |

Mehrere Include-/Exclude-Muster pro Quelle: `includeGlobs`/`excludeGlobs` sind JSON-Arrays;
die Singular-Felder `includeGlob`/`excludeGlob` bleiben als Fallback. Details und Beispiele
stehen in [SOURCES.md](SOURCES.md).

Vor dem Schreiben testen:

```bash
java -jar target/kb.jar --kb.mode=preflight --kb.source=ibm-db2 --kb.limit=5
java -jar target/kb.jar --kb.mode=preview --kb.source=ibm-db2 --kb.limit=2 --kb.preview-chunks=3
```

`preflight` und `preview` lesen, parsen und chunken nur; sie schreiben weder Derby/H2 noch
Blobs noch Lucene. Sie brauchen die Datenbank und damit einen **gestoppten**
`serve`-Daemon.

## Ingestion und Digest

```bash
# Normale Ingestion
java -jar target/kb.jar --kb.mode=batch --kb.source=meine-quelle

# Parser-/Chunker-Änderung erzwingen
java -jar target/kb.jar --kb.mode=batch --kb.source=meine-quelle --kb.full-rescan=true
```

Am Ende steht eine Zeile wie:

```
ingest-digest: candidates=42 deleted=1 changed=6 unchanged=35 failed=0 skipped=0 active=112 failed_docs=0 pending=0 deleted_docs=1
```

Bedeutung: `candidates` = gefundene Dokumente, `changed`/`unchanged` = in diesem Lauf
geschrieben bzw. übersprungen, `deleted`/`deleted_docs` = upstream verschwunden,
`failed`/`skipped` = Fehler in diesem Lauf bzw. offene `skipped_item`-Zeilen.

Fehlgeschlagene Dokumente erneut versuchen:

```bash
java -jar target/kb.jar --kb.mode=retry-failed
java -jar target/kb.jar --kb.mode=retry-failed --kb.source=meine-quelle
```

### Admin-Weboberfläche

Bei `kb.admin.enabled=true` (Docker: `KB_ADMIN_ENABLED=true`) startet derselbe
`serve`-Prozess zusätzlich die Admin-UI unter `/admin`. Login über
`KB_ADMIN_USER` und `KB_ADMIN_PASSWORD` (oder `KB_ADMIN_PASSWORD_HASH`).
Fehlversuche werden pro Remote-Adresse und Benutzername gedrosselt (5 pro Minute,
15 Minuten Lockout); HTML-Antworten tragen eine strikte CSP ohne Inline-Styles oder
Inline-Scripts.

Die UI kann Ingestion, Full Rescan, Index-Rebuild, Backup, Retry failed,
Preflight/Preview, Evaluationen, Quellenverwaltung und Dokument-Aktivierung
starten. Unter `/admin/sources` lassen sich lokale `PDF_DIR`/`HTML_DIR`-Quellen
mit Pfad, Produkt, Version, Sprache und `recursive` anlegen und per Preflight
testen. Unter `/admin/documents` lassen sich einzelne Dokumente deaktivieren
(sie verschwinden aus Lucene, bleiben aber in Derby) und wieder aktivieren.
Jobs laufen
asynchron im selben JVM, ein Admin-Job gleichzeitig (auch Preflight/Eval).
Fortschritt, Rate und ETA gibt es für Ingest/Rebuild; Backup/Eval zeigen Status
und Meldung. Cancel ist für Ingest/Rebuild kooperativ, bei Backup/Eval kann der
laufende Schritt noch abschließen. Die Job-Seite zeigt Meldung und Detail, keine
Log-Ansicht. Die JSON-Sicht liegt unter `/api/admin/**`. Eval-Sets müssen unter
`KB_HOME/eval/*.yaml` liegen oder im Jar enthalten sein. Restore und
Container-Start/-Stop bleiben CLI bzw. Docker/Compose vorbehalten.

### Laufzeit-Ingestion über `kb_ingest`

Neue Inhalte lassen sich im laufenden `serve`-Prozess über das MCP-Tool `kb_ingest`
einlesen, ohne den Dienst zu stoppen. Der Job läuft im selben JVM, asynchron und
serialisiert; Start, Ende und Fehler landen im Audit-Log. Voraussetzung ist
`kb.admin.enabled=true` (Docker-Compose setzt das), bei gesetztem `KB_MCP_TOKEN`
zusätzlich der Bearer-Token.

```json
{
  "name": "kb_ingest",
  "arguments": {
    "source": "ibm-db2",
    "full_rescan": false
  }
}
```

`source` weglassen, um alle aktivierten Quellen zu verarbeiten. Ein paralleler Aufruf wird
abgelehnt. Ein separater `batch`-Prozess gegen denselben Lucene-Index bleibt verboten – auch
mit H2.

### Live-Fortschritt und ETA

`batch` und `rebuild-index` starten standardmäßig **keinen HTTP-Server**. Für einen
kleinen read-only Fortschritts-Server den Port explizit setzen:

```bash
java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.progress-port=8081
```

Dann zeigt `http://127.0.0.1:8081/` Phase, Fortschritt, Rate und ungefähre Restzeit.
Der Server liest nur den In-Memory-Tracker; er öffnet weder Derby noch Lucene. Binden
lässt er sich über `--kb.progress-bind=127.0.0.1` (Default), deaktivieren über
`KB_PROGRESS_PORT=0`.

Im laufenden `serve`-Modus erscheint derselbe Fortschritt im Dashboard, wenn der Job
über `kb_ingest` gestartet wurde. Die JSON-Sicht liegt unter
`/api/dashboard/progress`. Während der Index-Phase gilt: Die Suche nutzt bis zum
abschließenden Lucene-Commit weiterhin den alten Index; das Dashboard zeigt das
explizit an.

Embedded Derby erlaubt weiterhin **keinen** parallelen `serve`- und `batch`-Prozess
auf demselben `KB_HOME`. Live-Fortschritt im Batch-Modus kommt deshalb aus dem
optionalen Mini-Server, nicht aus dem normalen Dashboard.

## Suche messen (Chunking-Eval)

Zusätzlich zum 160er-IBM-Set gibt es ein 29-Fragen-Regressionsset für Tabellen, Code,
Fehlercodes, mehrseitige Abschnitte, Syntax und Headings:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval \
  --kb.eval.file=src/test/resources/eval/questions-ibm-chunking.yaml \
  --kb.eval.mode=hybrid
```

Aktuell (Multi-Heading-Split, Parser-Fix, Default-Index, 350-Token-Chunks,
Boilerplate-Filter, e5-base): **0,966 Recall / 0,888 MRR**, p95 216 ms. Die frühere
Phase-1-Baseline lag bei 0,966/0,834. Nach Chunker-/Parser-Änderungen mit
`--kb.full-rescan=true` ingestieren und den Index neu bauen. Details:
[SEARCH.md](SEARCH.md#chunking-und-parser-phase-12), [PDF-QUALITY.md](PDF-QUALITY.md).

IBM 160 (Hybrid, Top-10) steht nach Gold-Hygiene, Parser-Fix, CICS-Alias und Gruppen-Fixes bei **0,994/0,870**,
strict 0,975/0,856. Die reine Layout-Messung davor bleibt **0,881/0,745**; die 19
korrigierten Gold-Labels änderten weder Index noch Gewichte, nur die Bewertung.
Kategorien: identifier 1,000/0,910, en-natural 0,988/0,829, de-paraphrase
1,000/0,917. Spring 30 bleibt 1,000/0,903. Details: [PDF-QUALITY.md](PDF-QUALITY.md),
[QUALITY-REPORT.md](archive/reports/2026-10-25-quality-report.md), [SEARCH.md](SEARCH.md).

Phase 2 hat die Chunk-Seitenbereiche aktiviert (`S. 1764-1764` in der UI, `pages` in
`kb_search`) und den **Multi-Heading-Split** als Default (`kb.ingest.pdf-layout=true`):
IBM 160 0,825/0,704 → **0,881/0,745**, Chunking MRR 0,834 → **0,925**, Spring unverändert.
Parser-Fix und Gruppen-Fixes hoben IBM auf **0,994/0,870**; Chunking-Recall
blieb 0,966, MRR liegt nach Rangwechseln bei 0,888. Das 500-Token-Budget blieb ohne
Gewinn (0,911 → 0,911) und ist nicht aktiviert. Details:
[CHUNKING-PHASE2.md](archive/plans/2026-10-25-chunking-phase2.md#8-ergebnis-2026-10-25).

## Server und Oberfläche

```bash
java -jar target/kb.jar
```

- MCP: `http://127.0.0.1:8080/mcp` (Streamable HTTP)
- Health: `http://127.0.0.1:8080/actuator/health`
- Dashboard/Landeseite: `/` und `/dashboard`
- Status: `/status`
- Suche: `/search?q=lock%20table&product=db2`
- Dokument: `/document/108#L3583-L3583`, `/document/108?lines=L3583-L3583` oder exakt
  `/document/108?chunk=<chunkId>&lines=L3583-L3583#chunk-<chunkId>`
- PDF-Viewer: `/document/108/pdf/view?page=1764` (physische PDF-Seite, standardmäßig als
  gerendertes Seitenbild für gute Lesbarkeit auf iOS)
  - `?mode=image` (Default): eine Seite als PNG, mit Zoom (Fit/+/−) und Vollansicht
  - `?mode=pdf`: die extrahierte Einzelseite im browser-nativen PDF-Viewer
  - `?full=1`: Vollansicht ohne Site-Header/Footer; `?full=0` führt zurück
- Original-PDF: `/document/108/pdf` (vollständiges PDF für Druck, Zoom oder Download)

Alle Seiten nutzen eine gemeinsame responsive Shell mit lokalem `/assets/app.css` und
`/assets/app.js`, Light/Dark-Theme, Sticky-Header und mobiler Navigation. Die Website ist
read-only, HTML-escaped, ohne externe Fonts/CDN und ohne POST; das JavaScript ist nur
progressive Enhancement (Theme, mobile Navigation, Copy-Buttons).

Die Shell ist als iOS-Web-App vorbereitet: `apple-mobile-web-app-*`-Meta-Tags,
`/assets/manifest.webmanifest`, ein 180×180-Apple-Touch-Icon sowie PNG-/SVG-Favicons.
„Zum Home-Bildschirm hinzufügen“ startet die App im Standalone-Modus; Safe-Area-Insets,
44px-Touch-Ziele und 16px-Formularfelder verhindern Notch-Überlappungen und iOS-Auto-Zoom.

Die Suche gruppiert Treffer je Dokument, zeigt Rank-Chips und die Query-Transparenz
(original/expanded/mode/total/truncated) und kopiert die Zitation. Product, Language und
License Tag sind Dropdowns mit den tatsächlich indizierten Werten (plus bekannten
Produkten wie Spring Boot/Spring Batch). Jeder Treffer hat „Open document“ und den
exakten Chunk-Link (`?chunk=…`); bei PDFs zusätzlich die physische Seite
(`/document/{id}/pdf/view?page=N`). Der Dokumentleser zeigt eine sticky Outline,
Abschnitts-Cards und Seiten-/Zeilenbereiche; `?lines=` bleibt als Fallback erhalten. Für
exakte PDF-Seiten ist nach Parser-/Chunk-Änderungen ein Full-Rescan nötig.

### PDF-Struktur in Suchtreffern

IBM-PDF-Chunks werden beim Ingest ebenfalls als `chunk.presentation` vorgerendert.
Suchtreffer und Reader zeigen dadurch:

- Code mit erhaltener Einrückung (`<pre>`), auch COBOL-Beispiele mit nur zwei
  Leerzeichen, wenn die Monospace-Schrift sie als Code ausweist,
- Tabellen als echte Tabelle oder als spaltenerhaltender `<pre>`-Fallback,
- Listen als echte Listen statt als eine Textzeile,
- Absätze und gemischte Prosa/Listen sauber getrennt,
- gemischte Prosa-/Code-Chunks behalten ihre Blockgrenzen,
- COBOL-Syntaxdiagramme werden als eigener `<pre class="code-block syntax-block">`
  gerendert; Zeilen und Token-Abstände bleiben getrennt,
- **inline** fett/kursiv/monospaced aus den PDF-Fonts,
- ein kompakter Metadatenkopf mit Heading-Pfad, Seitenbereich und Produkt/Version.

Rastergrafiken werden beim Ingest zusätzlich als `document_asset` extrahiert und im
Reader unter dem Chunk lazy als `<figure>` angezeigt (Seitenbereich des Chunks,
max. 50 MB pro Dokument). Vektordiagramme (Rahmen, Pfeile und Textcluster, nicht nur
COBOL-Syntax) werden im selben Ingest-Durchlauf erkannt und als 300-DPI-PNG unter
`pdf/diagram/page-<n>/<ordinal>.png` gespeichert. Der Reader zeigt sie inline unter
dem passenden Chunk als `<figure class="diagram-figure">` mit `loading="lazy"` und
Seiten-Caption; fehlt das Asset, bleibt die bisherige Textdarstellung. Caps: 4
Diagramme pro Seite, 4 MB pro Bild, 50 MB pro Dokument; Dedupe über SHA-256. Die
Erkennung ändert keinen Chunk-Text, Hash oder Vektor; für bestehende PDF-Dokumente
ist nach diesem Update einmalig `--kb.full-rescan=true` nötig. Original-Layout,
Vektoren und nicht extrahierbare Grafiken bleiben im vorhandenen PDF-Viewer
(`/document/{id}/pdf/view?page=N`).

### Quelltext-Viewer (AsciiDoc)

Bei textbasierten Quellen führt der Quelltext-Viewer zum Original; bei AsciiDoc zusätzlich
direkt zur zitierten Zeile:

- Suchtreffer: „Open ASCII source at line N“ →
  `/document/{id}/source?line=N#L<N>` (nur wenn `source_line_start` gesetzt ist).
- Leser: pro Chunk „Source Lx-Ly“, im Dokumentkopf „Open original ASCII source“.
- Direkt: `/document/108/source?line=120#L120`; `?highlight=L120-L140` hebt einen Bereich
  hervor. Jede Zeile hat einen eigenen `#L<n>`-Anker, auch ohne JavaScript.
- Rohdatei: `/document/108/source/raw` (`text/plain`).

Der Dokumentkopf öffnet den Viewer auch für andere textbasierte Originale (Markdown,
`text/plain`), dann ohne Zeilensprung. Der HTML-Viewer verarbeitet Dateien bis 16 MB; über
20.000 Zeilen wird gekürzt und auf die Rohdatei verwiesen. Beim Ingest werden lokale
`image::…[]`-Bilder aus Git-/Verzeichnisquellen in den BlobStore kopiert und über
`/document/{id}/asset?path=…` ausgeliefert. Diese Version liefert nur Rasterbilder (`png`,
`jpg/jpeg`, `gif`, `webp`) bis 10 MB; SVG und externe URLs bleiben außen vor.

Quellzeilen, Präsentation und Assets entstehen beim Parsen. Für bereits ingestierte
Dokumente ist deshalb einmalig `--kb.full-rescan=true` nötig; `rebuild-index` allein
reicht nicht. Alte Zeilen bleiben `NULL`, und die UI rendert sie über den gemeinsamen
`ChunkBodyRenderer` als Fallback.

## Clients verbinden

**OpenCode** (`opencode.json`):

```jsonc
{
  "mcp": {
    "kb": { "type": "remote", "url": "http://127.0.0.1:8080/mcp" }
  }
}
```

**Claude Desktop** (stdio-Fallback):

```jsonc
{
  "mcpServers": {
    "kb": {
      "command": "/usr/bin/java",
      "args": [
        "-jar", "/opt/kb/kb.jar",
        "--kb.mode=stdio",
        "--kb.mcp.transport=stdio",
        "--kb.home=/var/lib/kb"
      ]
    }
  }
}
```

`--kb.mode=connect` druckt beide Snippets mit aufgelöstem Host/Port/Token; es schreibt
keine Client-Konfiguration. Im stdio-Modus bleibt stdout ausschließlich JSON-RPC.

## MCP-Tools

| Tool | Zweck |
|---|---|
| `kb_search` | Suche mit `query`, `top_k`, `mode`, `product`, `lang`, `license_tag`, `version`, `offset`, `include_highlights` |
| `kb_get_document` | Dokument/Abschnitt vertiefen, Zitat exakt auflösen (`chunk_id` oder `lines`), Trunkierung und Folgesektion ausweisen |
| `kb_list_documents` | Korpus ohne Query browsen (`source`, `product`, `lang`, `status`, `limit`, `offset`); nur Metadaten, kein Text |
| `kb_list_sources` | Quellen, Produkte und deren Versionen entdecken |
| `kb_stats` | Dokumente, Chunks, Index, Embeddings, Quellen, Online-Metriken aus `query_log` |
| `kb_health` | READY/DEGRADED/DOWN mit Gründen und nächstem Schritt, inkl. Embedding-Konsistenz |
| `kb_ingest` | Admin-Ingestion, nur bei `kb.admin.enabled=true` im `serve`-Modus |
| `kb_ingest_status` | Admin, read-only: Status/Timings/Zähler eines Ingestion-Laufs |

Jeder Treffer enthält eine Zitation `[doc_id:Lx-Ly]`, die Chunk-ID (`id`) und bei PDFs
`pages` (`from`/`to` oder `null`). Lookup-Queries mit aktivem Tabellen-Zweig tragen
zusätzlich `table_rank` (1-basiert); außerhalb des Zweigs fehlt der Key. `score_raw`
enthält den Tabellen-RRF-Beitrag, `candidate_matches` ist dann die Union inkl.
Tabellen-Zweig. Der Client soll jede Behauptung damit belegen.
`chunk_id` ist der exakte Anker; `lines` ist best effort über Re-Ingests. `kb_get_document`
markiert eine nicht exakte Auflösung mit `line_range_alignment: "overlap"`,
`unaligned_range: true`, `resolved_citation` und `line_range_warning` und liefert
`doc_rev`, `content_hash`, `chunk_hash`, `index_generation` sowie `indexed_at`.

`kb_stats` meldet zusätzlich `chunks_by_kind`, `zero_hit_rate`, `answerable_rate`, `latency_p50_ms` und
`latency_p95_ms` aus `query_log`, global und pro Produkt in `query_metrics_by_product`.
`kb_stats` und `kb_health` werden intern gecacht: der erste Aufruf berechnet,
weitere Aufrufe lesen den Cache. Index-/Korpus-Änderungen und TTLs
(`kb.cache.stats-ttl-seconds`/`health-ttl-seconds`) aktualisieren ihn im
Hintergrund; es gibt keinen `refresh`-Parameter. Antworten nennen
`cache_age_ms`, `cache_stale` und `cached_at`.
Zusätzlich: `search_p50/p95_ms` (Alias), Stage-Perzentile (`embedding_*`, `lucene_*`,
`passage_rerank_*`, `cross_encoder_*`, `answerability_*`, `resolve_*`),
`mcp_search_tool_p50/p95_ms`, `mcp_http_post_p50/p95_ms`,
`stats_refresh_p50/p95_ms` und `*_sample_count`. `latency_*` bleibt der
Search-Core und ist eine gemischte Population über die letzten 20 000 Zeilen.
(`unscoped` steht für Zeilen mit NULL-Produkt). `zero_hit_rate` teilt durch alle Queries,
`answerable_rate` nur durch Zeilen mit Urteil; ohne Nenner ist der Wert `null`, nicht 0.

**Pagination:** `kb_search` liefert `total_matches`, `returned`, `offset` und `next_offset`.
Solange `next_offset` nicht `null` ist, gibt es weitere Treffer; dieselbe Query mit
`offset=<next_offset>` liefert die nächste Seite (maximal 200 Treffer tief, `top_k` bleibt
1–20). `truncated` bedeutet „es gibt mehr Treffer als diese Seite“, nicht „Query war
schlecht“.

**Korpus browsen:** `kb_list_documents` listet Dokumente ohne Suchquery, sortiert nach
Titel. Alle Filter sind optional: `source` (Name aus `kb_list_sources`), `product`
(`db2` umfasst `db2-luw` und `db2-zos`), `lang` und `status` (Default `ACTIVE`, `ALL`
listet jeden Status). `limit` ist 1–50, `offset` 0–5000; solange `truncated` gilt, führt
`offset=next_offset` zur nächsten Seite. Die Antwort enthält nur Metadaten
(`doc_id`, `title`, `uri`, `product`, `version`, `lang`, `status`, `chunks`, `source`);
den Text liefert `kb_get_document(doc_id=...)`.

**Zitat auflösen:** `kb_get_document` mit `chunk_id=<id aus dem Treffer>` (oder
`lines=L10889-L10896`) liefert den zitierten Chunk, auch wenn er weit hinter dem
Standard-Budget liegt, plus standardmäßig die benachbarten Chunks (solange das
Token-Budget reicht); `include_neighbors=false` liefert den nackten Chunk, ein
`section_ordinal`-Read bleibt ohne Nachbarn. Die Antwort enthält immer `truncated`,
`next_section_ordinal` bzw. `next_chunk_id`, `returned_chunks` und `total_chunks`; ein
`next_section_ordinal` ist die Folgeanfrage für den Rest des Dokuments.
`include_highlights=false` spart `highlight_spans` im Payload.
Details: [SEARCH.md](SEARCH.md), [PLAN.md §8](../PLAN.md#8-mcp-server).

## Modi

| Modus | Aufruf | Verhalten |
|---|---|---|
| `serve` | `java -jar kb.jar` | MCP + HTTP; Scheduler opt-in (`kb.ingest.schedule.cron`); Admin standardmäßig aus |
| `batch` | `--kb.mode=batch --kb.source=<name>` | ein Ingestion-Lauf, Digest am Ende |
| `rebuild-index` | `--kb.mode=rebuild-index` | Lucene aus Derby neu bauen, atomarer Swap |
| `backup` | `--kb.mode=backup --kb.backup-dir=/backup/kb` | DB-Backup (Derby oder H2); Daemon gestoppt |
| `export` | `--kb.mode=export [--kb.export-file=<zip>]` | portables ZIP-Bundle für den Admin-Import |
| `apply-import` | `--kb.mode=apply-import` | pending Bundle offline anwenden; Entrypoint-Aufruf |
| `eval` | `--kb.mode=eval [--kb.eval.file=<yaml>]` | Golden-Set gegen Live-Index messen |
| `stdio` | `--kb.mode=stdio --kb.mcp.transport=stdio` | MCP über stdin/stdout |
| `status` | `--kb.mode=status` | Status/Details; Exit 0/1/2 |
| `doctor` | `--kb.mode=doctor [--kb.retention.*]` | Status, Diagnosehinweise und Retention-Bericht; read-only per Default |
| `retry-failed` | `--kb.mode=retry-failed [--kb.source=<name>]` | `FAILED` → `PENDING` |
| `preflight` | `--kb.mode=preflight --kb.source=<name> [--kb.limit=5]` | read-only Discovery/Fetch/Parse/Chunk |
| `preview` | `--kb.mode=preview --kb.source=<name> [--kb.preview-chunks=3]` | Preflight plus Chunk-Vorschau |
| `load-test` | `--kb.mode=load-test [--kb.load.clients=8] [--kb.load.queries=40]` | read-only Kapazitätsmessung des Suchkerns, schreibt `$KB_HOME/eval/load-test.md` |
| `duplicate-report` | `--kb.mode=duplicate-report` | ACTIVE-Dokumente nach Titel gruppieren, `${kb.home}/eval/duplicate-report.md` schreiben; read-only |
| `init` | `--kb.mode=init [--kb.home=<dir>]` | Layout, YAML, Demo-Korpus |
| `connect` | `--kb.mode=connect` | Client-Snippets drucken |
| `probe` | `--kb.mode=probe` | Health per HTTP prüfen |

**Ein-JVM-Regel:** `serve` und die meisten Nicht-Web-Modi dürfen nicht gleichzeitig auf
dasselbe Datenbankverzeichnis zugreifen. Mit Derby scheitert ein zweiter Prozess mit
`XSDB6`. H2 mit `AUTO_SERVER=TRUE` erlaubt zwar mehrere DB-Prozesse, aber Lucene hat
weiterhin nur einen `IndexWriter`; der Instanz-Lock bleibt. Ausnahmen: `init`, `connect`
und `probe` laufen vor Spring; `probe` funktioniert auch bei laufendem `serve`.

### Automatische Ingestion (opt-in)

`serve` kann Ingestion selbst zeitlich steuern. Der Scheduler ist standardmäßig aus und
wird nur aktiv, wenn ein Cron gesetzt ist:

```yaml
kb:
  ingest:
    schedule:
      cron: "0 0 3 * * *"          # leer = aus
      zone: "UTC"
      max-runtime-minutes: 120
```

Der Lauf nutzt denselben guarded Pfad wie `kb_ingest` (ein Job gleichzeitig), setzt nie
`full-rescan=true`, bricht nach `max-runtime-minutes` ab und protokolliert
`last_ingest_started_at`/`finished_at`/`status`/`error`/`next_run` in `status`,
`kb_health` und `/status`. Voraussetzung ist `kb.admin.enabled=true`; sonst wird der Lauf
als `SKIPPED` mit Begründung verbucht.

## Retention und Garbage Collection

> **Stand 2026-11-08:** Die `--kb.retention.*`-Flags sind in diesem Build
> **nicht implementiert**. `doctor` meldet derzeit keine Raw-GC/Query-Log-
> Retention, und die folgenden Befehle sind Zielbild, nicht aktuelles
> Verhalten. Nur `metric_snapshot` hat eine Retention. Siehe
> [SEARCH.md](SEARCH.md#online-metriken).

`--kb.mode=doctor` meldet zusätzlich, wie viel Platz `$KB_HOME/raw` belegt und wie alt die
ältesten `query_log`-Zeilen sind. Beide Löschpfade sind standardmäßig **Dry-Run**;
`doctor` bleibt damit read-only, solange kein Flag explizit auf `false` gesetzt wird.

| Flag | Default | Bedeutung |
|---|---|---|
| `--kb.retention.raw-dry-run` | `true` | `false` löscht unreferenzierte Raw-Blobs wirklich |
| `--kb.retention.raw-grace-hours` | `24` | jüngere Blobs sind nie Löschkandidaten; `0` deaktiviert die Schonfrist |
| `--kb.retention.query-log-dry-run` | `true` | `false` löscht alte `query_log`-Zeilen wirklich |
| `--kb.retention.query-log-days` | `180` | Aufbewahrungsfenster; `0` deaktiviert die Query-Log-Retention |

Der Raw-GC vergleicht `document.raw_path` **aller** Status (auch `DELETED`/`DISABLED`) und
`document_asset.blob_path` mit den Dateien unter `raw/`. Er löscht nur reguläre Dateien,
folgt keinen Symlinks und verweigert das Löschen, wenn die Dokumenttabelle leer ist. Der
Bericht nennt `scanned`, `referenced`, `orphaned`, `grace_skipped`, `deleted` (jeweils
Dateien und Bytes) sowie fehlende Referenzen.

```bash
# Bericht, nichts löschen (Default)
java -jar target/kb.jar --kb.home=./data --kb.mode=doctor

# Raw-GC anwenden, Query-Log weiterhin nur melden
java -jar target/kb.jar --kb.home=./data --kb.mode=doctor \
  --kb.retention.raw-dry-run=false

# Beides anwenden, 90 Tage Query-Historie behalten
java -jar target/kb.jar --kb.home=./data --kb.mode=doctor \
  --kb.retention.raw-dry-run=false --kb.retention.query-log-dry-run=false \
  --kb.retention.query-log-days=90
```

Die Query-Log-Retention löscht ganze Zeilen und schreibt keinen Ersatzverlauf. `kb_stats`
und die Online-Perzentile beschreiben danach nur noch das aufbewahrte Fenster.

## Konfiguration

Maßgeblich ist [`src/main/resources/application.yml`](../src/main/resources/application.yml).
Die wichtigsten Werte:

| Eigenschaft | Default | Bedeutung |
|---|---|---|
| `kb.home` | `./data` | Datenverzeichnis |
| `kb.db.url` | `jdbc:derby:${kb.home}/derby/kb;create=true` | DB-URL; H2 optional über `KB_DB_URL`/`--kb.db.url`, Treiber aus URL |
| `kb.mcp.host` / `port` | `127.0.0.1` / `8080` | MCP/HTTP-Bindung |
| `kb.mcp.token` | leer | optionaler Bearer-Token für `/mcp` |
| `kb.admin.enabled` | `false` | aktiviert `/admin`, Admin-Jobs und `kb_ingest` |
| `kb.admin.user` | `admin` | Admin-Login |
| `kb.admin.password` / `password-hash` | leer | Passwort oder BCrypt-Hash; bei aktiviertem Admin erforderlich |
| `KB_SESSION_TIMEOUT` | `60m` | Session-Timeout der Admin-Session |
| `kb.embedding.enabled` | `true` | Vektorsuche; ohne Modelldateien automatisch aus |
| `kb.embedding.model` | `multilingual-e5-base` | Cache-Key und Modellname |
| `kb.embedding.dim` | `768` | muss zur ONNX-Ausgabe passen |
| `kb.embedding.threads` / `batch-size` | `0` (AUTO) / `8` | ONNX-Threads: `0` = `min(2, max(1, CPUs/2))`, explizite `1`/`2` gelten, höhere Werte werden auf 2 geklemmt (Warnung). Batch effektiv ≤ 8 |
| `kb.rerank.threads` / `batch-size` | `0` (AUTO) / `5` | gleiche AUTO-Regel wie `kb.embedding.threads`; effektiv hart auf ≤ 2 / ≤ 8 begrenzt |
| `kb.search.mmr-lambda` | `0.9` | MMR-Diversität; `1.0` = reine Fusion |
| `kb.search.heading-vector-boost` | `14.0` | IBM-only Heading-Rerank; `0` = aus |
| `kb.search.table-branch-enabled` | `true` | struktureller Tabellen-Zweig für Lookup-Queries; `table-boost>0` deaktiviert ihn beim Start |
| `kb.search.table-branch-top-k` | `10` | Breite des Tabellen-Zweigs |
| `kb.search.table-branch-weight` | `-1` | `-1` = Produkt-BM25-Gewicht, `0` = Tabellenmodus aus |
| `kb.search.table-branch-weight-unscoped` | `1.0` | Gewicht ohne Produktfilter |
| `kb.search.table-intent-max-doc-freq-ratio` | `0.002` | Rarity-Schwelle für zellförmige Tokens; Untergrenze 10 Chunks |
| `kb.index.heading-vector-encoding` | `float16` | gespeicherte Encoding des Heading-Vektors im Lucene-Index; `float16` halbiert das Feld (768·2 statt 768·4 Bytes) und braucht `--kb.mode=rebuild-index`; Derby bleibt float32, der Reader erkennt die Breite pro Dokument. Auf dem 35.803-Chunk-Korpus waren alle fünf Eval-Sets ranggleich; der kompakte Index sank von 214 MB auf 175 MB. `float32` bleibt als Opt-out |
| `kb.ingest.drop-boilerplate` | `true` | IBM-TOC/Notices/Trademarks/Index/Preface/About this book/Bibliography vor dem Chunking verwerfen |
| `kb.ingest.pdf-layout` | `true` | PDF-Blöcke aus Font-/Positionsdaten; Multi-Heading-Split füllt leere Abschnitte. `false` ist der Rollback (IBM 160 0,994/0,870 mit `true`) |
| `kb.rerank.enabled` | `true` | Cross-Encoder; `kb.rerank.products` begrenzt ihn (Default `spring-batch`) |
| `kb.preflight.limit` | `5` | Kandidaten pro Quelle in `preflight`/`preview` |
| `kb.progress.port` | `0` | optionaler read-only Fortschritts-Server für `batch`/`rebuild-index`; `0` = aus |
| `kb.progress.bind` | `127.0.0.1` | Bind-Adresse des Fortschritts-Servers |
| `kb.eval.mode` | `keyword` | Eval-Modus (`keyword`, `hybrid`, `vector`) |

Vollständige Referenz: [PLAN.md §9](../PLAN.md#9-konfiguration), [SEARCH.md](SEARCH.md).

## Troubleshooting

| Symptom | Ursache / Lösung |
|---|---|
| `XSDB6: Another instance of Derby ...` | Ein `serve`-Prozess läuft. Daemon stoppen oder anderen `kb.home` verwenden. |
| **H2-Datei gesperrt / zweiter Schreiber** | Lucene und Instanz-Lock erlauben nur einen `serve` pro Home, auch mit `AUTO_SERVER=TRUE`. Zweiten Prozess stoppen. |
| **H2-Treiberfehler / leere DB** | `KB_DB_URL` prüfen; H2 braucht ein frisches `KB_HOME`, keine Derby-Datenmigration. |
| **0 Treffer, Index leer** | `kb status`/`kb_health` prüfen; Quellen ingestieren; `--kb.mode=batch`. |
| **Hybrid liefert nur Keyword** | Embedding-Modell fehlt/deaktiviert; `scripts/download-model.sh`, `--kb.mode=rebuild-index`, `kb_stats.embedding_available` prüfen. |
| **DEGRADED / `index_lag`** | `--kb.mode=rebuild-index`; danach `status`. |
| **Treffer ohne `pages`** | Chunk ohne Seitenmetadaten (z. B. HTML) oder Lucene-Index vor Schema v2: `--kb.mode=rebuild-index`; `count(page_from)` in Derby prüfen. |
| **stdio-Client hängt** | Beide Flags nötig: `--kb.mode=stdio --kb.mcp.transport=stdio`; stdout muss JSON-RPC-rein sein. |
| **Port belegt** | `--kb.mcp.port=<frei>` oder Prozess auf 8080 beenden. |
| **Spring-MRR niedriger als früher** | Bewusster e5-base-Tradeoff (0,903 statt 0,933); Rollback auf e5-small in [PLAN.md Anhang F](../PLAN.md). |
| **Quelle unbekannt** | `--kb.mode=preflight --kb.source=<name>` prüfen; Name muss in `kb.sources[]` oder Derby existieren. |

Weitere Betriebsdiagnose: [OPERATIONS.md](OPERATIONS.md).

## FAQ

**Brauche ich das Embedding-Modell?**
Nein. Ohne Modell läuft `keyword` (BM25) stabil. `hybrid` und `vector` fallen sichtbar auf
`keyword` zurück. `deep` braucht zusätzlich das Rerank-Modell; fehlt es, läuft die Anfrage
als `hybrid` weiter (`requested_mode=deep`, `mode=hybrid`, `passage_reranked=false`).

**Kann ich mehrere Quellen gleichzeitig ingestieren?**
Ja, ohne `--kb.source` werden alle aktivierten Quellen verarbeitet. Der Digest summiert die
Zahlen.

**Woher kommen die Zitate?**
Aus `doc_id`, Chunk-ID und Zeilenbereich des Chunks. `kb_get_document` und
`/document/{docId}?chunk=<chunkId>#chunk-<chunkId>` lösen sie exakt auf; der Ziel-Chunk
wird markiert. `?lines=` bleibt als Fallback kompatibel. Bei PDFs liefert `kb_search`
zusätzlich `pages` (`from`/`to`); `/document/{docId}/pdf/view?page=N` öffnet die
physische Originalseite im seitenweisen Viewer mit erhaltener Struktur und Grafik;
das vollständige PDF bleibt unter `/document/{docId}/pdf`. Eine bestehende Datenbank wird
beim Start automatisch auf die aktuelle Schema-Version migriert; fehlende Seitenbereiche
werden dabei aus `section` zurückgefüllt.

**Kann ich die Suche ohne Server testen?**
Ja: `--kb.mode=eval` gegen ein Golden-Set, `--kb.mode=preflight`/`preview` für Quellen.

**Warum ist der Cross-Encoder nur für Spring Batch an?**
Auf dem IBM-160er-Set blieb er unter 0,705 MRR bzw. über dem p95-Budget. Für Spring
Batch hebt er MRR 0,854 → 0,941 bei p95 284 ms; deshalb ist er dort standardmäßig auf
dem Top-N aktiv (`kb.rerank.products=spring-batch`). Details:
[SEARCH.md](SEARCH.md#cross-encoder-option-b).

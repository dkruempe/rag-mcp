# kb — lokale Wissensbibliothek (RAG)

Umsetzung zu [PLAN.md](PLAN.md): Spring Batch-Ingestion, Apache Derby als System of Record,
Apache Lucene als abgeleiteter Suchindex und ein MCP-Server für OpenCode/Claude/IDE-Clients.
Ein JVM-Prozess, lokal, ohne externe Dienste.

## Status

Der durchgängige vertikale Pfad steht:

- **Persistenz:** Derby-Schema, idempotenter Schema-Bootstrap, Spring-Batch-JobRepository.
- **Ingestion:** Dateisystem-Connectoren für HTML und PDF, Git-Repository-Connector für
  öffentliche Repos (GitHub/GitLab, AsciiDoc/Markdown/HTML/PDF), Confluence
  Data Center/Server (REST v1, inkrementell per CQL) sowie IBM-Docs-Sitemaps und
  IBM-PDF-Handbücher (Db2, CICS, z/OS, COBOL), Normalisierung,
  struktur-bewusster Chunker, content-addressed Raw-Blobs, Hash-basierte Idempotenz,
  Löschungserkennung.
- **Suche:** Lucene-10 mit BM25 (Identifier-Boost `SQLCODE -803`, `DFHENTER`, `EXEC CICS …`),
  Produkt-/Sprachfilter, max. 2 Chunks pro Dokument (produktbezogen 4 für IBM-PDFs),
  Snippets ohne HTML-Tags. Produktanker für COBOL-Statements, Db2 SQL/Command Reference und
  z/OS-Facilities. Hybride Vektorsuche (`multilingual-e5-base`, 768 dim, ONNX) per RRF;
  deutsche Fachbegriffe werden per `term_alias` expandiert. Optionaler Cross-Encoder-Rerank
  ist vorhanden, aber standardmäßig **deaktiviert** (gemessen negativ, §7.5/Anhang F).
- **MCP:** `kb_search`, `kb_get_document`, `kb_list_sources`, `kb_stats`, `kb_health` über
  Streamable HTTP oder stdio. Jeder Treffer hat eine prüfbare Zitation `[doc_id:Lx-Ly]`.
- **Evaluation:** Golden-Fragenset (`src/test/resources/eval/questions.yaml`), Eval-Modus mit
  `Recall@K`, `MRR@K`, Latenz und Zitations-Auflösbarkeit, Markdown-/JSON-Report.
- **Betrieb:** Modi `serve`, `batch`, `rebuild-index`, `backup`, `eval`, `stdio`, `status`,
  `doctor`, `retry-failed`, `init`, `connect`, `probe`, `preflight`, `preview`; Health-Endpoint mit ehrlichem
  `DEGRADED` bei Index-Drift; read-only Statusseite unter `/` und `/status`;
  Lucene-Rebuild aus Derby mit atomarem Verzeichnis-Swap.

Noch nicht umgesetzt (nächste Phasen, siehe PLAN.md): Admin-Tool `kb_ingest`.

## Voraussetzungen

- JDK 21
- Maven 3.9+
- Optional für Vektorsuche: ~266 MB Modell (`scripts/download-model.sh`)

## Onboarding in fünf Minuten

```bash
mvn package

# 1) Layout, Kommentar-YAML und Demo-Korpus anlegen (idempotent, überschreibt nichts)
java -jar target/kb.jar --kb.mode=init --kb.home=/tmp/kb-demo

# 2) Demo-Korpus einlesen (die Ausgabe von init nennt den exakten Befehl)
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-demo/application.yml \
  --kb.home=/tmp/kb-demo --kb.mode=batch

# 3) Server starten, dann Client-Snippets und Health prüfen
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-demo/application.yml \
  --kb.home=/tmp/kb-demo
java -jar target/kb.jar --kb.mode=connect --kb.home=/tmp/kb-demo
java -jar target/kb.jar --kb.mode=probe
```

`init` legt `derby/`, `lucene/`, `raw/`, `logs/`, `backup/`, `models/`, drei
Demo-HTML-Seiten unter `demo-docs/` und eine kommentierte `application.yml` an. Die
YAML enthält bereits die Quelle `demo` (`HTML_DIR`). `connect` druckt nur die
OpenCode- und Claude-Desktop-Snippets; es schreibt keine Client-Konfiguration.
`probe` ruft `GET /actuator/health` ab, braucht keinen MCP-Handshake und funktioniert
auch, während `serve` läuft.

Die read-only Oberfläche liegt unter `http://127.0.0.1:8080/`: `/status` (auch `/`)
zeigt denselben `RuntimeStatusService`-Zustand wie `status`/`doctor`/`kb_health` plus die
Zähler aus `StatsService`; `/dashboard` ergänzt Quellen und die letzten
`ingestJob`-Ausführungen; `/search` nutzt denselben `SearchService` wie `kb_search` und
gruppiert Treffer je Dokument; `/document/{docId}` zeigt Outline, Abschnitte und stabile
Zeilenanker `#Lx-Ly`, inklusive Deep-Links aus der Suche. Alles ohne JavaScript, ohne
externe Assets und ohne schreibende Endpunkte.

## Schnellstart

```bash
mvn package

# 1) Quelle in einer externen Konfiguration registrieren
mkdir -p /tmp/kb-docs
cp -r meine-handbuecher/* /tmp/kb-docs/

cat > /tmp/kb-local.yml <<'YAML'
kb:
  sources:
    - kind: HTML_DIR          # HTML_DIR | PDF_DIR
      name: interne-handbuecher
      baseUri: /tmp/kb-docs
      licenseTag: COMPANY_INTERNAL
      configJson: '{"product":"internal","lang":"de","recursive":true}'
YAML

# 2) Ingestion (Daemon aus, Prozess endet danach)
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-local.yml \
  --kb.mode=batch --kb.source=interne-handbuecher

# 3) MCP-Server starten
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-local.yml
```

MCP-Endpunkt: `http://127.0.0.1:8080/mcp`.

### Öffentliche Git-Repositories

Beliebige öffentliche Repos (HTTPS) lassen sich als `GIT_REPO` registrieren. Der Connector
klont nach `data/repos/`, aktualisiert per `fetch`/`reset`/`clean` und liest `.adoc`,
`.asciidoc`, `.md`, `.html` und `.pdf`.

```bash
# Spring-Boot-Referenzdokumentation (AsciiDoc) als Beispiel
java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=batch --kb.source=spring-boot-docs

java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml
```

Wichtige Felder in `configJson`:

| Feld | Default | Bedeutung |
|---|---|---|
| `ref` | `main` | Branch oder Tag |
| `subdir` | `""` | Unterverzeichnis im Repo |
| `includeGlob` | `*` | Glob gegen Dateiname; mit `/` gegen Repo-Pfad |
| `excludeGlob` | `""` | Ausschluss-Glob |
| `shallow` | `true` | Shallow Clone/Fetch (schneller) |
| `update` | `true` | `false` = vorhandenen Checkout offline nutzen |

Der Checkout liegt unter `data/repos/<kind>-<name>`. Bei `update=true` werden neue Commits
übernommen, Löschungen im Repo als `DELETED` erkannt. `partials`, `examples`, `attachments`,
`assets`, `.git`, `node_modules`, `build`, `target` werden standardmäßig übersprungen.

Hinweis: Antora-Includes (`include-code::`, `partial$...`) werden nicht aufgelöst. Die
Seitentexte selbst werden vollständig indexiert; eingebundene Code-Snippets fehlen. Für
präzise Code-Fragen später einen Include-Resolver oder Asciidoctor ergänzen.

### Confluence (Data Center / Server)

Der Connector nutzt die REST-API v1, die auch auf selbst gehosteten Instanzen verfügbar
ist. `baseUri` ist die Basis inklusive Context-Path, z. B.
`https://confluence.example.com/confluence`.

```yaml
kb:
  sources:
    - kind: CONFLUENCE
      name: eng-handbuch
      baseUri: https://confluence.example.com/confluence
      licenseTag: COMPANY_INTERNAL
      configJson: >-
        {"spaceKey":"ENG","product":"internal","version":"2026","lang":"de",
         "auth":"bearer","tokenEnv":"CONFLUENCE_TOKEN","incremental":true}
```

```bash
export CONFLUENCE_TOKEN='...'      # PAT (Bearer) oder API-Token/Passwort
java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/confluence.yml \
  --kb.mode=batch --kb.source=eng-handbuch
```

| Feld | Default | Bedeutung |
|---|---|---|
| `spaceKey` | – | Space-Key, z. B. `ENG` (Pflicht) |
| `auth` | `bearer` | `bearer` (PAT), `basic` oder `none` (öffentlich, anonym) |
| `username` | – | Nur bei `basic`; sonst `CONFLUENCE_USER` |
| `tokenEnv` | `CONFLUENCE_TOKEN` | Name der Env-Variable/Systemproperty mit dem Token |
| `incremental` | `true` | CQL `lastmodified` statt Vollscan |
| `cql` | – | Zusätzlicher CQL-Filter, wird mit `AND (...)` angehängt |
| `pageSize` | `100` | API-Seitengröße (max. 1000) |

Verhalten:

- **Inkrementell:** CQL `space = "ENG" AND type = page AND lastmodified >= "…"` mit einem
  Tag Überlappung; der Content-Hash entscheidet, ob wirklich neu indiziert wird.
- **Löschungen:** Jeder Lauf macht zusätzlich einen leichten ID-Sweep über alle Seiten.
  Fehlende IDs werden `DELETED`; unveränderte Seiten bleiben unberührt.
- **Vollscan:** `"incremental":false` oder erster Lauf (`last_sync_at` leer).
- **Auth:** `bearer` sendet den PAT, `basic` sendet `username:token` Base64. Tokens werden
  nur aus Env/Systemproperty gelesen, nie in Derby oder Logs geschrieben.
- **Retry:** 429 und 5xx mit `Retry-After`/Backoff, maximal drei Versuche.
- **Storage-Format:** Code-Makros werden zu `<pre>`, Info-/Panel-Makros zu Prosa, Seitenlinks
  zu Text; Tabellen und Überschriften bleiben erhalten.

Vollscan per Config erzwingen:

```bash
java -jar target/kb.jar --kb.mode=batch --kb.source=eng-handbuch --kb.full-rescan=true
```

`--kb.full-rescan` erzwingt Neu-Parsing/Chunking der gefundenen Seiten; für einen echten
kompletten API-Scan zusätzlich `"incremental":false` setzen.

#### Öffentliche Testinstanz

Zum Ausprobieren ohne eigenen Zugang: das Apache-CWiki ist ein öffentliches
Confluence Data Center mit anonymer REST-API. Der Space `HTTPD` hat ~206 Seiten.

```bash
java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/confluence-public.yml \
  --kb.home=/tmp/kb-httpd --kb.mode=batch --kb.source=apache-httpd
```

Danach `--kb.mode=serve` starten und `kb_search` mit z. B. `mod_rewrite` oder
`SSL certificate` testen. `auth: none` funktioniert nur bei Instanzen, die anonymes
Lesen erlauben. Kein Crawl: der Connector liest die Seiten über die API, gedrosselt
durch den Batch-Commit-Intervall.

### IBM-Dokumentation (Db2, CICS, z/OS, COBOL)

Zwei Wege:

1. **PDF-Handbücher (empfohlen, stabil):** öffentliche IBM-PDFs herunterladen und als
   `PDF_DIR` registrieren. Der Downloader legt sie unter `data/ibm/<produkt>/` ab.
2. **IBM Docs Sitemap (`IBM_DOCS`):** offizielle `sitemap.xml` je Produkt, inkrementell
   über `lastmod`. IBM drosselt/blocket nach Bursts; Default ist 1 Request/s. Für
   Bulk-Import ist der PDF-Weg oder IBM Documentation Offline besser.

```bash
scripts/download-ibm-manuals.sh all      # oder db2, cobol, cics, zos

KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch
```

Enthalten: Db2 11.5 (SQL Reference, Commands, Config, Performance, Security, …),
Enterprise COBOL 6.4 (Programming Guide, Language Reference), CICS TS 5.6
(Application Programming, Resource Reference, Configuring, Intercommunication,
Security, Performance) plus Redbooks, z/OS 3.1 (Program Management) plus Redbooks.
IBM-Texte sind urheberrechtlich geschützt: `licenseTag: IBM_COPYRIGHT`, nur intern,
keine Weitergabe.

#### Live-Import per Sitemap

```yaml
- kind: IBM_DOCS
  name: ibm-db2
  baseUri: https://www.ibm.com/docs/en/db2/11.5.x
  licenseTag: IBM_COPYRIGHT
  configJson: >-
    {"sitemap":"https://www.ibm.com/docs/en/SSEPGG_11.5.0/0/sitemap.xml",
     "product":"db2","version":"11.5","lang":"en",
     "maxPages":0,"requestDelayMs":1000,"incremental":true,
     "userAgent":"kb-ingest/1.0 (local knowledge base; contact: ops@example.org)"}
```

| Produkt | Sitemap |
|---|---|
| Db2 11.5 | `.../SSEPGG_11.5.0/0/sitemap.xml` (13.104 Seiten) |
| COBOL 6.4 | `.../SS6SG3_6.4.0/0/sitemap.xml` (2.358 Seiten) |
| z/OS 3.1 | `.../SSLTBW_3.1.0/{0..9}/sitemap.xml` (sehr groß) |

`maxPages` begrenzt nur den Fetch, nicht den ID-Sweep — für Tests und inkrementelle
Läufe. Ohne `contact:` in der User-Agent antwortet IBM mit 403. CICS hat aktuell keine
eigene Sitemap; dafür die PDFs/Redbooks nutzen.

#### Evaluation

`src/test/resources/eval/questions-ibm.yaml` enthält 160 produktübergreifende Fragen.
Mit dem vollständigen Satz (23 PDFs, 30.382 IBM-Chunks, 31.249 Chunks inkl.
Spring Boot):

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid
```

Ergebnis (Produktfilter, Hybrid, Section-Matching, 160 Fragen, e5-base + Produktanker,
2026-10-25): Recall@10 **0,825**, MRR@10 **0,705**, p50 62 ms, p95 130 ms warm
(Warmup 5,7 s separat). Unter der strikten Substring-Prüfung sind es 0,800/0,689; der
Eval-Report weist beide Zahlen aus (`Recall@10`/`MRR@10` und die `strict substring`-Zeilen).
Das frühere 10-Fragen-Dev-Set erreichte 1,000/1,000; es ist als Smoke-Set zu klein.
Kategorien im 160er-Set (Recall/MRR): identifier 0,938/0,822, en-natural 0,793/0,662,
de-paraphrase 0,733/0,637 (vorher 0,333; die Glossar-Expansion deckt die deutschen Fragen ab).
Citation resolvable 100 %, erwartete Begriffe gefunden 100 %.
Spring-Boot-Set (30 Fragen, Produktfilter, Hybrid): Recall@10 1,000, MRR@10 0,903; p95 133 ms.
Der Spring-MRR lag mit e5-small bei 0,933; der Rückgang auf 0,903 ist ein bewusster,
dokumentierter Tradeoff des e5-base-Upgrades (Anhang F in [PLAN.md](PLAN.md)), keine
versteckte Regression.
PDF-Abschnitte kommen aus der PDF-Outline; nur ohne brauchbare Outline bleibt `Page N`.
Die Zitation bleibt `[doc_id:Lx-Ly]`. Der Eval-Lauf wärmt das ONNX-Modell vor und
weist die Warmup-Zeit separat aus. `--kb.eval.diagnostics=true` schreibt zusätzlich
`eval-diagnostics.md` mit allen Top-K-Treffern je Frage. Der Serve-Prozess lädt Modell und Tokenizer
**blockierend** beim Start (`kb.embedding.warmup`, Default `true`), bevor der Webserver
Requests annimmt: Der Start dauert dadurch ~5 s länger, die erste Hybrid-Query ist aber
sofort warm und zahlt keine Modelllast. Die Warmup-Zeit zählt nicht in den warmen p95.
Mit `--kb.embedding.warmup=false` startet der Prozess schneller; der erste Hybrid-Call
wartet dann ~5 s auf das Modell.

Für PDF-lastige Produkte ist BM25 stärker als Vektoren. Deshalb gibt es
produktspezifische RRF-Gewichte:

```yaml
kb:
  search:
    rrf-bm25-weight: 1.0          # Default (HTML/AsciiDoc)
    rrf-bm25-weights:
      db2: 5.0
      cics: 5.0
      cobol: 5.0
      zos: 5.0
```

MCP-Aufrufe sollten bei bekanntem Produkt `product` setzen (`db2`, `cics`, `cobol`,
`zos`, `spring-boot`), damit Filter und Gewicht greifen.

Zusätzlich rerankt die Hybrid-Suche IBM-Kandidaten über die semantische Nähe von Frage und
Abschnitts-Heading; die Diversität steuert MMR:

```yaml
kb:
  search:
    heading-vector-boost: 3.0     # nur db2/cics/cobol/zos; 0 = aus
    mmr-lambda: 0.9               # 1.0 = reine Fusions-Reihenfolge
```

Der Heading-Vektor wird beim Indexieren aus dem vollen `heading_path` berechnet und im
Embedding-Cache (`model` mit Suffix `#heading`) abgelegt; in Lucene liegt er als binäres
`StoredField`. Die Ähnlichkeit wird **pro Dokument** normalisiert, damit der Manualtitel
die dokumentübergreifende Ordnung nicht verschiebt. Nach dem Upgrade ist einmal
`--kb.mode=rebuild-index` nötig; ein alter Index ohne Heading-Vektoren fällt automatisch
auf die Zwei-Wege-Fusion zurück.

Dazu kommen produktbezogene Abschnittsanker in `LuceneQueryFactory` (reine Query-Boosts,
kein zusätzlicher Index): COBOL-Statement-Namen (`INITIALIZE`, `EVALUATE`, `UNSTRING`,
`CALL`, …) boosten `<verb> statement`-Headings und `title:"language reference"`;
Db2-Statements (`lock table`, `merge`, `truncate`, `grant`, …) boosten die SQL Reference,
Db2-CLP-Kommandos (`restore database`, `rollforward`, `reorg`, …) die Command Reference;
z/OS-Facility-Begriffe (`automount facility`, `link pack area`, `racf`, …) boosten die
passenden Heading-Phrasen.

Messung IBM 160 (Hybrid, Top-10): Recall **0,825** / MRR **0,705** (strikt 0,800/0,689),
p95 130 ms. Die Heading-Vektor-Runde allein erreichte 0,819/0,668; e5-base und die
Produktanker heben den MRR auf 0,705 (§7.5 sowie Anhang E/F in [PLAN.md](PLAN.md)).

### Vektorsuche (optional)

Hybride Suche ist additiv: ohne Modell läuft alles wie bisher über BM25. Mit Modell kommen
`multilingual-e5-base` (768 dim, int8-ONNX, ~266 MB) und eine HNSW-Vektorsuche in Lucene
dazu. Die Query wird mit `query: `, Passagen mit `passage: ` präfixiert; Vektoren werden
mean-gepoolt und L2-normalisiert.

```bash
# 1) Modell nach data/models/ laden (~266 MB: multilingual-e5-base)
scripts/download-model.sh

# 2) Index neu bauen: berechnet fehlende Embeddings, schreibt Vektoren, atomarer Swap
#    Nach dem Wechsel von e5-small ist dieser Schritt wegen der neuen Dimension Pflicht.
java -jar target/kb.jar --kb.mode=rebuild-index

# 3) Prüfen
java -jar target/kb.jar --kb.mode=eval --kb.eval.mode=hybrid
```

Neue oder geänderte Dokumente werden im normalen `batch`-Lauf mit-embedded
(`indexStep`). Der Embedding-Cache liegt in Derby und überlebt jeden Lucene-Rebuild;
identische Chunk-Hashes werden über Dokumente und Produkte hinweg geteilt. Die alten
e5-small-Vektoren bleiben im Cache, daher ist ein Rückwechsel auf e5-small ohne
Neu-Embedding möglich (Lucene-Rebuild genügt).

| Modus | Verhalten |
|---|---|
| `keyword` | BM25 + Identifier-Boost (Default im Eval, Fallback ohne Modell) |
| `hybrid` | BM25-Top-N + KNN-Top-N, Fusion per RRF; **Default für `kb_search`** |
| `vector` | nur Cosine-KNN |

Ohne Query-Vektor (Modell fehlt/deaktiviert) fallen `hybrid` und `vector` auf `keyword`
zurück; `structuredContent.mode` meldet den tatsächlich verwendeten Modus.

Wichtige Felder:

| Feld | Default | Bedeutung |
|---|---|---|
| `kb.embedding.enabled` | `true` | Ohne Modelldateien automatisch aus |
| `kb.embedding.warmup` | `true` | Blockierendes Modell-Warmup beim Start (`KB_EMBEDDING_WARMUP`) |
| `kb.embedding.model` | `multilingual-e5-base` | Cache-Key in `embedding.model` |
| `kb.embedding.dim` | `768` | Muss zur ONNX-Ausgabe passen |
| `kb.embedding.model-path` | `${kb.home}/models/multilingual-e5-base.onnx` | ONNX-Datei |
| `kb.embedding.tokenizer-path` | `${kb.home}/models/multilingual-e5-base.tokenizer.json` | HF-Tokenizer |
| `kb.embedding.batch-size` | `16` | Passagen pro ONNX-Lauf |
| `kb.embedding.threads` | `4` | ONNX `intra_op_num_threads` |
| `kb.search.vector-top-k` | `50` | KNN-Kandidaten |
| `kb.search.rrf-k` | `60` | RRF-Rank-Konstante |
| `kb.search.rrf-bm25-weight` | `1.0` | BM25-Gewicht in der Fusion (Default) |
| `kb.search.rrf-bm25-weights` | leer | Produkt-Overrides, z. B. `db2: 5.0` |
| `kb.search.rrf-vector-weight` | `1.0` | Vektor-Gewicht in der Fusion |
| `kb.search.mmr-lambda` | `0.9` | MMR-Diversität im Hybrid-Modus; `1.0` = reine Fusions-Reihenfolge |
| `kb.search.heading-vector-boost` | `3.0` | IBM-only Heading-Vektor-Rerank; `0` = aus |

Messwert auf 4 Kernen: ~7 Chunks/s für 350-Token-Passagen; 832 Chunks ≈ 2 min beim ersten
Rebuild, danach Cache-Treffer in Millisekunden. Der int8-Stack braucht ~300 MB zusätzlich.
Modell: `intfloat/multilingual-e5-base` (MIT), ONNX-Konvertierung von `Xenova`.

**Cross-Encoder-Rerank (optional, standardmäßig aus).** Die Infrastruktur liegt bereit
(`kb.rerank.*`, `scripts/download-reranker.sh`), ist aber deaktiviert:
`kb.rerank.enabled=false`, `model=mmarco-mMiniLMv2-L12-H384-v1`, `top-n=5`,
`max-length=256`, `batch-size=5`, `threads=4`, `pad-token-id=1`. Die gemessenen Varianten
(mMARCO MiniLM L12, BGE-reranker-base int8, jina-reranker-v1-tiny-en) erreichten MRR
0,646–0,664 bei p95 294–1180 ms und blieben damit unter 0,705 und/oder über dem
Latenzbudget. Details: §7.5 und Anhang F in [PLAN.md](PLAN.md).

### Glossar-Expansion

Deutsche Fragen über englischen Handbüchern werden vor BM25 **und** Embedding um
englische Fachbegriffe erweitert. Quelle ist die Tabelle `term_alias`; die Seed-Datei
`db/seed-term-alias.sql` wird bei jedem Start idempotent nachgezogen (aktuell ~140
Begriffe), damit neue Seeds auch bestehende Datenbanken ohne Migration erreichen. Beim
ersten Start wird die Tabelle aus derselben Datei befüllt. Die Seed-Zeilen sind kuratiert:
eigene Synonyme als zusätzliche Zeilen anlegen, nicht Seed-Zeilen löschen oder umbiegen –
sie werden beim nächsten Start wieder ergänzt.

```sql
-- eigene Begriffe ergänzen; product ist optional (NULL = alle Produkte)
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

Wirkung im Evaluationsset: `keyword` Recall 0,833 → 0,967 und
`de-paraphrase` MRR 0,461 → 0,911; `hybrid` erreicht 1,000 Recall / 0,950 MRR.

### OpenCode

```jsonc
{
  "mcp": {
    "kb": { "type": "remote", "url": "http://127.0.0.1:8080/mcp" }
  }
}
```

### Claude Desktop (stdio-Fallback)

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

Im stdio-Modus bleibt **stdout ausschließlich JSON-RPC**; Logs gehen nach stderr und
`data/logs/kb.log`, versehentliche `println`-Ausgaben werden unterdrückt.

## Modi

| Modus | Aufruf | Verhalten |
|---|---|---|
| `serve` | `java -jar kb.jar` | MCP + HTTP; Admin deaktiviert, kein Scheduler |
| `batch` | `--kb.mode=batch --kb.source=<name>` | ein Ingestion-Lauf, Exit-Code = Job-Status; druckt eine `ingest-digest`-Zeile |
| `rebuild-index` | `--kb.mode=rebuild-index` | Lucene komplett aus Derby neu bauen (atomarer Swap) |
| `backup` | `--kb.mode=backup --kb.backup-dir=/backup/kb` | `SYSCS_BACKUP_DATABASE`; Daemon gestoppt (Embedded Derby) |
| `eval` | `--kb.mode=eval [--kb.eval.file=<yaml>]` | Golden-Set gegen den Live-Index messen |
| `stdio` | `--kb.mode=stdio --kb.mcp.transport=stdio` | MCP über stdin/stdout |
| `status` | `--kb.mode=status` | Status, Gründe, nächster Schritt; Exit 0/1/2 = READY/DEGRADED/DOWN |
| `doctor` | `--kb.mode=doctor` | wie `status`, plus konkrete Diagnose-Hinweise |
| `retry-failed` | `--kb.mode=retry-failed [--kb.source=<name>]` | `FAILED` → `PENDING` und zugehörige `skipped_item` als erledigt markieren; Exit 0 auch bei 0 Treffern |
| `preflight` | `--kb.mode=preflight --kb.source=<name> [--kb.limit=5]` | Quelle lesen, parsen und chunken, ohne DB/Blob/Lucene zu schreiben; Zähler und Fehler je Dokument |
| `preview` | `--kb.mode=preview --kb.source=<name> [--kb.limit=5] [--kb.preview-chunks=3]` | wie `preflight`, plus Heading, Zeilenbereich und Textanfang der ersten Chunks |
| `init` | `--kb.mode=init [--kb.home=<dir>]` | Layout, kommentierte `application.yml` und Demo-Korpus anlegen; idempotent, überschreibt nichts |
| `connect` | `--kb.mode=connect [--kb.home=<dir>]` | OpenCode- und Claude-Desktop-Snippets drucken (`host`/`port`/`token` aus Flags, Env, Defaults); schreibt keine Client-Config |
| `probe` | `--kb.mode=probe [--kb.mcp.host=<host>] [--kb.mcp.port=<port>]` | `GET /actuator/health`, Exit 0 = erreichbar/gesund, 1 = nicht erreichbar oder ungesund; kein MCP-Handshake |

Betrieb, Backup/Restore-Drill, Index-Rebuild, Logs und Health-Checks:
[docs/OPERATIONS.md](docs/OPERATIONS.md).

Weitere Batch-Parameter:

```bash
# Parser-/Chunker-Änderung erzwingt Neu-Parsing trotz gleichem Content-Hash
java -jar target/kb.jar --kb.mode=batch --kb.source=meine-quelle --kb.full-rescan=true
```

## Konfiguration

Alle Werte liegen unter `kb.*` in [application.yml](src/main/resources/application.yml).
Wichtige Punkte:

- `kb.home` (Default `./data`) enthält `derby/`, `lucene/`, `raw/`, `logs/`, `backup/`.
- Quellen werden deklarativ unter `kb.sources[]` registriert und idempotent in Derby upsertet.
- `configJson` pro Quelle: `product`, `version`, `lang`, `mainSelector`, `includeGlob`,
  `excludeGlob`, `recursive`.
- `kb.mcp.transport`: `streamable-http` (Default) oder `stdio`.
- `kb.mcp.token`: optionaler Bearer-Token für `/mcp`.
- `kb.eval.file`: Golden-Set (Default `src/test/resources/eval/questions.yaml`),
  `kb.eval.top-k` (10), `kb.eval.snippet-tokens` (1000), `kb.eval.mode`
  (`keyword`|`hybrid`|`vector`), `kb.eval.output-dir` (Default `${kb.home}/eval`).
- `kb.search.heading-vector-boost` (Default 3.0) und `kb.search.mmr-lambda` (Default 0.9):
  IBM-only Heading-Rerank bzw. MMR-Diversität; `heading-vector-boost=0` deaktiviert den
  Rerank ohne Reindex.
- `kb.embedding.*`: siehe [Vektorsuche](#vektorsuche-optional); Default ist
  `multilingual-e5-base` (768 dim, ~266 MB).
- `kb.rerank.*`: optionaler Cross-Encoder, Default `enabled=false`; siehe
  [Vektorsuche](#vektorsuche-optional).

Derby-Systemproperties (Page Size, Page Cache) setzt `KbRuntime` **vor** dem ersten
Datenbankzugriff. `derby.storage.pageSize` ist persistent pro Conglomerate.

## Architektur

```
src/main/java/org/example/kb/
├── config/     Properties, Runtime-Bootstrap, Schema-Bootstrap, ModeRunner, Health
├── domain/     Records und Enums (Document, Chunk, SearchHit, NormDoc, …)
├── store/      Repository-Ports + JDBC-Adapter (JdbcClient)
├── index/      SearchIndex-Port, Lucene-Adapter, BM25/KNN/RRF, Watermark-Reconciliation
├── embed/      ONNX-e5-Modell, Tokenizer, Embedding-Cache, VectorCodec
├── ingest/     Connectoren, HTML/PDF-Parser, Chunker, Batch-Steps
├── search/     SearchService, DocumentService, StatsService
├── eval/       Golden-Set-Loader, Hit-Matching, Metriken, Report
├── mcp/        Tool-Katalog, HTTP-/stdio-Transport, Token-Filter
└── ops/        Backup
```

**Konsistenz.** Derby committet zuerst, Lucene wird über die monotone `document.rev` als
Watermark nachgezogen. Ein Crash zwischen beiden Commits wird beim nächsten Start
(`IndexCatchUpRunner`) oder im `indexStep` repariert. Der Index ist jederzeit aus Derby
neu baubar.

**Idempotenz.** Discovery markiert alle aktiven Dokumente einer Quelle als `PENDING`.
Fetch vergleicht den SHA-256 des Inhalts. Unverändert ⇒ kein `rev`-Bump, kein Neu-Indexieren.
Geändert ⇒ Abschnitte/Chunks werden in einer Transaktion ersetzt. Verschwunden ⇒ `DELETED`
plus Löschung aus Derby und Lucene.

**Batch-Steps.** `discoverStep` → `ingestStep` (fetch+parse+chunk+persist, chunk-oriented,
skip-tolerant) → `indexStep`. Fetch/Parse/Chunk sind als eigene Klassen getrennt; der
Chunk-Step bündelt sie bewusst in einem Commit pro Dokument.

## Tests

```bash
mvn test
```

Enthalten sind Unit-Tests für Chunker, HTML-/PDF-Parser, Lucene-Suche sowie ein
Spring-Boot-Integrationstest mit In-Memory-Derby: Ingestion, Suche, Zitation,
MCP-Tool-Aufruf, Idempotenz beim zweiten Lauf, Änderungs- und Löschungspfad.
Dazu kommen Tests für den Eval-Loader, die Treffer-/Metriklogik und ein
End-to-End-Eval-Lauf gegen Derby + Lucene. Aktueller Stand: **284 Tests, 0 Fehler**.

## Evaluation

Das Golden-Set liegt in [src/test/resources/eval/questions.yaml](src/test/resources/eval/questions.yaml).
Es misst den Suchpfad, den auch `kb_search` nutzt, gegen den **Live-Index**. Voraussetzung
ist also ein ingestierter Korpus; bei fehlenden Dokumenten meldet der Lauf `invalid` statt
still zu nullen.

```bash
# Korpus laden (Beispiel: Spring-Boot-Dokumentation)
java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=batch --kb.source=spring-boot-docs

# Messen (keyword | hybrid | vector)
java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=eval --kb.eval.mode=hybrid

cat data/eval/eval-report.md
```

Exit-Code: `0` = alle Fragen auflösbar, `2` = mindestens eine Frage ungültig (Quelle oder
Dokument fehlt), `1` = technischer Fehler.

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

- `external_id` wird exakt aufgelöst. Fehlt die exakte ID (z. B. weil `subdir` den
  Repo-Pfad verändert), akzeptiert der Runner einen **eindeutigen Pfad-Suffix**; mehrdeutige
  Suffixe sind `invalid`, nicht geraten.
- `heading_contains` prüft den gespeicherten Heading-Pfad. Ein Treffer auf der richtigen
  Seite, aber im falschen Abschnitt, zählt **nicht**.
- `must_contain_terms` wird gegen den vollständigen Chunk-Text geprüft (nicht nur das Snippet)
  und ist ein Präzisions-Diagnosewert, kein Bestandteil von Recall/MRR.
- Unbekannte YAML-Felder sind ein Fehler, damit Tippfehler das Set nicht still schwächen.

### Metriken

- `Recall@K`: Anteil der Fragen, deren erwarteter Abschnitt in den Top K liegt.
- `MRR@K`: Mittelwert von `1/rank` des ersten korrekten Treffers.
- `Citation resolvable`: Anteil der korrekten Treffer, die per `kb_get_document` auflösbar sind.
- Kategorien getrennt ausgewertet: `identifier`, `en-natural`, `de-paraphrase`.

### Baseline (24.10.2026, vor MMR/Identifier-Tuning)

Korpus: Spring-Boot-Referenzdocs (`main`, 89 Dokumente, 832 Chunks), Top-K = 10,
`max-chunks-per-doc = 2`:

| Metrik | keyword | hybrid | vector |
|---|---|---|---|
| Recall@10 | 0,867 | 1,000 | **1,000** |
| MRR@10 | 0,675 | 0,905 | **0,933** |
| p95-Latenz | 32 ms | 82 ms | 63 ms |
| Citation resolvable | 100 % | 100 % | 100 % |

Nach MMR-/Identifier-Tuning, IBM-spezifischer Phrase-Semantik, der Glossar-Runde und dem
Heading-Vektor-Rerank (25.10.2026, Historie): Hybrid **Recall 1,000 / MRR 0,933**; IBM
10-Fragen-Dev **1,000 / 1,000**; IBM 160-Fragen-Gold **0,819 / 0,668** (strikt 0,794/0,645).
Die Tabelle bleibt als Vorher-Baseline; diese Runde bleibt als Historie dokumentiert.

**Aktuell (25.10.2026, e5-base + Produktanker):**

| Metrik | IBM 160 | IBM 160 (strict) | Spring 30 |
|---|---|---|---|
| Recall@10 | **0,825** | 0,800 | **1,000** |
| MRR@10 | **0,705** | 0,689 | **0,903** |
| p95 warm | 130 ms | 130 ms | 133 ms |

Kategorien IBM (Recall/MRR): identifier 0,938/0,822, en-natural 0,793/0,662,
de-paraphrase 0,733/0,637. Citation resolvable 100 %, erwartete Begriffe gefunden 100 %.
Der Spring-MRR von 0,903 liegt unter den 0,933 mit e5-small; der Rückgang ist ein bewusster
Tradeoff des Modellwechsels und wird nicht versteckt (Anhang F in [PLAN.md](PLAN.md)).
Der Index wurde neu gebaut; nach dem Upgrade ist `--kb.mode=rebuild-index` Pflicht. Die
e5-small-Vektoren bleiben im Cache, ein Rückwechsel ist ohne Neu-Embedding möglich.

Aufteilung `identifier` / `en-natural` / `de-paraphrase` (Hybrid):

| Modus | identifier | en-natural | de-paraphrase |
|---|---|---|---|
| hybrid | 1,000 / 0,950 | 1,000 / 0,900 | 1,000 / 0,864 |

Werte als `Recall@10 / MRR@10`, jeweils mit `product: spring-boot` (Stand der Glossar-/
Heading-Runde, Historie). Die deutsche Paraphrase war die Lücke: mit Glossar-Expansion
1,00 Recall. Default ist `hybrid` mit BM25-Gewicht 1,0; `keyword` bleibt der Fallback ohne
Modell. Das 2-Chunk-Limit pro Dokument kostet in diesem Set keine Recall-Punkte mehr; für
IBM-PDFs gilt produktbezogen ein Limit von 4, weil dort ein Abschnitt mehrere Chunks umfasst.

## Betrieb

```bash
curl http://127.0.0.1:8080/actuator/health
```

`kb`-Health prüft Derby, Lucene-Reader und den Abgleich
`index_state.derby_rev`/`max(document.rev)` sowie Chunk-Zahlen. Bei Drift meldet der
Endpoint `DEGRADED` mit Gründen; nicht erreichbare Stores melden `DOWN`. Dieselbe Sicht
liefern `--kb.mode=status`/`doctor` und das MCP-Tool `kb_health`. Bei Drift:
`--kb.mode=rebuild-index`. Dieselbe Sicht zeigt die read-only Statusseite unter
`http://127.0.0.1:8080/` bzw. `/status` (ohne JavaScript, ohne externe Assets); `probe`
prüft sie per HTTP, ohne MCP-Handshake.

Backup: Derby online sichern, Lucene **nicht** mitsichern. Nach einem Restore den Index mit
`--kb.mode=rebuild-index` neu aufbauen.

## Bekannte Grenzen (v1)

- Vektorsuche ist optional und braucht einen manuellen Modell-Download; ohne Modell bleibt
  es bei BM25. Der erste Indexaufbau embedded den gesamten Korpus (CPU-gebunden).
- Die Glossar-Expansion deckt häufige Fachbegriffe; projektspezifische Synonyme müssen in
  `term_alias` ergänzt werden.
- Connectoren: lokale HTML-/PDF-Verzeichnisse, öffentliche Git-Repos, Confluence
  Data Center/Server, IBM Docs (Sitemap) und IBM-PDF-Handbücher.
- IBM Live-Docs drosseln nach Bursts; der PDF-Weg ist für Bulk-Importe stabiler.
  IBM Documentation Offline lässt sich als extrahiertes `HTML_DIR` einlesen.
- Confluence: REST v1, keine Anhänge/Bilder, keine Kommentare; exotische Makros werden
  entfernt statt gerendert.
- AsciiDoc-Includes/Partials und `include-code` werden ignoriert (Prosa und lokale Blöcke
  werden indexiert). Git-Repos nur per HTTPS (public), kein SSH/Token.
- Kein `kb_ingest`-Admin-Tool; Ingestion über den `batch`-Modus.
- Jeder Batch-Lauf liest alle Dateien der Quelle, um den Hash zu prüfen. ETag/If-Modified-Since
  folgt mit dem HTTP-Connector.

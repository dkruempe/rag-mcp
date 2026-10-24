# kb — lokale Wissensbibliothek (RAG)

Umsetzung zu [PLAN.md](PLAN.md): Spring Batch-Ingestion, Apache Derby als System of Record,
Apache Lucene als abgeleiteter Suchindex und ein MCP-Server für OpenCode/Claude/IDE-Clients.
Ein JVM-Prozess, lokal, ohne externe Dienste.

## Status

Der durchgängige vertikale Pfad steht:

- **Persistenz:** Derby-Schema, idempotenter Schema-Bootstrap, Spring-Batch-JobRepository.
- **Ingestion:** Dateisystem-Connectoren für HTML und PDF, Git-Repository-Connector für
  öffentliche Repos (GitHub/GitLab, AsciiDoc/Markdown/HTML/PDF), Normalisierung,
  struktur-bewusster Chunker, content-addressed Raw-Blobs, Hash-basierte Idempotenz,
  Löschungserkennung.
- **Suche:** Lucene-10-BM25 mit Identifier-Boost (`SQLCODE -803`, `DFHENTER`, `EXEC CICS …`),
  Produkt-/Sprachfilter, max. 2 Chunks pro Dokument, Snippets ohne HTML-Tags.
- **MCP:** `kb_search`, `kb_get_document`, `kb_list_sources`, `kb_stats` über Streamable HTTP
  oder stdio. Jeder Treffer hat eine prüfbare Zitation `[doc_id:Lx-Ly]`.
- **Betrieb:** Modi `serve`, `batch`, `rebuild-index`, `backup`, `stdio`; Health-Endpoint;
  Lucene-Rebuild aus Derby mit atomarem Verzeichnis-Swap.

Noch nicht umgesetzt (nächste Phasen, siehe PLAN.md): Confluence, IBM-Offline-Import,
Vektorsuche/Embeddings, Admin-Tool `kb_ingest`, Evaluationsset.

## Voraussetzungen

- JDK 21
- Maven 3.9+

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
| `serve` | `java -jar kb.jar` | MCP + HTTP + Scheduler/Admin (admin noch deaktiviert) |
| `batch` | `--kb.mode=batch --kb.source=<name>` | ein Ingestion-Lauf, Exit-Code = Job-Status |
| `rebuild-index` | `--kb.mode=rebuild-index` | Lucene komplett aus Derby neu bauen (atomarer Swap) |
| `backup` | `--kb.mode=backup --kb.backup-dir=/backup/kb` | `SYSCS_BACKUP_DATABASE`, online |
| `stdio` | `--kb.mode=stdio --kb.mcp.transport=stdio` | MCP über stdin/stdout |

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

Derby-Systemproperties (Page Size, Page Cache) setzt `KbRuntime` **vor** dem ersten
Datenbankzugriff. `derby.storage.pageSize` ist persistent pro Conglomerate.

## Architektur

```
src/main/java/org/example/kb/
├── config/     Properties, Runtime-Bootstrap, Schema-Bootstrap, ModeRunner, Health
├── domain/     Records und Enums (Document, Chunk, SearchHit, NormDoc, …)
├── store/      Repository-Ports + JDBC-Adapter (JdbcClient)
├── index/      SearchIndex-Port, Lucene-Adapter, Identifier, Watermark-Reconciliation
├── ingest/     Connectoren, HTML/PDF-Parser, Chunker, Batch-Steps
├── search/     SearchService, DocumentService, StatsService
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

## Betrieb

```bash
curl http://127.0.0.1:8080/actuator/health
```

`kb`-Health prüft Derby, Lucene-Reader und den Abgleich
`index_state.derby_rev`/`max(document.rev)` sowie Chunk-Zahlen. Bei Drift:
`--kb.mode=rebuild-index`.

Backup: Derby online sichern, Lucene **nicht** mitsichern. Nach einem Restore den Index mit
`--kb.mode=rebuild-index` neu aufbauen.

## Bekannte Grenzen (v1)

- Nur Keyword/BM25; `mode=hybrid|vector` fällt bewusst auf `keyword` zurück.
- Connectoren: lokale HTML-/PDF-Verzeichnisse sowie öffentliche Git-Repos. Confluence/IBM folgen.
- AsciiDoc-Includes/Partials und `include-code` werden ignoriert (Prosa und lokale Blöcke
  werden indexiert). Git-Repos nur per HTTPS (public), kein SSH/Token.
- Kein `kb_ingest`-Admin-Tool; Ingestion über den `batch`-Modus.
- Jeder Batch-Lauf liest alle Dateien der Quelle, um den Hash zu prüfen. ETag/If-Modified-Since
  folgt mit dem HTTP-Connector.

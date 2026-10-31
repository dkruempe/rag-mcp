# kb — lokale Wissensbibliothek (RAG)

`kb` macht technische Dokumentation für LLM-Clients durchsuchbar: Spring, Db2, CICS, COBOL,
z/OS, Confluence und interne PDFs/HTMLs. Ingestion und Suche laufen lokal auf einem Rechner;
Apache Derby ist das Default-System of Record, H2 ist optional, Apache Lucene der abgeleitete
Suchindex, ein MCP-Server liefert Belege mit prüfbaren Zitaten.

## Wofür?

- **Fragen mit Beleg:** „Wie sperre ich in Db2 eine Tabelle explizit?“ → Abschnitt
  `LOCK TABLE` mit `[doc_id:Lx-Ly]`, bei PDFs zusätzlich mit Seitenbereich
  (`S. 1764-1764`), nicht nur eine Modellbehauptung.
- **Lokale Alternative zu Cloud-RAG:** keine externe Vektor-DB, kein Cloud-Dienst, keine
  Datenweitergabe.
- **Technische Handbücher:** exakte Identifier (`SQLCODE -803`, `DFHENTER`, `EXEC CICS`),
  deutsche Fragen über englischen IBM-Handbüchern, PDF-Outlines als Heading-Pfad.
- **Im Client arbeiten:** OpenCode, Claude Desktop oder IDE-Assistenten rufen `kb_search`
  per MCP auf.

**Nicht gedacht als:** Chatbot mit eigener Antwortsynthese, Multi-Tenant-Dienst, CMS,
OCR-Pipeline oder Ersatz für ein vollständiges Retrieval-Framework.

## Dokumentation

| Dokument | Inhalt |
|---|---|
| **[docs/README.md](docs/README.md)** | Doku-Hub, Lesepfade, Begriffe |
| [docs/USAGE.md](docs/USAGE.md) | Wofür, Schnellstart, Quellen, Modi, UI, MCP, Troubleshooting |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Systembild, Komponenten, Datenfluss, Derby/Lucene, Datenmodell, ADRs |
| [docs/SOURCES.md](docs/SOURCES.md) | Git, HTML/PDF, Confluence, IBM Docs/PDFs, Lizenzen |
| [docs/SEARCH.md](docs/SEARCH.md) | Suchmodi, Ranking, Filter, Zitate, Evaluation (inkl. Chunking-Set), Tuning |
| [docs/PDF-QUALITY.md](docs/PDF-QUALITY.md) | IBM-PDF-Analyse, Multi-Heading-Split, finale Metriken, verworfene Varianten |
| [docs/CHUNKING-PHASE2.md](docs/CHUNKING-PHASE2.md) | Chunking/Parser Phase 2: Seitenbereiche, Multi-Heading-Split, Budget-A/B, Ergebnis |
| [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) | Build, Tests, Projektstruktur, Schema-Migration, H2-Tests, Docker/Gitea, neue Connectoren/Parser |
| [docs/OPERATIONS.md](docs/OPERATIONS.md) | Backup/Restore (Derby/H2), Docker-Volume, Rebuild, Logs, Health, Laufzeit-Ingestion |
| [docs/DOCKER.md](docs/DOCKER.md) | Image, Compose, H2-Volume, Healthcheck, Gitea-Registry, Grenzen |
| [docs/SYNC.md](docs/SYNC.md) | Dev→Prod-Sync per Backup-Bundle, Admin-Upload, Offline-Swap, Rollback |
| [docs/H2-SPIKE.md](docs/H2-SPIKE.md) | H2/SQLite-Verifikation, optionale H2-Implementierung, offene Migrationspunkte |
| [docs/PLATFORM-PLAN.md](docs/PLATFORM-PLAN.md) | Arbeitsplan und Status-Snapshot für Gold-Hygiene, H2, Docker, Gitea, Laufzeit-Ingestion (historisch) |
| [docs/QUALITY-REPORT.md](docs/QUALITY-REPORT.md) | Gold-Hygiene und IBM-160-Messung auf dem alten Index (historischer Stand vor Parser-Fix), Korpus-Duplikate |
| [docs/USABILITY-ROADMAP.md](docs/USABILITY-ROADMAP.md) | Read-only UI, Preflight/Digest, offene Punkte |
| [PLAN.md](PLAN.md) | Zielbild, ADRs, Datenmodell, Qualitätsrunden, Plattformrunde, Risiken |

## Status

Der vertikale Pfad steht und ist gemessen:

- **Persistenz:** Derby-Schema v3 (Chunk-Seitenbereiche, admin_job) bleibt Default; **H2 2.3.232
  optional** über `KB_DB_URL` / `--kb.db.url` (`jdbc:h2:file:…;AUTO_SERVER=TRUE`).
  `DatabaseBootstrap` erkennt das Produkt und nutzt für Spring Batch `schema-h2.sql`;
  das Anwendungsschema ist geteilt. Keine automatische Derby→H2-Datenmigration.
- **Ingestion:** Git-Repos, HTML-/PDF-Verzeichnisse, Confluence Data Center/Server,
  IBM-Docs-Sitemaps, IBM-PDF-Handbücher; Hash-/ETag-Idempotenz, Löschungserkennung,
  `ingest-digest`.
- **Suche:** BM25 + HNSW (`multilingual-e5-base`, 768 dim), RRF, Heading-Vektor-Rerank,
  MMR, Produktanker; Cross-Encoder optional, standardmäßig **aus** (gemessen negativ).
- **MCP:** `kb_search`, `kb_get_document`, `kb_list_documents`, `kb_list_sources`, `kb_stats`, `kb_health`;
  `kb_ingest` für Laufzeit-Ingestion im `serve`-JVM, standardmäßig deaktiviert.
- **Belege:** Zeilenbereich plus bei PDFs `pages` (`from`/`to`), in der UI `S. 1764-1764`;
  Schema v3 migriert bestehende v1/v2-Datenbanken automatisch.
- **UI:** Website mit Dashboard als Landeseite (`/`, `/dashboard`), Status, Suche
  und Dokumentleser; gemeinsame responsive Shell mit lokalem CSS/JS,
  Light/Dark-Theme und mobiler Navigation. Bei `KB_ADMIN_ENABLED=true` zusätzlich
  `/admin` mit Login für Ingestion, Rebuild, Backup, Import, Eval, Quellen,
  Dokument-Aktivierung und Preflight.
- **Betrieb:** `status`/`doctor`/`probe`, Backup/Restore, Rebuild, Log-Rotation,
  Preflight/Preview; **Docker** (non-root, `/data`-Volume, Healthcheck) und
  **Gitea-Actions** für Build/Registry-Push ([docs/DOCKER.md](docs/DOCKER.md)).
- **Qualität:** IBM 160 nach Multi-Page-Tables und Voll-Re-Ingest Recall@10 **0,994** /
  MRR@10 **0,858** (strict 0,975/0,844); Spring 30 1,000/0,897;
  Chunking-Regressionsset (29 Fragen) **1,000**/0,881. Die frühere
  Layout-Messung bleibt 0,881/0,745
  ([docs/PDF-QUALITY.md](docs/PDF-QUALITY.md)).
- **Chunking Phase 2:** WP1 aktiv (Seitenbereiche); WP2 **Multi-Heading-Split aktiv**
  (`kb.ingest.pdf-layout=true`, IBM 0,825/0,704 → 0,881/0,745); WP3 Budget 500 ohne
  Gewinn, nicht aktiviert ([PDF-Qualität](docs/PDF-QUALITY.md)).
- **Korpus-Hygiene:** 0 exakte Dokument-Duplikate, 0 dokumentübergreifende
  Chunk-Duplikate; 3 Intra-Dokument-Paare in Dokument 101 (`SNAPDB`) sind legitime
  Wiederholungen. Near-Duplicates über Handbücher bleiben erhalten.
- **Tests:** 482, 0 Fehler.

Details und Messwerte: [docs/SEARCH.md](docs/SEARCH.md), [PLAN.md](PLAN.md).

## Architektur in 60 Sekunden

```
Quellen → Spring Batch (discover/fetch/parse/chunk) → Derby/H2 (SoT)
                                                   ↘ Lucene (BM25 + HNSW)
MCP/UI  ← SearchService (RRF, Heading-Rerank, MMR) ←┘
```

- **Ein JVM-Prozess:** Embedded Derby verträgt nur einen Zugriff; Serve und Batch laufen
  nicht parallel auf demselben Datenverzeichnis. H2 mit `AUTO_SERVER=TRUE` löst nur den
  DB-Zugriff, **nicht** den Lucene-Schreiber: Es bleibt bei einem `serve`-Prozess pro
  `KB_HOME`.
- **Lucene ist ableitbar:** Jederzeit per `--kb.mode=rebuild-index` aus Derby/H2 neu baubar.
- **Kein XA:** Die DB committet zuerst, Lucene wird per `PENDING`-Replay nachgezogen.
- **MCP liefert Belege:** keine generative Antwort im Server; das LLM formuliert.
- **Docker:** ein Container, ein `/data`-Volume; Laufzeit-Ingestion über `kb_ingest` im
  selben JVM, kein zweiter `batch`-Container gegen denselben Index.

Vollständig: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Schnellstart in fünf Minuten

```bash
mvn package

# 1) Layout, kommentierte YAML und Demo-Korpus anlegen (idempotent)
java -jar target/kb.jar --kb.mode=init --kb.home=/tmp/kb-demo

# 2) Demo-Korpus einlesen
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-demo/application.yml \
  --kb.home=/tmp/kb-demo --kb.mode=batch

# 3) Server starten
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-demo/application.yml \
  --kb.home=/tmp/kb-demo

# 4) Client-Snippets und Health prüfen (zweites Terminal)
java -jar target/kb.jar --kb.mode=connect --kb.home=/tmp/kb-demo
java -jar target/kb.jar --kb.mode=probe
```

Danach:

- UI: <http://127.0.0.1:8080/> (Dashboard als Landeseite, `/status`, `/dashboard`,
  `/search`, `/document/{docId}`, seitenweiser PDF-Viewer unter
  `/document/{docId}/pdf/view?page=N` mit Bild-/Vollansicht, Original-PDF unter
  `/document/{docId}/pdf`; als iOS-Web-App mit Manifest und App-Icon installierbar)
- MCP: `http://127.0.0.1:8080/mcp`
- Health: `http://127.0.0.1:8080/actuator/health`

Voraussetzungen: JDK 21, Maven 3.9+. Optional für Vektorsuche:
`scripts/download-model.sh` (~266 MB).

### Docker (optional)

```bash
export KB_ADMIN_PASSWORD="$(openssl rand -base64 32)"   # Compose verlangt sie
docker compose up -d --build
curl -fsS http://127.0.0.1:8080/actuator/health
```

Compose nutzt ein `kb-data:/data`-Volume und **Derby als Container-Default**
(`KB_DB_URL=jdbc:derby:/data/derby/kb;create=true`), weil nur Derby vom
Dev→Prod-Backup-Import unterstützt wird. H2 bleibt optional über `KB_DB_URL`.
`KB_ADMIN_ENABLED=true`, Host-Port nur auf Loopback. Lokale PDFs/HTMLs liegen in
`./documents` und werden read-only als `/documents` eingebunden; Quellen nutzen
dann `baseUri: /documents/...`. Ohne `KB_ADMIN_PASSWORD` bricht Compose bewusst
ab. Das Image enthält kein ONNX-Modell; Keyword-Suche läuft sofort. Ein Container
pro Volume, weil Lucene nur einen Schreiber hat. Backup und Gitea-Registry:
[docs/DOCKER.md](docs/DOCKER.md).

## Quellen

| Quelle | `kind` | Besonderheit |
|---|---|---|
| Git-Repository | `GIT_REPO` | öffentliche HTTPS-Repos, AsciiDoc/Markdown/HTML/PDF |
| HTML-/PDF-Verzeichnis | `HTML_DIR`, `PDF_DIR` | lokale Handbücher, Sidecar-Metadaten |
| Confluence Data Center/Server | `CONFLUENCE` | REST v1, PAT/Basic, inkrementell |
| IBM Docs | `IBM_DOCS` | Sitemap, HTML, Bot-Regeln beachten |
| IBM-PDF-Handbücher | `PDF_DIR` | empfohlener stabiler IBM-Weg |

```yaml
kb:
  sources:
    - kind: PDF_DIR
      name: ibm-db2
      baseUri: ./data/ibm/db2
      licenseTag: IBM_COPYRIGHT
      configJson: '{"product":"db2-luw","version":"11.5","lang":"en","recursive":true}'
```

```bash
# Quelle testen, ohne zu schreiben
java -jar target/kb.jar --kb.mode=preflight --kb.source=ibm-db2 --kb.limit=5
java -jar target/kb.jar --kb.mode=preview --kb.source=ibm-db2 --kb.limit=2 --kb.preview-chunks=3

# Ingestion (Daemon gestoppt)
java -jar target/kb.jar --kb.mode=batch --kb.source=ibm-db2
```

Details, Confluence-/IBM-Konfiguration und Lizenzen: [docs/SOURCES.md](docs/SOURCES.md).

## Suche

| Modus | Verhalten |
|---|---|
| `keyword` | BM25 + Identifier-Boost; Fallback ohne Modell |
| `hybrid` | BM25 + Body-KNN, RRF, Heading-Rerank, MMR; **Default** |
| `vector` | nur Cosine-KNN |

Jeder Treffer hat `doc_id`, Zeilenbereich, `heading_path` und `citation` (`[docId:Lx-Ly]`);
bei PDFs zusätzlich `pages` mit `from`/`to`, in der UI als `S. 1764-1764`.
`product` setzen (`db2`, `cics`, `cobol`, `zos`, `spring-boot`), damit Filter,
Produktanker und Doc-Cap greifen.

Aktuelle Messung (IBM 160, Hybrid, Top-10, Multi-Page-Tables, Voll-Re-Ingest 2026-10-27):
**Recall 0,994 / MRR 0,858**, strict 0,975/0,844, p95 133 ms; Spring 30:
1,000/0,897. Das Chunking-Regressionsset (29 Fragen zu Tabellen, Code,
Fehlercodes, mehrseitigen Abschnitten, Syntax und Headings) liegt bei
**1,000/0,881**, p95 186 ms. Der Spring-Rückgang gegenüber e5-small (0,933)
ist ein dokumentierter Tradeoff.

Die **reine Layout-Messung** vor der Gold-Hygiene bleibt **0,881/0,745** (strict
0,856/0,728); die Gold-Hygiene änderte nur Bewertungslabels, keine Gewichte, keinen Index und
keine Frage. Details: [docs/QUALITY-REPORT.md](docs/QUALITY-REPORT.md),
[docs/SEARCH.md](docs/SEARCH.md#aktuelle-messwerte-2026-10-25-e5-base--produktanker--multi-heading-split).

Chunking-Phase 2: Seitenbereiche sind aktiv; der **Multi-Heading-Split** ist Default
(`kb.ingest.pdf-layout=true`) und hob IBM 160 von 0,825/0,704 auf **0,881/0,745** sowie
den Chunking-MRR von 0,834 auf **0,925**. Der frühere Single-Heading-Split war flach
(0,911 → 0,910); Budget 500 blieb ohne Gewinn (0,911 → 0,911). Details:
[docs/PDF-QUALITY.md](docs/PDF-QUALITY.md),
[docs/CHUNKING-PHASE2.md](docs/CHUNKING-PHASE2.md#8-ergebnis-2026-10-25).

Chunking, Boilerplate-Filter, Layout-Extraktor und die Kategorie-Messwerte:
[docs/SEARCH.md](docs/SEARCH.md#chunking-und-parser-phase-12).

Ranking, Filter, Tuning und Eval: [docs/SEARCH.md](docs/SEARCH.md).

## MCP-Tools

| Tool | Zweck |
|---|---|
| `kb_search` | Suche mit Query, Top-K, Modus, Produkt/Sprache/Lizenz/Version; `offset`/`next_offset` für Pagination |
| `kb_get_document` | Dokument lesen oder Zitat exakt über `chunk_id`/`lines` auflösen; meldet `truncated` und `next_section_ordinal` |
| `kb_list_documents` | Dokument-Metadaten ohne Query browsen (`source`, `product`, `lang`, `status`, `limit`, `offset`) |
| `kb_list_sources` | Quellen/Produkte entdecken |
| `kb_stats` | Dokumente, Chunks, Index, Embeddings, Quellen |
| `kb_health` | READY/DEGRADED/DOWN, Gründe, nächster Schritt; prüft auch die Embedding-Konsistenz |
| `kb_ingest` | Laufzeit-Ingestion im `serve`-JVM; nur bei `kb.admin.enabled=true` |
| `kb_ingest_status` | Admin, read-only: Status, Timings und Zähler eines Ingestion-Laufs |

`kb_ingest` startet den Batch-Job im laufenden `serve`-Prozess: asynchron, serialisiert und
mit Audit-Log. Damit lassen sich neue Inhalte einlesen, ohne den Dienst zu stoppen. Docker
setzt `KB_ADMIN_ENABLED=true`; ein paralleler Lauf wird abgelehnt, ein zweiter
`batch`-Container gegen denselben Lucene-Index bleibt verboten.

**OpenCode** (`opencode.json`):

```jsonc
{ "mcp": { "kb": { "type": "remote", "url": "http://127.0.0.1:8080/mcp" } } }
```

**Claude Desktop** (stdio-Fallback): `--kb.mode=stdio --kb.mcp.transport=stdio`, `KB_HOME`
setzen. Im stdio-Modus bleibt stdout ausschließlich JSON-RPC.

Client-Details: [docs/USAGE.md](docs/USAGE.md#clients-verbinden).

## Modi

| Modus | Zweck |
|---|---|
| `serve` | MCP + HTTP-Daemon |
| `batch` | Ingestion, endet mit `ingest-digest` |
| `rebuild-index` | Lucene aus Derby neu bauen |
| `backup` | DB-Backup (Derby oder H2); Daemon gestoppt |
| `export` | portables Backup-Bundle (ZIP) für den Dev→Prod-Import |
| `apply-import` | pending Bundle offline anwenden; normalerweise im Entrypoint |
| `eval` | Golden-Set gegen Live-Index messen |
| `stdio` | MCP über stdin/stdout |
| `status`, `doctor` | Zustand, Gründe, Diagnose |
| `retry-failed` | `FAILED` → `PENDING` |
| `preflight`, `preview` | Quelle read-only testen, Chunks ansehen |
<<<<<<< HEAD
| `load-test` | Kapazität des Suchkerns messen (read-only) |
=======
| `duplicate-report` | Cross-Source-Duplikate nach Titel melden (read-only) |
>>>>>>> 25dc8ef
| `init`, `connect`, `probe` | Onboarding, Client-Snippets, Health |

Vollständige Tabelle inklusive Exit-Codes: [docs/USAGE.md](docs/USAGE.md#modi).

## Konfiguration

Maßgeblich ist [`application.yml`](src/main/resources/application.yml). Wichtige Werte:

```yaml
kb:
  home: ./data
  db:
    url: ${KB_DB_URL:jdbc:derby:${kb.home}/derby/kb;create=true}   # H2 optional
  embedding:
    enabled: true
    model: multilingual-e5-base
    dim: 768
  search:
    mmr-lambda: 0.9
    heading-vector-boost: 14.0   # IBM-only; 0 = aus
  ingest:
    chunk-tokens: 350
    drop-boilerplate: true      # IBM-TOC/Notices/Index/Preface auslassen
    pdf-layout: true            # Multi-Heading-Split; Default, IBM 0,994/0,870
  rerank:
    enabled: false              # Cross-Encoder, gemessen negativ
  preflight:
    limit: 5
    preview-chunks: 3
```

**H2 statt Derby:** `KB_DB_URL='jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE'` (oder
`--kb.db.url=…`). Der Treiber wird aus der URL abgeleitet; Derby bleibt Default. H2 braucht
ein frisches `KB_HOME` (keine Datenmigration) und läuft derzeit ohne Benutzer/Passwort.
`AUTO_SERVER` hilft nur bei mehreren DB-Prozessen; wegen des einzelnen Lucene-Schreibers
bleibt es bei einem `serve`-Prozess pro Home. Details:
[docs/H2-SPIKE.md](docs/H2-SPIKE.md), [docs/DOCKER.md](docs/DOCKER.md).

Vollständige Referenz: [PLAN.md §9](PLAN.md#9-konfiguration),
[docs/SEARCH.md](docs/SEARCH.md).

## Betrieb

```bash
curl http://127.0.0.1:8080/actuator/health
java -jar target/kb.jar --kb.mode=status
java -jar target/kb.jar --kb.mode=doctor
```

Health prüft Derby/H2, Lucene-Reader, Watermark und Chunk-Zahlen. Bei Drift:
`--kb.mode=rebuild-index`. Backup ohne Lucene; nach Restore den Index neu bauen. Derby
nutzt `SYSCS_BACKUP_DATABASE`, H2 `BACKUP TO` (Archiv `kb.zip`); der H2-Restore-Drill ist
noch offen. Docker-Backup über gestoppten Container und Volume-Snapshot:
[docs/DOCKER.md](docs/DOCKER.md#persistenz-und-backup).

Runbook, Backup/Restore-Drill, Logs: [docs/OPERATIONS.md](docs/OPERATIONS.md).

## Entwicklung

```bash
mvn test
mvn package
```

482 Tests, In-Memory-Derby und H2-Schema-/Store-Tests, Modell-Smoke-Tests skippen ohne
Modelldateien. Projektstruktur, neue Connectoren/Parser, Schema-Migration, H2-Tests und
Docker/Gitea-Befehle: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Bekannte Grenzen

- Vektorsuche braucht einen manuellen Modell-Download; ohne Modell bleibt BM25.
- Cross-Encoder ist gemessen negativ und deaktiviert.
- IBM Live-Docs drosseln; PDF-Weg ist für Bulk-Importe stabiler.
- Confluence: REST v1, keine Anhänge/Bilder/Kommentare; exotische Makros werden entfernt.
- AsciiDoc-Includes/Partials werden nicht aufgelöst; Git nur per HTTPS.
- Spring-MRR 0,897 statt 0,933 mit e5-small (bewusster Tradeoff).
- PDF-Layout ist Default (`kb.ingest.pdf-layout=true`); der Multi-Heading-Split füllt
  zuvor leere Abschnitte und hob IBM 160 auf 0,881/0,745 (nach Gold-Hygiene und
  Parser-Fix **0,994/0,862**). Der frühere Single-Heading-Split war flach (0,911 → 0,910);
  Budget 500 ebenfalls ohne Gewinn (0,911 → 0,911), Default bleibt 350. Analyse:
  [docs/PDF-QUALITY.md](docs/PDF-QUALITY.md).
- Kein Scheduler im Prozess; Ingestion über `batch` oder guarded `kb_ingest` im
  `serve`-JVM. Ein zweiter `batch`-Prozess gegen denselben Lucene-Index bleibt verboten.
- H2 ist optional und braucht ein frisches `KB_HOME`; es gibt keine Derby→H2-Datenmigration,
  keine H2-Zugangsdaten (Benutzer/Passwort leer) und noch keinen H2-Restore-Drill.
  `AUTO_SERVER=TRUE` löst nur den DB-Mehrprozesszugriff, nicht den einzelnen Lucene-Writer.
- Docker/Gitea sind implementiert; der lokale Docker-Build konnte mangels
  `docker.sock`-Berechtigung nicht ausgeführt werden. Compose-Konfiguration und
  Entrypoint-Syntax wurden validiert. Registry-Push läuft nur mit `vars.REGISTRY` und
  `secrets.REGISTRY_USERNAME/PASSWORD`.
- bge-m3 bleibt zurückgestellt (2,5–4× langsamer, p95-Risiko > 150 ms); nicht implementiert.
- Admin-UI ist implementiert, aber standardmäßig aus; `jpackage` bleibt offen. Die
  Read-only-Website ist ohne Login nutzbar, `/admin` und `/api/admin/**` brauchen Login
  und CSRF.

## Lizenz- und Texthinweise

IBM-Texte sind urheberrechtlich geschützt. Quellen mit `licenseTag: IBM_COPYRIGHT` nur
intern nutzen, nicht weitergeben. Takedown: Quelle deaktivieren, Dokument auf `DELETED`
setzen, Index neu bauen.

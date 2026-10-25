# kb — lokale Wissensbibliothek (RAG)

`kb` macht technische Dokumentation für LLM-Clients durchsuchbar: Spring, Db2, CICS, COBOL,
z/OS, Confluence und interne PDFs/HTMLs. Ingestion und Suche laufen lokal auf einem Rechner;
Apache Derby ist das System of Record, Apache Lucene der abgeleitete Suchindex, ein
MCP-Server liefert Belege mit prüfbaren Zitaten.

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
| [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) | Build, Tests, Projektstruktur, Schema-Migration, neue Connectoren/Parser |
| [docs/OPERATIONS.md](docs/OPERATIONS.md) | Backup/Restore, Rebuild, Logs, Health |
| [docs/USABILITY-ROADMAP.md](docs/USABILITY-ROADMAP.md) | Read-only UI, Preflight/Digest, offene Punkte |
| [PLAN.md](PLAN.md) | Zielbild, ADRs, Datenmodell, Qualitätsrunden, Risiken |

## Status

Der vertikale Pfad steht und ist gemessen:

- **Persistenz:** Derby-Schema v2 (Chunk-Seitenbereiche), idempotenter Bootstrap,
  v1→v2-Migration mit Backfill, Spring-Batch-JobRepository.
- **Ingestion:** Git-Repos, HTML-/PDF-Verzeichnisse, Confluence Data Center/Server,
  IBM-Docs-Sitemaps, IBM-PDF-Handbücher; Hash-/ETag-Idempotenz, Löschungserkennung,
  `ingest-digest`.
- **Suche:** BM25 + HNSW (`multilingual-e5-base`, 768 dim), RRF, Heading-Vektor-Rerank,
  MMR, Produktanker; Cross-Encoder optional, standardmäßig **aus** (gemessen negativ).
- **MCP:** `kb_search`, `kb_get_document`, `kb_list_sources`, `kb_stats`, `kb_health`;
  `kb_ingest` implementiert, standardmäßig deaktiviert.
- **Belege:** Zeilenbereich plus bei PDFs `pages` (`from`/`to`), in der UI `S. 1764-1764`;
  Schema v2 migriert bestehende v1-Datenbanken automatisch.
- **UI:** read-only Website mit Dashboard als Landeseite (`/`, `/dashboard`), Status,
  Suche und Dokumentleser; gemeinsame responsive Shell mit lokalem CSS/JS,
  Light/Dark-Theme und mobiler Navigation.
- **Betrieb:** `status`/`doctor`/`probe`, Backup/Restore, Rebuild, Log-Rotation,
  Preflight/Preview.
- **Qualität:** IBM 160 Recall@10 **0,881** / MRR@10 **0,745**; Spring 30 1,000/0,903;
  Chunking-Regressionsset (29 Fragen) 0,966/**0,925**.
- **Chunking Phase 2:** WP1 aktiv (Seitenbereiche); WP2 **Multi-Heading-Split aktiv**
  (`kb.ingest.pdf-layout=true`, IBM 0,825/0,704 → 0,881/0,745); WP3 Budget 500 ohne
  Gewinn, nicht aktiviert ([PDF-Qualität](docs/PDF-QUALITY.md)).
- **Tests:** 329, 0 Fehler.

Details und Messwerte: [docs/SEARCH.md](docs/SEARCH.md), [PLAN.md](PLAN.md).

## Architektur in 60 Sekunden

```
Quellen → Spring Batch (discover/fetch/parse/chunk) → Derby (SoT)
                                                   ↘ Lucene (BM25 + HNSW)
MCP/UI  ← SearchService (RRF, Heading-Rerank, MMR) ←┘
```

- **Ein JVM-Prozess:** Embedded Derby verträgt nur einen Zugriff; Serve und Batch laufen
  nicht parallel auf demselben Datenverzeichnis.
- **Lucene ist ableitbar:** Jederzeit per `--kb.mode=rebuild-index` aus Derby neu baubar.
- **Kein XA:** Derby committet zuerst, Lucene wird per `PENDING`-Replay nachgezogen.
- **MCP liefert Belege:** keine generative Antwort im Server; das LLM formuliert.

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
  `/search`, `/document/{docId}`)
- MCP: `http://127.0.0.1:8080/mcp`
- Health: `http://127.0.0.1:8080/actuator/health`

Voraussetzungen: JDK 21, Maven 3.9+. Optional für Vektorsuche:
`scripts/download-model.sh` (~266 MB).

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
      configJson: '{"product":"db2","version":"11.5","lang":"en","recursive":true}'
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

Aktuelle Messung (IBM 160, Hybrid, Top-10): **Recall 0,881 / MRR 0,745**, p95 132 ms;
Spring 30: 1,000/0,903, p95 132 ms. Das Chunking-Regressionsset (29 Fragen zu Tabellen,
Code, Fehlercodes, mehrseitigen Abschnitten, Syntax und Headings) liegt bei
**0,966/0,925**, p95 184 ms. Der Spring-Rückgang gegenüber e5-small (0,933) ist ein
dokumentierter Tradeoff.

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
| `kb_search` | Suche mit Query, Top-K, Modus, Produkt/Sprache/Lizenz |
| `kb_get_document` | Dokument/Abschnitt vertiefen, Zitat auflösen |
| `kb_list_sources` | Quellen/Produkte entdecken |
| `kb_stats` | Dokumente, Chunks, Index, Embeddings, Quellen |
| `kb_health` | READY/DEGRADED/DOWN, Gründe, nächster Schritt |
| `kb_ingest` | Admin-Ingestion; nur bei `kb.admin.enabled=true` im `serve`-Modus |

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
| `backup` | Derby-Backup (Daemon gestoppt) |
| `eval` | Golden-Set gegen Live-Index messen |
| `stdio` | MCP über stdin/stdout |
| `status`, `doctor` | Zustand, Gründe, Diagnose |
| `retry-failed` | `FAILED` → `PENDING` |
| `preflight`, `preview` | Quelle read-only testen, Chunks ansehen |
| `init`, `connect`, `probe` | Onboarding, Client-Snippets, Health |

Vollständige Tabelle inklusive Exit-Codes: [docs/USAGE.md](docs/USAGE.md#modi).

## Konfiguration

Maßgeblich ist [`application.yml`](src/main/resources/application.yml). Wichtige Werte:

```yaml
kb:
  home: ./data
  embedding:
    enabled: true
    model: multilingual-e5-base
    dim: 768
  search:
    mmr-lambda: 0.9
    heading-vector-boost: 3.0   # IBM-only; 0 = aus
  ingest:
    chunk-tokens: 350
    drop-boilerplate: true      # IBM-TOC/Notices/Index/Preface auslassen
    pdf-layout: true            # Multi-Heading-Split; Default, IBM 0,881/0,745
  rerank:
    enabled: false              # Cross-Encoder, gemessen negativ
  preflight:
    limit: 5
    preview-chunks: 3
```

Vollständige Referenz: [PLAN.md §9](PLAN.md#9-konfiguration),
[docs/SEARCH.md](docs/SEARCH.md).

## Betrieb

```bash
curl http://127.0.0.1:8080/actuator/health
java -jar target/kb.jar --kb.mode=status
java -jar target/kb.jar --kb.mode=doctor
```

Health prüft Derby, Lucene-Reader, Watermark und Chunk-Zahlen. Bei Drift:
`--kb.mode=rebuild-index`. Backup ohne Lucene; nach Restore den Index neu bauen.

Runbook, Backup/Restore-Drill, Logs: [docs/OPERATIONS.md](docs/OPERATIONS.md).

## Entwicklung

```bash
mvn test
mvn package
```

329 Tests, In-Memory-Derby, Modell-Smoke-Tests skippen ohne Modelldateien. Projektstruktur,
neue Connectoren/Parser, Schema-Migration und Phase-2-A/B: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Bekannte Grenzen

- Vektorsuche braucht einen manuellen Modell-Download; ohne Modell bleibt BM25.
- Cross-Encoder ist gemessen negativ und deaktiviert.
- IBM Live-Docs drosseln; PDF-Weg ist für Bulk-Importe stabiler.
- Confluence: REST v1, keine Anhänge/Bilder/Kommentare; exotische Makros werden entfernt.
- AsciiDoc-Includes/Partials werden nicht aufgelöst; Git nur per HTTPS.
- Spring-MRR 0,903 statt 0,933 mit e5-small (bewusster Tradeoff).
- PDF-Layout ist Default (`kb.ingest.pdf-layout=true`); der Multi-Heading-Split füllt
  zuvor leere Abschnitte und hebt IBM 160 auf 0,881/0,745. Der frühere
  Single-Heading-Split war flach (0,911 → 0,910); Budget 500 ebenfalls ohne Gewinn
  (0,911 → 0,911), Default bleibt 350. Analyse: [docs/PDF-QUALITY.md](docs/PDF-QUALITY.md).
- Kein Scheduler im Prozess; Ingestion über `batch` oder guarded `kb_ingest`.
- Keine Admin-UI, kein `jpackage`; die vorhandene Website ist read-only.

## Lizenz- und Texthinweise

IBM-Texte sind urheberrechtlich geschützt. Quellen mit `licenseTag: IBM_COPYRIGHT` nur
intern nutzen, nicht weitergeben. Takedown: Quelle deaktivieren, Dokument auf `DELETED`
setzen, Index neu bauen.

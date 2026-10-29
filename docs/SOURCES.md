# Quellen und Connectoren

**Bezug:** [Dokumentations-Hub](README.md) · [USAGE.md](USAGE.md) · [PLAN.md §6.3](../PLAN.md#63-quellen-connectoren)

## Übersicht

| Quelle | `kind` | Zugriff | Änderungserkennung | Lizenz/Use-Case |
|---|---|---|---|---|
| Git-Repository | `GIT_REPO` | JGit-Clone über HTTPS | Commit + Content-Hash | öffentliche Repos, z. B. Spring Docs (Apache-2.0) |
| HTML-Verzeichnis | `HTML_DIR` | lokales Dateisystem | Content-Hash | interne Handbücher, IBM Offline-Export |
| PDF-Verzeichnis | `PDF_DIR` | lokales Dateisystem | Content-Hash | IBM-PDFs, interne Handbücher |
| Confluence | `CONFLUENCE` | REST v1 | CQL/Conditional GET + ID-Sweep | interne Spaces, PAT/Basic |
| IBM Docs | `IBM_DOCS` | Sitemap + HTML | `lastmod`/HTTP-Validatoren | öffentliche IBM-Doku, Bot-Regeln beachten |

Quellen werden unter `kb.sources[]` registriert. Eine Quelle ist eindeutig über
`(kind, name)`. Derby ist zur Laufzeit die Wahrheit; YAML dient dem Bootstrap. Laufzeit-
Änderungen an einer bestehenden Quelle werden beim nächsten Start **nicht** überschrieben.

## Gemeinsame Felder

```yaml
kb:
  sources:
    - kind: PDF_DIR
      name: ibm-db2
      baseUri: /srv/kb/ibm/db2
      licenseTag: IBM_COPYRIGHT
      enabled: true
      configJson: >-
        {"product":"db2-luw","version":"11.5","lang":"en","recursive":true}
```

| Feld | Pflicht | Bedeutung |
|---|---|---|
| `kind` | ja | `GIT_REPO`, `HTML_DIR`, `PDF_DIR`, `CONFLUENCE`, `IBM_DOCS` |
| `name` | ja | stabiler Name, z. B. `ibm-db2`; wird von `--kb.source` verwendet |
| `baseUri` | ja | Verzeichnis, Repo-URL oder Confluence-Basis |
| `licenseTag` | ja | `APACHE2`, `IBM_COPYRIGHT`, `COMPANY_INTERNAL`, … |
| `enabled` | nein | Default `true`; deaktivierte Quellen werden nicht ingestiert |
| `configJson` | nein | quellenspezifische Optionen (Produkt, Sprache, Auth-Referenz) |

`configJson` enthält **keine Secrets**. Tokens kommen aus Environment/Systemproperties.

## Git-Repository

```yaml
- kind: GIT_REPO
  name: spring-boot-docs
  baseUri: https://github.com/spring-projects/spring-boot
  licenseTag: APACHE2
  configJson: >-
    {"ref":"main","subdir":"documentation/spring-boot-docs/src/docs/antora",
     "includeGlob":"*.adoc","product":"spring-boot","lang":"en"}
```

| Feld | Default | Bedeutung |
|---|---|---|
| `ref` | `main` | Branch oder Tag |
| `subdir` | `""` | Unterverzeichnis im Repo |
| `includeGlob` | `*` | Glob gegen Dateiname; mit `/` gegen Repo-Pfad |
| `excludeGlob` | `""` | Ausschluss-Glob |
| `shallow` | `true` | Shallow Clone/Fetch |
| `update` | `true` | `false` = vorhandenen Checkout offline nutzen |

Der Checkout liegt unter `data/repos/<kind>-<name>`. Bei `update=true` werden neue Commits
übernommen; im Repo gelöschte Dateien werden als `DELETED` erkannt. Standardmäßig
übersprungen: `partials`, `examples`, `attachments`, `assets`, `.git`, `node_modules`,
`build`, `target`.

**Grenze:** Antora-Includes (`include-code::`, `partial$...`) werden nicht aufgelöst. Die
Seitentexte werden vollständig indexiert, eingebundene Code-Snippets fehlen. Für präzise
Code-Fragen wäre ein Include-Resolver oder Asciidoctor nötig.

## Versionen pinnen

Branch-Refs wie `main` oder `6.0.x` wandern mit jedem Upstream-Commit. Ein Ingest zu einem
anderen Zeitpunkt liefert damit andere Texte, obwohl sich `version` im `configJson` nicht
ändert — der Korpus driftet still. Release-Tags sind unveränderlich und machen den Korpus
reproduzierbar.

Beispiel (Spring, geprüfte Tags in `examples/`):

| Quelle | `ref` | `version` |
|---|---|---|
| `spring-boot-docs` | `v4.0.9` | `4.0` |
| `spring-batch-docs` | `v6.0.6` | `6.0` |

`ref` darf Branch **oder** Tag sein. Der Connector klont shallow direkt auf den Tag
(leichtgewichtige und annotierte Tags) und aktualisiert vorhandene Checkouts per
Fetch/Reset; ein verschobener Tag wird dabei überschrieben. `subdir`, `includeGlob` und
`excludeGlob` bleiben unverändert.

### Neue Quelle / frische Installation

`ref` und `version` im YAML setzen (Vorlage: `examples/spring-boot-docs.yml`) und die
Quelle normal starten. `SourceRegistrar` legt die Zeile an, weil sie noch nicht existiert:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=batch --kb.full-rescan=true
```

`init` legt nur das Home-Layout und die Config-Vorlage an, keine Quelldatensätze.

### Bestehende Quelle umstellen

`kb.sources[]` ist **Bootstrap-only**: existiert `(kind, name)` bereits in Derby, werden
YAML-Änderungen an dieser Quelle ignoriert (Log: „keeping the Derby row as authoritative“).
Zwei Wege:

1. **Admin-UI** (empfohlen): `KB_ADMIN_ENABLED=true`, Quelle bearbeiten, `ref`/`version`
   im `configJson` ändern. `kind` und `name` sind unveränderlich.
2. **Neuer Quellenname** (z. B. `spring-boot-docs-409`), wenn die Historie getrennt bleiben
   soll; die alte Quelle danach deaktivieren oder ihre Dokumente auf `DELETED` setzen.

Danach neu einlesen. Ein Parser-/Chunker-Wechsel ist nicht nötig, aber der Full-Rescan
umgeht den SHA-256-Skip und schreibt das geänderte `version` in die Dokumente:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=batch --kb.source=spring-boot-docs --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8
```

Der Lock gilt pro `KB_HOME`: `serve` vorher stoppen.

### Prüfen

- `kb_list_sources` zeigt pro Quelle `versions`, z. B. `["4.0"]`, sortiert. Gemischte
  Listen wie `["11.5","12"]` sind ein Drift-Hinweis. `kb_stats` enthält dasselbe Feld.
- `--kb.mode=doctor` prüft Derby/Lucene-Konsistenz (Exit 0 = READY, 1 = DEGRADED,
  2 = DOWN).
- `--kb.mode=preview --kb.source=<name> --kb.limit=2` zeigt die ersten Chunks des
  gepinnten Stands, ohne zu schreiben.

### Fehlende IBM-Handbücher (Operator-Input nötig)

Die PDFs liegen nicht im Repo und werden von hier nicht beschafft. Für einen vollständigen
IBM-Korpus fehlen laut Korpusabgleich:

- [ ] z/OS JCL Reference
- [ ] CICS Messages & Codes
- [ ] DB2 Utilities
- [ ] COBOL Language Reference (v6.4)

Beschaffung über den lizenzierten IBM-Zugang, Ablage unter `data/ibm/<produkt>/`,
Registrierung als `PDF_DIR` mit `licenseTag: IBM_COPYRIGHT`; keine Weitergabe.

## HTML- und PDF-Verzeichnisse

```yaml
- kind: PDF_DIR
  name: interne-pdfs
  baseUri: /srv/handbuecher/pdf
  licenseTag: COMPANY_INTERNAL
  configJson: '{"product":"internal","version":"2026","lang":"de","recursive":true}'
```

- `recursive` liest Unterverzeichnisse.
- PDF: PDFBox 3, `setSortByPosition(true)`; Outline/Bookmarks werden zum Heading-Pfad,
  sonst `Page N`. Scans mit < 100 Zeichen/Seite werden ohne OCR übersprungen.
- HTML: jsoup mit Selektor `article`, `main`, `[role=main]`; Boilerplate wird entfernt.
- Optional: Sidecar `<datei>.meta.json` überschreibt `product`, `version`, `lang`; `title` dient als Fallback, wenn PDF-Metadaten bzw. HTML-Heading keinen Titel liefern.
- `licenseTag` wird gelesen, aber noch nicht auf jeden Kandidaten angewendet.

IBM-PDFs lassen sich mit `scripts/download-ibm-manuals.sh all` (oder `db2`, `cobol`,
`cics`, `zos`) nach `data/ibm/<produkt>/` laden und als `PDF_DIR` registrieren.
Für den Docker-Dokumentordner:

```bash
KB_HOME=./documents scripts/download-ibm-manuals.sh all
```

Das `zos`-Set enthält jetzt auch **Db2 12 for z/OS Codes** (SQLCODE-Katalog mit
`-904`, `-911`, `-913`, …). Ein Sidecar
`db2z_12_codesbook.pdf.meta.json` taggt es als `product=db2-zos`, `version=12`; der Titel
bleibt „Db2 12 for z/OS Codes“. Die neun Db2-V11.5-Manuals unter `data/ibm/db2/` tragen in
ihren `*.pdf.meta.json` `product=db2-luw`, `version=11.5`. Die Plattformtrennung lebt also
in den Sidecars; `product=db2` bleibt nur als Suchalias für beide Plattformen gültig
(siehe [SEARCH.md](SEARCH.md#filter)).

**Docker:** Host-Ordner read-only einbinden und den **Containerpfad** als `baseUri`
verwenden:

```yaml
volumes:
  - ./documents:/documents:ro
```

```yaml
- kind: PDF_DIR
  name: ibm-db2
  baseUri: /documents/ibm/db2
  licenseTag: IBM_COPYRIGHT
  configJson: '{"product":"db2-luw","version":"11.5","lang":"en","recursive":true}'
```

Vorlage: [`examples/ibm-manuals-docker.yml`](../examples/ibm-manuals-docker.yml).
Der Host-Pfad `./documents/ibm/db2` erscheint im Container als
`/documents/ibm/db2`; `/documents/ibm/db2` auf dem Host wäre falsch.

## Confluence Data Center/Server

```yaml
- kind: CONFLUENCE
  name: eng-handbuch
  baseUri: https://confluence.example.com/confluence
  licenseTag: COMPANY_INTERNAL
  configJson: >-
    {"spaceKey":"ENG","product":"internal","version":"2026","lang":"de",
     "auth":"bearer","tokenEnv":"CONFLUENCE_TOKEN","incremental":true}
```

| Feld | Default | Bedeutung |
|---|---|---|
| `spaceKey` | – | Space-Key (Pflicht) |
| `auth` | `bearer` | `bearer` (PAT), `basic`, `none` (anonym) |
| `username` | – | nur bei `basic`; sonst `CONFLUENCE_USER` |
| `tokenEnv` | `CONFLUENCE_TOKEN` | Env-Variable/Systemproperty mit dem Token |
| `incremental` | `true` | CQL `lastmodified` statt Vollscan |
| `cql` | – | zusätzlicher Filter, wird mit `AND (...)` angehängt |
| `pageSize` | `100` | API-Seitengröße (max. 1000) |

Verhalten:

- **Inkrementell:** CQL mit `lastmodified >= …` und einem Tag Überlappung; der Content-Hash
  entscheidet, ob wirklich neu indiziert wird.
- **Löschungen:** Jeder Lauf macht zusätzlich einen leichten ID-Sweep; fehlende IDs werden
  `DELETED`.
- **Vollscan:** `incremental:false` oder erster Lauf (`last_sync_at` leer).
- **Auth:** Tokens nur aus Env/Systemproperty, nie in Derby oder Logs.
- **Retry:** 429/5xx mit `Retry-After`/Backoff, maximal drei Versuche.
- **Format:** Code-Makros → `<pre>`, Info-/Panel-Makros → Prosa, Seitenlinks → Text.

Öffentliche Testinstanz: Apache-CWiki, Space `HTTPD` (~206 Seiten), Beispiel
`examples/confluence-public.yml`, `auth: none`. Kein Crawl; der Connector liest über die
API, gedrosselt durch das Batch-Commit-Intervall.

## IBM Docs und IBM-PDFs

**Empfohlen: PDFs.** Öffentliche IBM-PDFs herunterladen und als `PDF_DIR` registrieren.
Stabil, offline, keine Bot-Drosselung.

```bash
scripts/download-ibm-manuals.sh all
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch
```

**Alternativ: IBM Docs Sitemap.**

```yaml
- kind: IBM_DOCS
  name: ibm-db2
  baseUri: https://www.ibm.com/docs/en/db2/11.5.x
  licenseTag: IBM_COPYRIGHT
  configJson: >-
    {"sitemap":"https://www.ibm.com/docs/en/SSEPGG_11.5.0/0/sitemap.xml",
     "product":"db2-luw","version":"11.5","lang":"en",
     "maxPages":0,"requestDelayMs":1000,"incremental":true,
     "userAgent":"kb-ingest/1.0 (local knowledge base; contact: ops@example.org)"}
```

- IBM blockt Bots (403). Kein Umgehen; `contact:` in der User-Agent ist Pflicht.
- `maxPages` begrenzt nur den Fetch, nicht den ID-Sweep.
- Ohne `configJson.sitemap` wird bei passender `baseUri` eine Sitemap abgeleitet und geloggt.
- IBM Documentation Offline/EULA-Import und Redbooks-Import sind nicht automatisiert; ein
  extrahiertes `HTML_DIR` funktioniert.

Lizenz: IBM-Texte sind urheberrechtlich geschützt (`IBM_COPYRIGHT`), nur intern, keine
Weitergabe, Takedown über `status=DELETED` + Reindex.

## Änderungserkennung und Idempotenz

Reihenfolge: `ETag` → `Last-Modified` → `content_hash`.

- IBM Docs und Confluence senden `If-None-Match`/`If-Modified-Since`; HTTP 304 ⇒ kein
  Parsen, Dokument bleibt `ACTIVE`.
- Datei- und Git-Quellen vergleichen den SHA-256 des Inhalts.
- Unverändert ⇒ kein `rev`-Bump, kein Neu-Indexieren.
- Geändert ⇒ Abschnitte/Chunks werden in einer Transaktion ersetzt.
- Verschwunden ⇒ `DELETED`, Löschung aus Derby und Lucene.
- Confluence nutzt noch keine `version.number`; Löschungen kommen über den ID-Sweep.

## Vor dem Schreiben testen

```bash
# Discovery, Fetch, Parse, Chunk – ohne DB/Blob/Lucene-Schreibzugriff
java -jar target/kb.jar --kb.mode=preflight --kb.source=<name> --kb.limit=5

# Zusätzlich Heading, Zeilenbereich und Textanfang der ersten Chunks
java -jar target/kb.jar --kb.mode=preview --kb.source=<name> --kb.limit=2 --kb.preview-chunks=3
```

Unbekannte Quelle → Exit 2 mit klarer Meldung. Einzelne Parse-/Fetch-Fehler bleiben im
Report und brechen die übrigen Dokumente nicht ab.

## Fehlerbilder

| Symptom | Ursache / Lösung |
|---|---|
| `403` bei IBM | User-Agent ohne `contact:` oder Bot-Schutz; PDF-Weg nutzen. |
| `0 candidates` | `baseUri`/Glob/`recursive` prüfen; `preflight` zeigt die Discovery. |
| Confluence `401/403` | `auth`, `tokenEnv`, `username` prüfen; Token nur als Env. |
| PDF ohne Text | Scan ohne OCR; wird übersprungen. |
| Viele DELETED | `includeGlob`/`subdir`/`ref` prüfen; ID-Sweep hat Kandidaten verloren. |
| Ingest zu langsam | `preflight`/`preview` zum Testen; `max-parallel-fetches`, Commit-Intervall prüfen. |

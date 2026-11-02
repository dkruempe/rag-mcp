---
status: active
updated: 2026-11-01
supersedes: []
---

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

### `spring-boot-docs`: `main` → `v4.0.9`

`examples/spring-boot-docs.yml` pinnt `spring-boot-docs` bereits auf `v4.0.9`; die
bestehende Derby-Zeile kann aber noch `"ref":"main"` tragen, wenn die Quelle vor dem Pin
angelegt wurde. `spring-boot-howto` liest dagegen schon `v4.0.9`, sodass derselbe
Seitentitel aus zwei Ständen kommt (siehe [Duplikate](#duplikate)).

1. `serve` stoppen (Lock pro `KB_HOME`).
2. Admin-UI mit `KB_ADMIN_ENABLED=true` öffnen, Quelle `spring-boot-docs` bearbeiten und
   im `configJson` `"ref":"main"` durch `"ref":"v4.0.9"` ersetzen. `kind` und `name` sind
   unveränderlich.
3. Nur diese Quelle voll neu einlesen:

   ```bash
   KB_HOME=./data java -jar target/kb.jar \
     --kb.mode=batch --kb.source=spring-boot-docs --kb.full-rescan=true \
     --kb.embedding.threads=2 --kb.embedding.batch-size=8
   ```

4. Prüfen: `kb_list_sources` zeigt für `spring-boot-docs` und `spring-boot-howto`
   jeweils `["4.0"]`; danach den Duplikat-Report laufen lassen.

Eine Änderung an `examples/spring-boot-docs.yml` allein wirkt **nicht**: `kb.sources[]`
ist Bootstrap-only, und für eine vorhandene `(kind, name)`-Zeile bleibt Derby maßgeblich
(Log: „keeping the Derby row as authoritative"). Die YAML gilt nur für neue Installationen
und neue Quellennamen.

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

## Duplikate

Referenz- und How-to-Seiten tragen oft denselben Titel, etwa „AOT Cache" aus
`reference/pages/packaging/aot-cache.adoc` und `how-to/pages/aot-cache.adoc`. Der Report
ist read-only:

```bash
# serve vorher stoppen: der Lock gilt pro KB_HOME
KB_HOME=./data java -jar target/kb.jar --kb.mode=duplicate-report
```

Er gruppiert ACTIVE-Dokumente nach normalisiertem Titel (`LOWER(TRIM(title))`), listet pro
Duplikat ID, Titel, Quelle, Version, URI, Chunk-Anzahl und den Hash des ersten Chunks und
schreibt `${kb.home}/eval/duplicate-report.md`. Auf stdout stehen die Summen (Gruppen,
Dokumente, identische und abweichende Paare). Der Modus löscht und ändert nichts.

Regel nach der Sichtung:

- **Identischer Content-Hash** (erster Chunk gleich): Cross-Source-Dedup. Das
  version-gepinnte Dokument (`v4.0.9`) behalten, die `main`-Kopie entfernen.
- **Abweichender Content-Hash**: beide Texte prüfen, dann das version-gepinnte Dokument
  behalten und die `main`-Kopie nach Review entfernen.

„Entfernen" heißt `status=DISABLED` (Chunks bleiben) oder `DELETED`, danach
`--kb.mode=rebuild-index`. Der Report ist der Beleg: nichts ohne Report entfernen.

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
  sonst `Page N`. Scans mit < 100 Nicht-Whitespace-Zeichen/Seite werden ohne
  OCR übersprungen.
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

## Spring Boot: Anhang „Common Application Properties" und How-to-Guides

Beide Dokumentklassen fehlten im Spring-Boot-Korpus, obwohl `spring-boot-docs` aktiv war.
Zwei getrennte Ursachen:

1. **Discovery reichte nur in das Referenz-Modul.** `subdir` zeigte auf
   `.../antora/modules/reference/pages`; die How-to-Guides liegen in
   `.../modules/how-to/pages` und der Anhang in `.../modules/appendix/pages`. Beide
   Bäume wurden nie durchlaufen.
2. **Der Anhang ist im Repo nur ein Include-Host.** `application-properties/index.adoc`
   besteht aus `include::partial$configuration-properties/<bereich>.adoc[]`; diese
   Partials erzeugt der Spring-Boot-Build aus den Configuration-Metadata
   (`antoraContributions` in `documentation/spring-boot-docs/build.gradle`, Ziel
   `modules/appendix/partials/configuration-properties`). Sie sind nicht eingecheckt, und
   der AsciiDoc-Parser verwirft Includes bewusst (siehe „Grenze" im Git-Abschnitt). Ein
   Checkout enthält also weder die Tabellen noch die Partials — auch ein Include-Resolver
   würde nichts finden.

### Git-Quelle: Referenz + How-to

`examples/spring-boot-docs.yml` setzt die Wurzel auf `modules/` und wählt beide
`pages`-Bäume. Java-Globs matchen `**/` nicht auf ein leeres Verzeichnis; deshalb endet das
Muster auf `**` statt auf `**/*.adoc` (mit `**/*.adoc` fehlten die Seiten direkt unter
`pages/`, etwa `how-to/pages/index.adoc`):

```yaml
subdir: documentation/spring-boot-docs/src/docs/antora/modules
includeGlob: "**/{reference,how-to}/pages/**"
```

`partials/`, `examples/` und `assets/` bleiben über die Standard-Skip-Liste des
`GitRepositoryConnector` außen vor; der Include-Host `appendix/pages/application-properties`
wird vom Glob ebenfalls nicht erfasst und kommt über die HTML-Quelle (unten).

Die How-to-Seiten laufen durch denselben Parser wie die Referenz. Ihr Guide-Name steht im
Dokumenttitel (`= Properties and Configuration`), der Heading-Pfad lautet damit z. B.
`Properties and Configuration > Externalize the Configuration of SpringApplication`.

### Anhang: veröffentlichte HTML-Seite als `HTML_DIR`

```bash
# docs.spring.io liefert eine Seite pro Minor-Linie (4.0, nicht 4.0.9)
scripts/fetch-spring-boot-appendix.sh 4.0
# -> data/spring-boot-appendix/application-properties.html (+ .meta.json)
```

Die Quelle steht in `examples/spring-boot-docs.yml`:

```yaml
- kind: HTML_DIR
  name: spring-boot-appendix
  baseUri: ./data/spring-boot-appendix      # = Ziel des Fetch-Skripts
  licenseTag: APACHE2
  configJson: '{"includeGlob":"*.html","product":"spring-boot","version":"4.0","lang":"en","recursive":false}'
```

Der Sidecar `application-properties.html.meta.json` pinnt Titel, Produkt, Version und
Sprache. **Grenze:** die Doku-Seite ist an die Minor-Linie gebunden (`/spring-boot/4.0/`),
während die Git-Quelle auf `v4.0.9` steht. Der Anhang folgt damit dem jeweils aktuellen
4.0.x-Stand und kann vom Tag abweichen; das Skript gibt die SHA-256-Summe aus. Nach einem
Versionswechsel in `examples/spring-boot-docs.yml` den Fetch wiederholen.

### Chunking-Regel für den Anhang

Der Anhang ist je Bereich (Data, Server, Web, …) **eine** Tabelle mit Hunderten Zeilen;
der Chunker behandelt Tabellen atomar. `PropertyTableSplitter` greift nur bei Tabellen,
deren erste Spalte `Name` heißt und deren Zellen zu mindestens 80 % wie Property-Keys
aussehen (`^[a-z][a-z0-9-]*(\.[a-z0-9*-]+)+$`) — IBM-Tabellen (z. B. SQLCODE-Kataloge)
bleiben unverändert ein Block.

- **Familie** = erste zwei Key-Segmente: `spring.datasource.url` und
  `spring.datasource.hikari.*` gehören zu `spring.datasource`; `server.servlet.*` ist eine
  eigene Familie.
- **Zeile = kleinste Einheit.** Key, Beschreibung und Default bleiben zusammen, auch wenn
  eine einzelne Zeile das Budget überschreitet.
- **Gruppengrenze = Familiengrenze.** Jede Gruppe wiederholt Kopf- und Trennzeile, ist also
  eine vollständige Markdown-Tabelle mit Spaltennamen. Eine Familie, die allein nicht ins
  Budget passt, wird gleichmäßig an Zeilengrenzen geteilt.
- **Kleine Familien teilen sich eine Gruppe** mit der Nachbarfamilie, solange das Budget
  reicht; so entstehen keine Fragment-Chunks. Der Heading-Pfad bleibt
  `Common Application Properties > Server Properties`.

Messung an der 4.0-Seite (1939 Property-Zeilen — 1933 Einzel-Keys plus 6 Sammelzeilen für
Pool-Properties wie `spring.datasource.hikari.*` —, 140 Familien, 19 Bereiche,
`chunk-tokens=350`): 212 Chunks — 211 Tabellen-Chunks + 1 Intro. Tokens: min 26, Median 280,
p90 334, max 674. 162 Chunks liegen zwischen 200 und 350 Tokens, 45 darunter (kleine
Familien bzw. Bereichsenden), 4 darüber (einzelne Zeilen mit sehr langer Beschreibung,
bewusst unteilbar). 190 der 211 Tabellen-Chunks enthalten genau eine Familie.

### Runbook (Neu-Ingest)

`serve` vorher stoppen: der Lock gilt pro `KB_HOME`.

```bash
# 0. Anhang holen (idempotent, überschreibt die Datei)
scripts/fetch-spring-boot-appendix.sh 4.0

# 1. Referenz + How-to neu einlesen
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=batch --kb.source=spring-boot-docs --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

# 2. Anhang erstmalig/aktualisiert einlesen
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=batch --kb.source=spring-boot-appendix --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

# 3. Prüfen
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
```

Wichtig:

- **Bestehende Quelle:** `kb.sources[]` ist Bootstrap-only. Für ein vorhandenes
  `spring-boot-docs` ignoriert der Start die YAML-Änderung an `subdir`/`includeGlob`
  („keeping the Derby row as authoritative"). Vor dem Lauf `configJson` in der Admin-UI
  aktualisieren (Kind/Name unveränderlich) oder eine neue Quelle (`spring-boot-docs-409`)
  anlegen und die alte deaktivieren. `spring-boot-appendix` ist neu und wird aus der YAML
  registriert.
- **Parser-/Chunker-Änderungen brauchen `--kb.full-rescan=true`.** `rebuild-index` nutzt
  gespeicherte Chunks und chunkt nicht neu; der Full-Rescan umgeht nur den SHA-256-Skip.
- Ohne vorherigen Fetch scheitert die Discovery von `spring-boot-appendix` mit
  „Source directory does not exist"; die Git-Quelle ist davon nicht betroffen.
- `--kb.mode=preview --kb.source=spring-boot-appendix --kb.limit=2 --kb.preview-chunks=3`
  zeigt Heading-Pfad und Chunkgrößen, ohne zu schreiben.

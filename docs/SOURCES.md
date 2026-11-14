---
status: active
updated: 2026-11-13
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
| Öffentliche Web-Doku | `PUBLIC_WEB` | Sitemap + HTML/PDF | `lastmod`/HTTP-Validatoren | öffentliche Doku-Sites, Bot-/Lizenzregeln beachten |

Quellen werden unter `kb.sources[]` registriert. **`name` ist global unique** und der
Schlüssel für `--kb.source`, Admin-Jobs, MCP (`kb_list_sources`, `kb_stats`) und Eval; die
Speicheridentität bleibt `(kind, name)`. Derby ist zur Laufzeit die Wahrheit; YAML dient dem
Bootstrap. Laufzeit-Änderungen an einer bestehenden Quelle werden beim nächsten Start
**nicht** überschrieben.

- Ein YAML-Eintrag, dessen `name` schon mit einem **anderen** `kind` existiert, wird mit
  WARN übersprungen („cannot be registered as … skipping application.yml entry“). Der
  vorhandene Datensatz bleibt unverändert.
- Die Admin-UI lehnt beim **Anlegen** jeden bereits vergebenen Namen ab, unabhängig vom
  `kind`; `kind` und `name` einer bestehenden Quelle sind unveränderlich.
- Altdaten mit doppeltem Namen lassen `findByName` mit „Source name '…' is not unique
  (ids …)“ scheitern. Bereinigung:
  [OPERATIONS.md § Quellen-Name bereinigen](OPERATIONS.md#quellen-name-bereinigen).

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
| `kind` | ja | `GIT_REPO`, `HTML_DIR`, `PDF_DIR`, `CONFLUENCE`, `IBM_DOCS`, `PUBLIC_WEB` |
| `name` | ja | global unique, z. B. `ibm-db2`; Schlüssel für `--kb.source`, Admin-Jobs, MCP und Eval |
| `baseUri` | ja | Verzeichnis, Repo-URL oder Confluence-Basis |
| `licenseTag` | ja | `APACHE2`, `IBM_COPYRIGHT`, `COMPANY_INTERNAL`, … |
| `enabled` | nein | Default `true`; deaktivierte Quellen werden nicht ingestiert |
| `configJson` | nein | quellenspezifische Optionen (Produkt, Sprache, Auth-Referenz) |

`configJson` enthält **keine Secrets**. Tokens kommen aus Environment/Systemproperties.

### Anzeige von `baseUri`

`baseUri` kann Userinfo, Tokens in der Query oder ein Fragment tragen (etwa bei
Git-Remotes). Öffentliche Ansichten zeigen deshalb nur Schema, Host, Port und Pfad:

- Dashboard (öffentlich) und die MCP-Tools `kb_list_sources`/`kb_stats` rendern
  `base_uri` über `UrlRedaction.safe` — **ohne** Userinfo, Query und Fragment.
- Die Admin-UI zeigt und speichert den vollständigen Wert; das Bearbeitungsformular darf
  ihn nicht redigiert zurückschreiben.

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
| `includeGlob` | `*` | Einzel-Glob (Fallback, solange `includeGlobs` leer ist) |
| `excludeGlob` | `""` | Einzel-Ausschluss (Fallback) |
| `includeGlobs` | `[]` | JSON-Array mehrerer Include-Globs; gewinnt über `includeGlob` |
| `excludeGlobs` | `[]` | JSON-Array mehrerer Exclude-Globs; gewinnt über `excludeGlob` |
| `shallow` | `true` | Shallow Clone/Fetch |
| `update` | `true` | `false` = vorhandenen Checkout offline nutzen |

Der Checkout liegt unter `data/repos/<kind>-<name>`. Bei `update=true` werden neue Commits
übernommen; im Repo gelöschte Dateien werden als `DELETED` erkannt. Standardmäßig
übersprungen: `partials`, `examples`, `attachments`, `assets`, `.git`, `node_modules`,
`build`, `target`.

**Glob-Semantik (Git):** Ein Glob mit `/` matcht den checkout-relativen Pfad **inklusive**
`subdir`; ein Glob ohne `/` matcht nur den Dateinamen. `*` bedeutet daher „jede Datei“, auch
verschachtelt. `includeGlobs`/`excludeGlobs` sind JSON-Arrays; die Singular-Felder bleiben
rückwärtskompatibel und gelten nur, solange die Liste leer ist. `excludeGlobs` verkleinert
den **Index**, nicht den Checkout.

**Markdown:** Der Parser liest YAML-Front-Matter; `title` wird als H1 ergänzt, wenn der Body
keine H1 enthält. Liquid-/Jekyll-Tags werden vorverarbeitet: Callouts, `details` und
`configuration` werden zu Markdown bzw. einem fenced `yaml`-Block, `include` und unbekannte
Tags entfernt. **Änderungen am Markdown-Parser ändern Chunk-Text und -Hashes:** bestehende
Markdown-Quellen brauchen danach `--kb.full-rescan=true`; `rebuild-index` parst nicht neu.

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
Fetch/Reset; ein verschobener Tag wird dabei überschrieben. `subdir`, `includeGlob(s)` und
`excludeGlob(s)` bleiben unverändert.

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
- `includeGlobs`/`excludeGlobs` (JSON-Arrays) filtern mehrere Muster; gematcht wird nur der
  **Dateiname**. Die Singular-Felder `includeGlob`/`excludeGlob` bleiben als Fallback.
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
| `userAgent` | `kb-ingest/1.0 (local knowledge base; contact: ops@example.org)` | `User-Agent` für alle Requests |

Verhalten:

- **Inkrementell:** CQL mit `lastmodified >= …` und einem Tag Überlappung; der Content-Hash
  entscheidet, ob wirklich neu indiziert wird.
- **Löschungen:** Jeder Lauf macht zusätzlich einen leichten ID-Sweep; fehlende IDs werden
  `DELETED`.
- **Vollscan:** `incremental:false` oder erster Lauf (`last_sync_at` leer).
- **Auth:** Tokens nur aus Env/Systemproperty, nie in Derby oder Logs.
- **Retry:** 429/5xx mit `Retry-After`/Backoff, maximal drei Versuche.
- **Format:** Code-Makros → `<pre>`, Info-/Panel-Makros → Prosa, Seitenlinks → Text.
- **HTTP-Grenzen:** Redirects werden manuell aufgelöst und nur **same-origin** verfolgt
  (maximal fünf Hops). `http`↔`https` zählt als Cross-Origin und wird abgewiesen, mit dem
  Hinweis, `baseUri` auf die HTTPS-URL zu setzen. Antwortkörper sind auf 64 MiB begrenzt,
  `Retry-After` wird auf höchstens 10 s (mindestens 100 ms) gekappt, und jeder Request
  trägt den konfigurierten `User-Agent`.
- **Keine Secrets in Meldungen:** Skip-Gründe und Exceptions enthalten nur die redigierte
  URL (ohne Userinfo, Query-String und Fragment) und nie den Antwortkörper.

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

### PDF-Sets und Hash-Pinning

`scripts/download-ibm-manuals.sh <set>` lädt nach `$KB_HOME/ibm/<set>/` und akzeptiert
`all|hlasm|db2|cobol|cics|zos`. Für HLASM und die MVS-Assembler-Services:

| Set | Quelle | `product`/`version` | Dokumente |
|---|---|---|---|
| `hlasm` | `ibm-hlasm` | `hlasm`/`1.6` | HLASM Language Reference (SC26-4940), Programmer's Guide (SC26-4941), General Information (GC26-4943), Toolkit Feature User's Guide (GC26-8710) |
| `zos` | `ibm-zos` | `zos`/`3.1` | zusätzlich MVS Assembler Services Guide (SA23-1368, z/OS 3.2) |

- Die HLASM-PDFs tragen Sidecars mit `product: hlasm`, `version: 1.6`. Der Band
  `ieaa600_v3r2.pdf` bleibt in der Quelle `ibm-zos`; sein Sidecar
  `ieaa600_v3r2.pdf.meta.json` setzt `{"product":"zos","version":"3.2"}` und überschreibt
  damit die Versionsangabe der Quelle. Die Suche nach dem Assembler-Services-Band läuft
  daher mit `product: zos` plus Titel-/Versionsprüfung, nicht mit `product: hlasm`.
- IBM veröffentlicht für diese PDFs keine Prüfsummen. `scripts/ibm-pdf-sha256.txt` pinnt
  deshalb jede verwaltete Datei (TOFU: Titel und Seitenzahl nach dem ersten Download
  geprüft, dann SHA-256 festgehalten, eingecheckt). Das Skript prüft **auch vorhandene
  Dateien** gegen den Pin und bricht bei einer Abweichung ab; eine Datei ohne Pin wird als
  `unpinned` gemeldet und muss nach Prüfung eingetragen werden.
- Seitenzahlen der HLASM-Bände: Language Reference 426, Programmer's Guide 630,
  General Information 104, Toolkit Feature User's Guide 364; MVS Assembler Services
  Guide 542. Titel und Seitenzahlen werden beim Download mit PDFBox geprüft.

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
- **Globs:** `includeGlob`/`includeGlobs` und `excludeGlob(s)` gelten jetzt auch für
  `IBM_DOCS`-URL-Pfade (vorher ignoriert); gematcht wird der Pfad **ohne** führenden `/`,
  etwa `docs/en/db2/11.5.x`. Ein bestehender IBM-Eintrag mit Pfad-Glob kann die Auswahl
  dadurch verengen. Einträge, die nur wegen Origin/Scheme/Host verworfen werden, bleiben in
  `allExternalIds` und werden beim ID-Sweep **nicht** gelöscht.

Lizenz: IBM-Texte sind urheberrechtlich geschützt (`IBM_COPYRIGHT`), nur intern, keine
Weitergabe, Takedown über `status=DELETED` + Reindex.

## Öffentliche Web-Doku (`PUBLIC_WEB`)

Sitemap-basierte HTML-/PDF-Doku ohne Git-Repository. `configJson.sitemap` ist **Pflicht**;
ein Sitemap-Index oder ein Urlset wird akzeptiert, höchstens zwei Ebenen tief.

```yaml
- kind: PUBLIC_WEB
  name: public-docs
  baseUri: https://docs.example.com
  licenseTag: COMPANY_INTERNAL
  configJson: >-
    {"sitemap":"https://docs.example.com/sitemap.xml",
     "product":"public-docs","version":"current","lang":"en",
     "includeGlobs":["docs/**","guides/**"],"excludeGlobs":["docs/archive/**"],
     "requestDelayMs":1000,
     "userAgent":"kb-ingest/1.0 (contact: docs-ops@example.com)"}
```

| Feld | Default | Bedeutung |
|---|---|---|
| `sitemap` | – | Sitemap-URL(s), Pflicht |
| `includeGlobs`/`excludeGlobs` | `[]` | Glob-Listen gegen den URL-Pfad |
| `incremental` | `true` | nutzt `lastmod` aus dem Sitemap (ab dem zweiten Lauf) |
| `maxPages` | `0` | begrenzt nur den Fetch, nicht den ID-Sweep |
| `requestDelayMs` | `1000` | Pause zwischen Requests |
| `userAgent` | `kb-ingest/1.0 (local knowledge base; contact: ops@example.org)` | muss einen Kontakt nennen |
| `mainSelector` | `main, article, [role=main], body` | HTML-Extraktion |
| `product`/`version`/`lang` | – | Metadaten der Dokumente |

- **Glob-Semantik:** gematcht wird der URL-Pfad **ohne** führenden `/` und ohne
  abschließende `/`; `integrations/**` matcht also `integrations/mqtt/`. Ein Glob ohne `/`
  matcht das letzte Pfadsegment. Query-Strings werden für den Glob-Vergleich ignoriert.
- **Verzeichnis-URLs:** Ein Glob, der auf `/**` endet, matcht auch sein eigenes
  Verzeichnis: `docs/**` matcht den Pfad `docs` (also `.../docs/`). Es gibt **keine**
  synthetische `<pfad>/index`-Variante. Ein blankes `index` bleibt segmentgebunden und
  matcht keine Verzeichnis-URL. `docs/**` deckt damit `.../docs/` und `.../docs/mqtt/` ab.
- **MIME:** `.pdf` → PDF, `.html`/`.htm`/endungslos (auch URLs, die auf `/` enden) → HTML;
  andere Endungen werden übersprungen, damit JSON/XML nie im HTML-Parser landet.
- **Löschungen:** Die Globs filtern Kandidaten **und** `allExternalIds`. Wird die Auswahl
  später verengt, fallen zuvor ingestierte URLs aus der ID-Menge und werden beim nächsten
  Lauf mit ID-Sweep (vollständig oder partiell) `DELETED`.
- **Fetch-Sicherheitsgrenzen:** Nur URLs auf dem Origin der konfigurierten Sitemap bzw.
  `baseUri` werden geladen; Scheme, Host (case-insensitiv, `www.`-unabhängig) und
  effektiver Port werden vor dem Vergleich normalisiert. Cross-Origin-`<loc>`-Einträge
  werden mit WARN übersprungen, ihre External ID bleibt aber in der Löschmenge, damit ein
  bereits ingestiertes Dokument erhalten bleibt. Eine Cross-Origin-Kind-Sitemap wird
  ebenfalls mit WARN übersprungen, ist aber ein **unvollständiger Walk**: das Ergebnis ist
  partiell ohne ID-Sweep, weil eine nie gelesene Sitemap verschwundene Seiten enthalten
  könnte. Redirects werden manuell aufgelöst und nur **same-origin** verfolgt (maximal
  fünf Hops), ein cross-origin-Ziel bricht den Request ab. Andere Schemes als `http`/`https`
  werden abgelehnt; literale private/loopback/link-local/site-local, Multicast- und
  IPv6-Unique-Local-Hosts werden verweigert, außer der Operator hat genau diesen Origin
  konfiguriert (lokale Spiegel, Tests).
- **Abgebrochene Sitemap-Walks:** Mehr als 100 Sitemaps, mehr als zwei Ebenen oder eine
  verworfene Cross-Origin-Kind-Sitemap brechen den Walk mit WARN ab. Das Ergebnis ist eine
  **partielle** Discovery ohne ID-Sweep, es wird also nichts gelöscht; das gilt für
  `PUBLIC_WEB` und `IBM_DOCS`.
- **Antwortgrößen:** Der Body wird beim Lesen begrenzt — 16 MiB pro Sitemap, 64 MiB pro
  Dokument; eine Überschreitung bricht mit `ConnectorException` ab, statt den Body
  vollständig zu puffern. `Retry-After` aus 429/5xx wird auf höchstens 10 s gekappt.
- **Leere Auswahl:** Liefert die Sitemap nach `includeGlobs`/`excludeGlobs` keine einzige
  ingestierbare URL, schlägt der Lauf mit `ConnectorException` fehl. Ein leeres
  ID-Set erreicht den ID-Sweep nie, damit keine Massenlöschung entsteht.
- Bot-Regeln und Lizenz beachten: `requestDelayMs` nicht auf 0 setzen, echten Kontakt im
  `userAgent` nennen und `licenseTag` passend zur Site setzen.
- Vorlage: [`examples/public-web.yml`](../examples/public-web.yml). Sie trägt
  `licenseTag: UNKNOWN` nur als **Platzhalter**; vor dem Ingest echter Inhalte durch die
  tatsächliche Lizenz der Site ersetzen.

## Home Assistant

`home-assistant/home-assistant.io` liegt als Markdown-Quelle vor. Der Branch `current` hat
keine Release-Tags; `version: current` dokumentiert die bewusste Drift.

```yaml
- kind: GIT_REPO
  name: home-assistant-docs
  baseUri: https://github.com/home-assistant/home-assistant.io.git
  licenseTag: CC-BY-NC-SA-4.0
  configJson: >-
    {"ref":"current","subdir":"source","product":"home-assistant","version":"current",
     "lang":"en","shallow":true,
     "includeGlobs":["source/*.markdown","source/**/*.markdown","source/*.md","source/**/*.md"],
     "excludeGlobs":["source/_posts/**","source/changelogs/**","source/_includes/**",
     "source/_data/**","source/_layouts/**","source/_templates/**",
     "source/_integrations/_integration_docs_template.markdown"]}
```

```bash
# serve vorher stoppen: der Lock gilt pro KB_HOME
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/home-assistant-docs.yml \
  --kb.mode=batch --kb.source=home-assistant-docs --kb.full-rescan=true
```

- **Lizenz:** CC BY-NC-SA 4.0 (Attribution, nicht kommerziell). Attribution und
  Lizenzhinweis erhalten; die Quelle nur non-commercial betreiben.
- **Größe:** flacher Checkout ~620 MB, davon ~482 MB `source/images`. `excludeGlobs`
  verkleinert den Index, **nicht** den Checkout: JGit 7.8 hat keinen Sparse-Checkout.
- **Include-Grenze:** Jekyll-`{% include %}`-Fragmente werden entfernt. Setup-Schritte, die
  nur in `source/_includes/…` stehen, können im indexierten Text fehlen.
- **Parser-Änderungen brauchen einen Full-Rescan:** CRLF-Front-Matter,
  Listen-Fortsetzungen und Inline-Tags (`{% … %}`) verändern Chunk-Text und -Hashes;
  bestehende Markdown-Quellen brauchen danach `--kb.full-rescan=true`. `rebuild-index`
  parst nicht neu.
- **Scope:** Produktfilter `home-assistant`, Label „Home Assistant“ und Auto-Scope sind
  verfügbar; der Query-Pfad bleibt der Default-/Nicht-IBM-Pfad.
- Vorlage: [`examples/home-assistant-docs.yml`](../examples/home-assistant-docs.yml).

## Änderungserkennung und Idempotenz

Reihenfolge: `ETag` → `Last-Modified` → `content_hash`.

- IBM Docs, öffentliche Web-Doku und Confluence senden `If-None-Match`/`If-Modified-Since`;
  HTTP 304 ⇒ kein Parsen, Dokument bleibt `ACTIVE`.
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
| Viele DELETED | `includeGlob(s)`/`subdir`/`ref` prüfen; ID-Sweep hat Kandidaten verloren. |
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

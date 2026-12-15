---
status: active
updated: 2026-12-11
supersedes: []
---

# Per-Produkt-Rankingprofile in der GUI

Ziel: Ranking-Einstellungen (AND/OR, Fusion, Phasen-Schalter, Anker) pro Produkt in der
Admin-Oberfläche bearbeiten, ohne `application.yml` zu ändern und ohne Neustart. Die
bestehenden Defaults bleiben unverändert; ein Profil wirkt nur für sein Produkt.

## Goal

Ein Admin kann unter **Admin → Ranking** ein Produkt auswählen, die effektiven Werte sehen
(Herkunft: global / YAML / Datenbank), ein Profil speichern, einzelne Ranking-Phasen für
dieses Produkt aus- oder einschalten und das Profil wieder auf die YAML-/Global-Defaults
zurücksetzen. Die Änderung wirkt beim nächsten Suchrequest, ohne Neustart, und nur für
dieses Produkt (inkl. `db2`-Alias). Ein Eval-Lauf für das Produkt ist aus der Oberfläche
heraus startbar.

## Non-goals

- Keine Änderung der Default-Ranking-Reihenfolge und keine automatische Optimierung.
- Keine Per-Dokument-Overrides (nur pro Produkt).
- Kein zweiter Suchpfad, kein neues Retrieval-Modell, keine Änderung an MCP-Schemas.
- Keine Änderung an Answerability, Ingestion, Chunking, Embeddings oder Eval-Metriken.
- Keine Freigabe beliebiger `kb.search.*`-Globals aus der GUI; nur die kuratierte
  Produkt-Matrix unten.

## Current state

### Was schon existiert

- **Per-Produkt-Profil in YAML:** `kb.products.<name>` mit `bm25-operator` (AND/OR),
  `rrf-bm25-weight`, `max-chunks-per-doc`, `anchors[]`, `canonical-rules[]`
  (`KbProperties.ProductProfile`, `KbProperties.java:2120-2201`; Beispiel
  `application.yml:374-465`; Doku `docs/USAGE.md:660-694`).
- **Auflösung zur Suchzeit:** `ProductProfiles.find` liest `properties.getProducts()` und
  matcht über `ProductScope.appliesToScope` (`ProductProfiles.java:24-37`); der Operator
  wird in `LuceneSearchIndex.operatorFor` angewendet (`LuceneSearchIndex.java:273-287`),
  der BM25-Gewicht in `SearchWeights.bm25Weight` (`SearchWeights.java:18-34`), der
  Chunk-Cap in `LuceneSearchIndex.maxChunksPerDoc` (`LuceneSearchIndex.java:844-849`),
  Anker in `LuceneQueryFactory.applyConfiguredAnchors`
  (`LuceneQueryFactory.java:687-721`), Canonical Rules in `QueryExpander`
  (`QueryExpander.java:243-263`).
- **DB-autoritativ über YAML** ist das Muster für Quellen: `SourceRegistrar` akzeptiert
  YAML nur beim ersten Anlegen, danach gewinnt Derby (`SourceRegistrar.java:16-20,45-56`).
- **Schema-Migrationen:** `CURRENT_SCHEMA_VERSION = 8`, append-only `MigrationStep`-Liste
  (`DatabaseBootstrap.java:38,145-163`), idempotente Tabellen-Vorlage
  `ensureMetricSnapshotTable` (`DatabaseBootstrap.java:394-422`), frische DB aus
  `db/schema.sql` (`schema.sql:176-194`).
- **Admin-Schreibmuster:** `POST /api/admin/...` + Request-Record + Service-Validierung
  (`AdminApiController.java:148-158`), `IllegalArgumentException` → 400
  (`ApiExceptionHandler.java:19-24`), Audit `AdminAudit.record`
  (`AdminAudit.java:13-23`), CSRF/Rollen in `AdminSecurityConfiguration.java:50-90`.
- **React-Admin-Muster:** Route/Nav/Title (`App.tsx:62-64,122`,
  `AdminShell.tsx:6-31`, `TitleManager.tsx:20`), editierbare Seite
  `AdminSourceFormPage.tsx:55-97,147-249`, API-Client `apiPost`/`apiGet`
  (`client.ts:90-153`), Typen in `types/api.ts`.
- **Eval-Infrastruktur:** Produktabdeckung im Eval Lab
  (`AdminEvalService.productCoverage`, `AdminEvalService.java:130-184`), Eval-Gates
  `scripts/eval-gate.sh` und `answerability-gate.sh`, Korpus-Fingerprint
  (`docs/SEARCH.md:154,653-698`).

### Was fehlt

- **Keine schreibbare Settings-API:** `/api/admin/settings` ist GET-only und liest
  `KbProperties` (`AdminApiController.java:209-227`); die Seite sagt ausdrücklich
  „change configuration outside the UI“ (`AdminSettingsPage.tsx:59-63`).
- **Kein Hot-Reload:** `KbProperties` wird beim Start gebunden; nichts lädt Konfiguration
  zur Laufzeit neu (einzige Ausnahme: Glossary-TTL,
  `QueryExpander.java:403-461`).
- **Keine Per-Produkt-Anzeige in der GUI:** Settings zeigt nur globale Werte; die
  YAML-Profile sind unsichtbar.
- **Nicht alle Phasen sind pro Produkt schaltbar.** Heute global bzw. gar nicht:
  Heading-Token-Rerank (IBM, immer an, `LuceneSearchIndex.java:537-539,613-619`),
  Heading-Vektor-Boost (`heading-vector-boost=0`, `:868-882`), Table-Branch
  (`table-branch-enabled`, `TableBranchPolicy.java:15-26`), Table-Boost
  (`LuceneBoostPolicy.java:56-87`), MMR (`mmr-lambda`, gelesen in `LuceneSearchIndex.java:652`, angewendet in `MmrDiversifier.java:143,216`),
  Cross-Encoder (`kb.rerank.products`, `CrossEncoderReranker.java:156-171`),
  Passage-Rerank (`kb.search.passage-rerank.enabled/products`,
  `PassageReranker.java:54-80`), Vektor-Gewicht (`rrf-vector-weight`,
  `LuceneSearchIndex.java:861-866`).
- **Kein Config-Generation-Cache-Invalidieren:** `SearchResultCache` hängt an der
  Index-Generation, nicht an Ranking-Config (`SearchResultCache.java:77-133`); ein
  gespeichertes Profil würde sonst bis zum nächsten Ingest/Neustart nicht greifen.

### Phasen- und Knopf-Matrix (Ist)

| Phase | Owner | Globaler Schalter | Pro Produkt heute | Abschaltbar heute |
|---|---|---|---|---|
| BM25-Operator | `LuceneSearchIndex.operatorFor` | eingebaut je Produkt, `ProductProfile.bm25Operator` | ja (YAML) | nein (AND/OR) |
| BM25-Gewicht (RRF) | `SearchWeights.bm25Weight` | `rrf-bm25-weight*`, `rrf-bm25-weights` | ja (YAML) | Gewicht 0 |
| Vektor-Gewicht (RRF) | `LuceneSearchIndex` | `rrf-vector-weight*` | nein | global 0 |
| KNN-Branch | `LuceneSearchIndex` | `embedding.enabled` | nein | nur global |
| Table-Branch | `TableBranchPolicy` | `table-branch-enabled`, `table-branch-weight*` | nein | global/Weight 0 |
| Table-Boost | `LuceneBoostPolicy` | `table-boost`, Allowlist, Query-Terme | nur Allowlist | global 0 |
| Lexical Anchor | `LuceneSearchIndex` | kein Schalter | nein | nein (nur unscoped) |
| RRF | `RrfFusion` | `rrf-k`, Gewichte | teils | Gewicht 0 |
| Heading-Token-Rerank | `HeadingTokenRerank` | kein Schalter (IBM) | nein | nein |
| Heading-Vektor-Rerank | `LuceneSearchIndex` | `heading-vector-boost` (Default 14.0) | nein | global 0 |
| Doc-Authority | `LuceneBoostPolicy` | `doc-authority-boost` | nein | global 0 |
| Navigation/Appendix | `LuceneBoostPolicy` | `navigation-penalty`, `appendix-penalty` | nein | global 0 |
| MMR | `MmrDiversifier` | `mmr-lambda` | nein | λ=1 (Diversität aus, Cap bleibt) |
| Chunk-Cap | `LuceneSearchIndex` | `max-chunks-per-doc*` | ja (YAML) | nein |
| Cross-Encoder | `CrossEncoderReranker` | `rerank.enabled/products/top-n` | nur Allowlist | global aus/Allowlist |
| Passage-Rerank | `PassageReranker` | `passage-rerank.*` | nur Allowlist | global aus |
| Canonical Rules | `QueryExpander` | `glossary-enabled` | ja (Profil) | global aus |
| Anker | `LuceneQueryFactory` | – | ja (Profil) | Regeln leer |

## Constraints

- **Ein Prozess pro `KB_HOME`**, eine Suchmaschine; keine zweite Config-Quelle im
  Suchpfad (`AGENTS.md`).
- **Schema nur append-only:** neuer `MigrationStep` am Ende, `CURRENT_SCHEMA_VERSION`
  erhöhen; keine bestehenden Schritte ändern (`AGENTS.md`).
- **Keine Ranking-Änderung ohne Messung:** `docs/DEVELOPMENT.md:420-423`,
  `AGENTS.md`; Eval-Gates und Korpus-Fingerprint beachten.
- **Admin-Sicherheit:** POST + CSRF, `ROLE_ADMIN`, Audit, keine Secrets/Stacktraces im
  Response (`AdminSecurityConfiguration.java`, `ApiExceptionHandler.java`).
- **Derby und H2** müssen beide funktionieren; `JdbcClient` + `CLOB`-Muster.
- **Keine Mutation von `KbProperties` pro Request.** Ein Profil wird einmal pro Suche
  aufgelöst; die Auflösung muss thread-safe und allokationsarm sein.
- **Defaults bleiben byte-identisch**, solange kein Profil gespeichert ist.

## Approach

### 1. Profilmodell erweitern, aber kuratiert

`KbProperties.ProductProfile` bleibt das Domänenmodell und bekommt zusätzlich nullable
Felder (null = global erben). Neue Felder nur für Phasen, die pro Produkt sinnvoll sind:

- `rrfVectorWeight` (Double)
- `tableBranchEnabled` (Boolean), `tableBranchWeight` (Double), `tableBoost` (Double)
- `headingTokenRerank` (Boolean), `headingVectorBoost` (Double)
- `mmrLambda` (Double) — `1.0` schaltet die Diversität ab; der Per-Dokument-Cap bleibt
  aktiv. Die UI zeigt dafür einen Schalter „MMR-Diversität“, der auf 1.0 abbildet; es
  gibt kein separates `mmrEnabled`-Feld.
- `crossEncoderEnabled` (Boolean), `crossEncoderTopN` (Integer)
- `passageRerankEnabled` (Boolean)
- `tableBoostQueryTerms` (List<String>) — optionales Intent-Gate für den
  produkt-spezifischen Table-Boost
- `docAuthorityBoost`, `navigationPenalty`, `appendixPenalty` (Double)

Nicht pro Produkt: `rrfK`, `minLexicalOverlap`, `glossaryEnabled`, `autoScope`,
`autoCorrect`, `snippetTokens`, `identifierBoost`-Feinheiten. Diese bleiben globale
Config; die GUI zeigt sie read-only mit Verweis auf `application.yml`. Der Lexical Anchor
hat gar keinen Konfigurationsschalter (fest in `LuceneSearchIndex.java:520-528`, nur
unscoped); er wird nicht als Schalter angeboten.

Tri-State-Semantik: `null` erbt, `true/false` overridet, Zahlen `null` erben.
Für global ausgeschaltete Phasen (Passage-Rerank, Cross-Encoder) kann ein Profil die
Phase für sein Produkt **einschalten**; dafür wird die Modellverfügbarkeit von der
Enable-Entscheidung getrennt (`CrossEncoderReranker.available()` prüft heute beides
zusammen, `CrossEncoderReranker.java:41-42`; `SearchService` gatet Passage-Rerank auf
`passage-rerank.enabled`, `SearchService.java:401-404`). Beide Stellen werden in Wave 3
auf das Effektivprofil umgestellt. Ein Profil, das eine global ausgeschaltete Phase
einschaltet, muss auch den Startup-Warmup erfassen; die konkrete Reihenfolge steht in
Abschnitt 3 (`InitializingBean` + `@DependsOn`, kein `ApplicationRunner`).
`deep` behält seine dokumentierte Semantik (erzwingt
die Passage-Kaskade) — das Profil kann sie für `deep` nicht abschalten, nur für `hybrid`;
das wird in der UI als Hinweis angezeigt.

**Feldsemantik und Vererbung:** Ein DB-Profil ist feldweise sparse. Fehlt ein Feld, gilt
der YAML-Wert, dann der globale Default. `anchors` und `canonicalRules` sind atomar: Ist
die Liste im DB-Profil vorhanden, ersetzt sie die YAML-Liste vollständig; fehlt sie,
bleibt die YAML-Liste. Entscheidend ist die **Feldpräsenz**, nicht ein leerer Wert:
`ProductProfile` initialisiert beide Listen mit `new ArrayList<>()` und seine Setter
wandeln `null` in eine leere Liste (`KbProperties.java:2135-2136,2191-2201`). Der Codec
liest deshalb in ein eigenes `RankingProfilePayload` mit nullbaren Listen und prüft
`JsonNode.has(...)`; erst danach wird auf `ProductProfile` gemappt. Die UI lädt immer die
effektive Liste und speichert sie nur, wenn der Admin sie bearbeitet. Damit löscht ein
einzelner Phasen-Schalter keine gemessenen Maven-/Docker-Anker. Ein Test speichert genau
einen Toggle und prüft, dass Anker und Regeln aus `application.yml` erhalten bleiben.

### 2. Persistenz: neue Tabelle `ranking_profile` (Schema v9)

`ranking_profile(product PK, profile_json CLOB, rev BIGINT, updated_at TIMESTAMP,
updated_by VARCHAR(128))` plus Index auf `updated_at`. Der gespeicherte Key ist
normalisiert (`ProductScope.normalize`, lowercase); Schreiben und Lookup normalisieren
beide, damit Derby/H2 mit ihrem case-sensitiven PK nicht auseinanderlaufen. JSON mit
`version: 1`, geparst in `RankingProfilePayload` (Jackson, `FAIL_ON_UNKNOWN_PROPERTIES`,
Größenlimit), damit Tippfehler nicht still ignoriert werden. Repository im Muster von
`JdbcSourceRepository`/`JdbcMetricSnapshotRepository`; Upsert mit `rev` für optimistische
Konkurrenz.

**Vorrang (YAML-Verhalten bleibt exakt erhalten):**

Die YAML-Auswahl bleibt die heutige: `ProductProfiles.find` nimmt den ersten Eintrag,
für den `ProductScope.appliesToScope(key, requestProduct)` gilt
(`ProductScope.java:148-159`). Das ist symmetrisch (`db2` gilt für Plattformen, ein
Plattformprofil gilt für den `db2`-Alias) und wird nicht verändert.

Ein DB-Profil wird als **Overlay** auf diese YAML-Auswahl angewendet:

1. YAML-Profil wie heute auswählen (oder leer, wenn keins passt).
2. DB-Zeile mit derselben Auswahlregel suchen: exakter Key zuerst, sonst
   `appliesToScope`; bei mehreren Treffern für einen `db2`-Request stabile Reihenfolge
   `db2-luw`, dann `db2-zos` (die UI warnt).
3. Nicht-null-Felder der DB-Zeile überschreiben das YAML-Profil; Listen ersetzen die
   YAML-Liste atomar; fehlende DB-Felder bleiben YAML/global.
4. Danach `rrf-bm25-weights`/`max-chunks-per-doc-by-product`, dann globaler Default.

Damit ändert sich für eine Installation **ohne DB-Zeile** nichts, auch nicht bei einem
`db2`-Request mit einem `db2-luw`-YAML-Profil. Ein Upgrade-Test mit genau diesem Fall
ist Pflicht. Kein automatischer Import der YAML-Profile beim Upgrade. Die Oberfläche
zeigt die effektiven Werte und die Herkunft; „Auf YAML zurücksetzen“ löscht die
DB-Zeile. Die UI warnt, wenn ein `db2`-Overlay neben Plattformprofilen existiert, und
zeigt, welches Profil für welchen Request greift.

### 3. Auflösung und Hot-Reload ohne `KbProperties`-Mutation

Neuer Bean `RankingProfileResolver`; `ProductProfiles` bleibt eine **statische, reine
Hilfsklasse** (kein Spring-Bean):

- `RankingProfileResolver` hält einen `volatile` Immutable-Snapshot
  `Map<String, EffectiveProductProfile>`, aufgebaut aus YAML + DB-Zeilen beim Start und
  nach jedem Save/Reset;
- `EffectiveProductProfile` ist unveränderlich und enthält die aufgelösten Werte
  (Operator, Gewichte, Phasen, Cap, Anker, Regeln) inklusive Herkunft für die UI;
- `ProductProfiles` behält seine statischen Auswahlfunktionen und bekommt Overloads,
  die ein `EffectiveProductProfile`/eine Map entgegennehmen; der Resolver nutzt sie.
  Produktion (`LuceneSearchIndex`, `SearchService`, `QueryExpander`,
  `LuceneQueryFactory`, `LuceneBoostPolicy`, Reranker) injiziert den Resolver.
  `SearchWeights`/`TableBranchPolicy` erhalten `EffectiveProductProfile`-Overloads; nur
  diese **statischen Helper** behalten ihre alten Signaturen für Tests. Die
  Spring-Beans (`LuceneSearchIndex`, `QueryExpander`, Reranker) bekommen den Resolver
  über einen **optionalen Setter** (`@Autowired(required=false)`); der bestehende
  Konstruktor bleibt für Tests und läuft ohne Resolver auf dem bisherigen YAML-Pfad.
  Damit bleibt Spring eindeutig und die ~50 Test-Konstruktionen müssen nicht
  umgebaut werden. Betroffene Tests für die neuen Effektivpfade: `LuceneSearchIndexTest`,
  `LuceneSearchIndexAnnRecallTest`, `SearchServiceTest`, `PassageRerankSearchTest`,
  `CrossEncoderRerankerTest`, `PassageRerankerTest`, `EmbeddingServiceQueryCacheTest`,
  `ModeRunnerTest`, `LuceneQueryFactoryTest`, `QueryExpanderTest`,
  `ProductProfilesTest`;
- **Auflösungsregel:** YAML-Auswahl wie heute, DB-Overlay wie in Abschnitt 2;
  unscoped-Requests nutzen ausschließlich globale Defaults; MCP erbt dasselbe Verhalten
  ohne Schemaänderung;
- **Revision, Reload und Cache:** `SearchService` hält eine monotone `rankingRevision`.
  `SearchResultCache.Key` und der In-Flight-Key enthalten diese Revision
  (`SearchResultCache.java:30`; In-Flight-Key in `SearchService.java:90,308-310`).
  Die Event-Klasse `RankingProfileChangedEvent`, die Listener und die Revision
  entstehen bereits in Wave 3. **Der `RankingProfileResolver` selbst hört ebenfalls auf
  das Event und baut seinen Snapshot neu auf** (`reload()`), nicht nur `SearchService`;
  Wave 4 publiziert das Event nach dem Commit. Der `SearchService`-Listener erhöht die
  Revision und ruft `clear()`. Damit kann ein vor dem Save gestarteter Request weder den
  Cache noch einen nach dem Save gestarteten Request mit dem alten Ergebnis bedienen.
  Ein Test prüft Reload und Save-dann-Suche;
- **Startup:** Der Snapshot wird im `RankingProfileResolver` als `InitializingBean`
  (`afterPropertiesSet`) mit `@DependsOn("databaseBootstrap")` aufgebaut, nicht in einem
  `ApplicationRunner`: `EmbeddingWarmup` ist heute ein `@Component` mit
  `@PostConstruct warmUp()` (`EmbeddingWarmup.java:21-25,42-43`); ein Runner liefe
  später, `@Order` auf einem Nicht-Runner wäre wirkungslos. `EmbeddingWarmup` erhält
  `@DependsOn("rankingProfileResolver")`, damit der Snapshot vor dem Warmup existiert.
  Die Enable-Entscheidung in `EmbeddingWarmup.warmUp()` (`EmbeddingWarmup.java:56-62`)
  nutzt das Effektivprofil statt nur `properties.getRerank().isEnabled()`; sonst würde
  ein Profil eine global ausgeschaltete Phase nicht warm bekommen.
  `DatabaseBootstrap` ist ebenfalls `InitializingBean` (`DatabaseBootstrap.java:32-71`).
  Eine fehlende Tabelle oder eine defekte Zeile wird protokolliert und übersprungen;
  YAML/Global bleiben aktiv.

`doctor`/`ConfigDiagnostics` meldet defekte DB-Zeilen: Der Resolver exponiert
`parseErrors()`, `ModeRunner.printConfigFindings` hängt sie an die Ausgabe an (heute
statisch und DB-frei, `ConfigDiagnostics.java:39-49`, `ModeRunner.java:306-313`). Ein
kaputtes Profil darf `serve` nicht verhindern.

### 4. API und Validierung

Neue Endpunkte unter `/api/admin/ranking` (POST-Konvention, CSRF, Audit):

- `GET /api/admin/ranking` — Produktliste (aktive Dokumente, Eval-Abdeckung, effektives
  Profil, Herkunft, `rev`), plus YAML-/Global-Defaults und Validierungsfehler. Die
  Eval-Abdeckung kommt aus `AdminEvalService.productCoverage()`, das `IOException`
  wirft (`AdminEvalService.java:135`); der Endpunkt fängt das und liefert die
  Produktliste mit `coverageError` statt eines 500.
- `POST /api/admin/ranking/profiles` — Profil speichern (`product`, `profile`,
  `expectedRev`); 400 bei ungültigen Werten, 409 bei Rev-Konflikt.
- `POST /api/admin/ranking/profiles/reset` — `{product}` im Body; DB-Zeile löschen,
  YAML/Global wiederherstellen (idempotent, 200 auch ohne Zeile). Der Produktname steht
  nicht im Pfad, damit Sonderzeichen keine URL-/Pfadprobleme erzeugen.
- Eine Preview-API ist **nicht** Teil dieses Plans; Messungen laufen über den Eval Lab.

**Sparse-Payload:** Die UI sendet nur die vom Admin geänderten Felder. Nicht gesendete
oder `null`-Felder erben YAML/global; Listen werden nur gesendet, wenn sie bearbeitet
wurden. Der Server speichert exakt diese Overrides. Ein Test ändert nur einen
Skalar-Toggle und prüft, dass die übrigen Felder weiter aus YAML/global kommen und die
YAML-Anker erhalten bleiben.

Validierung im Service (nicht im Controller): Operator nur AND/OR, Gewichte ≥ 0,
λ ∈ [0,1], TopN 1..50, `maxChunksPerDoc` null/0 = erben, Override ≥ 1, Produktname
getrimmt, 1..64 Zeichen, keine Steuerzeichen (Lookup case-insensitiv); keine
Kombination, die beide Retriever abschaltet; Table-Branch nicht mit `tableBoost > 0`
kombinieren (heute `TableBranchConfigGuard.java:25-34`, aber nur für Globals — die
Validierung prüft das **effektive** Profil); Cross-Encoder/Passage-Rerank dürfen ohne
Modell gespeichert werden, die UI markiert sie dann als „Modell fehlt“. Fehlermeldungen
ohne Interna; Audit `ranking.save`/`ranking.reset`. Rev-Konflikt → 409 über
`ResponseStatusException(HttpStatus.CONFLICT)` (`ApiExceptionHandler.java:39-46`).
Profil-JSON: `tools.jackson.databind` mit explizit
`enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)` (Jackson 3 ist default
tolerant), Größenlimit 64 KiB.

**Event nach Commit:** `AdminRankingService` schreibt die Zeile über die transaktionale
Repository-Methode und publiziert `RankingProfileChangedEvent` erst nach deren Rückkehr
(Commit ist dann abgeschlossen), nicht innerhalb der Transaktion. Der Listener in
`SearchService` ist ein normaler `@EventListener`; falls der Service später selbst
transaktional wird, muss er auf `@TransactionalEventListener(phase = AFTER_COMMIT)`
umgestellt werden. Ein Test speichert und sucht unmittelbar danach.

### 5. GUI

Neue Route `/admin/ranking` in der Nav-Gruppe „Quality“ (neben Evaluation Lab), Titel im
`TitleManager`. Die Seite:

- Produkttabelle: Produkt, aktive Dokumente, Eval-Sets/Fragen, effektive Quelle
  (Global/YAML/DB), `rev`, Aktion „Bearbeiten“.
- Editor in Karten/Abschnitten:
  1. **Query/BM25:** AND/OR, RRF-BM25-Gewicht, RRF-Vektor-Gewicht, Chunk-Cap.
  2. **Phasen:** Schalter für Table-Branch, Heading-Token, Heading-Vektor,
     MMR-Diversität, Cross-Encoder, Passage-Rerank; Werte (Boost, λ, TopN,
     Branch-Gewicht) nur sichtbar, wenn die Phase aktiv ist. „MMR-Diversität aus“ setzt
     `mmrLambda=1.0`; der Cap bleibt. Ein Vektor-Schalter existiert nicht, nur das
     RRF-Vektor-Gewicht (0 = kein Beitrag).
  3. **Anker:** wiederholbare Zeilen (`when`, `when-any`, `unless`, `text`, `term`,
     `title-boost`, `heading-boost`) — in Wave 5 vollständig editierbar.
  4. **Canonical Rules:** wiederholbare Zeilen (`when`, `when-any`, `unless`, `append`) —
     in Wave 5 vollständig editierbar.
- Provenienz-Badges und Diff gegen die YAML-/Global-Defaults; „Auf Defaults zurücksetzen“
  mit `ConfirmDialog`; Speichern mit `rev`-Konfliktbehandlung.
- Table-Boost: Ein Profil-Boost gilt nur für sein Produkt und **umgeht** die globalen
  `table-boost-products`; das optionale `tableBoostQueryTerms` des Profils ist das
  Intent-Gate. Ohne Profil-Boost bleiben die globalen Gates unverändert.
- Hinweis: „Ranking ist pro Produkt; es gibt keinen Per-Dokument-Override.“ Phasen, die
  für ein Produkt technisch nicht greifen (z. B. Heading-Token-Rerank außerhalb IBM),
  werden als „für dieses Produkt ohne Wirkung“ markiert statt einen falschen Schalter
  anzubieten.
- Link „Eval für dieses Produkt starten“ → Eval Lab mit vorbefülltem Produkt-Set (nutzt
  `AdminEvalService.productCoverage`).
- Settings-Seite bleibt read-only und verlinkt auf die neue Seite.

### 6. Eval-/Gate-Anbindung

Kein automatisches Gate im Save (die UI soll nicht blockieren), aber:

- Nach dem Speichern zeigt die Seite den Hinweis, dass eine Messung nötig ist, und den
  Link zum passenden Eval-Set.
- Ein optionaler „Vorher/Nachher vergleichen“-Flow nutzt vorhandene Reports aus
  `KB_HOME/eval/admin-*`; keine neue Vergleichs-Engine. Eine Preview-API ist nicht Teil
  des Plans.
- Release-Gates bleiben `scripts/eval-gate.sh`/`answerability-gate.sh`; die Doku nennt
  die Pflicht, nach einem Profil-Save zu messen.

## Work breakdown

| Welle | Inhalt | Dateien | Verifikation |
|---|---|---|---|
| 1 | Modell + JSON-Codec + Tabelle + Repository + Migration v9 (Derby/H2). Wave 1 fügt **alle** nullbaren Profilfelder hinzu, verdrahtet sie aber noch nicht. | `KbProperties` (`ProductProfile`), `RankingProfilePayload` (nullbare Listen), neuer `RankingProfileCodec` (`tools.jackson.databind`, explizit `FAIL_ON_UNKNOWN_PROPERTIES`), `RankingProfileRepository`/Jdbc, `DatabaseBootstrap`, `db/schema.sql`, `DatabaseBootstrapTest`, `H2BootstrapTest`, Repository-Tests | `mvn -B -ntp -Dtest=DatabaseBootstrapTest,H2BootstrapTest,RankingProfileRepositoryTest test` |
| 2 | `RankingProfileResolver` + `EffectiveProductProfile`; `ProductProfiles` bleibt statisch und bekommt Overloads; Resolver-Injektion; No-op-Gleichheit | `ProductProfiles`, `RankingProfileResolver`, `EffectiveProductProfile`, `SearchWeights`, `TableBranchPolicy`, `LuceneSearchIndex`, `LuceneQueryFactory`, `QueryExpander`, `ProductProfilesTest`, `LuceneSearchIndexTest`, `LuceneSearchIndexAnnRecallTest`, `SearchServiceTest`, `LuceneQueryFactoryTest`, `QueryExpanderTest` | `mvn -B -ntp -Dtest=ProductProfilesTest,LuceneSearchIndexTest,LuceneSearchIndexAnnRecallTest,SearchServiceTest,RrfFusionTest test` |
| 3 | Nur Verdrahtung der in Wave 1 angelegten Phase-Felder in den Phasenklassen; `SearchService.tableIntentDecision` und beide `TableBranchPolicy`-Aufrufe; Cache-Revision/Event/Resolver-Reload; effektive Guards; Warmup | `ProductProfile`, `LuceneSearchIndex`, `LuceneBoostPolicy`, `SearchService` (`:386`, `:544`, `:554-557`), `CrossEncoderReranker` (Modellverfügbarkeit + `enabledFor(profile)`; `appliesTo(product)` wird profilbewusst, damit Eval-Harness keine kontaminierte Baseline misst), `PassageReranker`, `TableBranchPolicy`, `SearchResultCache` (Key + In-Flight-Revision), `RankingProfileChangedEvent`, `HeadingTokenRerank`-Aufruf, `MmrDiversifier`-Aufruf, `EmbeddingWarmup`; Tests `CrossEncoderRerankerTest`, `PassageRerankerTest`, `PassageRerankSearchTest`, `EmbeddingServiceQueryCacheTest`, `ModeRunnerTest` | gezielte Phasentests + `mvn -B -ntp test` |
| 4 | Admin-Service/Controller + Validierung + Audit + Rev-Konflikt + Event nach Commit | `AdminRankingService` (publiziert nach Commit), `AdminApiController`, `ApiExceptionHandler` (nutzen), `AdminSecurityIntegrationTest` | MockMvc 401/403/400/409, Service-Tests, Save-dann-Suche-Test |
| 5 | React-Seite + Route/Nav/Title + API/Typen + E2E | `AdminRankingPage`, `api/admin.ts`, `types/api.ts`, `App.tsx`, `AdminShell`, `TitleManager`, `AdminSettingsPage` (Link), `frontend/tests/e2e/admin.spec.ts` | `npm run typecheck && npm run lint && npm test && npm run build && npm run test:e2e`; manuell mit Playwright MCP: Desktop + 375 px, Konsole, geänderte Interaktion, Screenshots |
| 6 | Eval-Link, Doku, Messung, Testzahlen | `AdminEvalsPage` (Link), `docs/USAGE.md`, `docs/FRONTEND_DEVELOPMENT.md`, `docs/SEARCH.md` (nur Messwerte), `docs/OPERATIONS.md`, `docs/UPGRADING.md`, `docs/ARCHITECTURE.md`, `docs/DEVELOPMENT.md`, `docs/README.md`, `AGENTS.md` (Regeln + Testzahl), `CHANGELOG.md`, `README.md` (Testzahl), `docs/plans/README.md` | `mvn -B -ntp verify`, `scripts/check-test-count.sh`, `scripts/check-docs.sh`, `scripts/check-anchors.sh`, Eval-Gates auf dem Host |

## Test strategy

- **Unit:** Codec (unbekannte Keys, Größenlimit), Resolver-Vorrang in allen
  `db2`/`db2-luw`/`db2-zos`-Kombinationen, feldweise Vererbung, atomare Listen,
  Effektivprofil, jedes neue Feld (Operator, Gewicht, Phase an/aus, λ, TopN, Cap).
- **Sparse-Save:** Ein Profil mit nur einem Toggle überschreibt keine YAML-Anker und
  keine Canonical Rules; die effektive Liste bleibt erhalten. Ein Skalar-Toggle macht
  nur dieses Feld DB-eigen; die übrigen Skalare erben weiter aus YAML/global.
- **No-op-Beweis:** Ein leeres Profil und ein Profil mit exakt den globalen Werten
  liefern identische Trefferreihenfolgen (bestehende Ranking-Tests + ein neuer
  Vergleichstest).
- **Cache/In-Flight:** Ein vor dem Save gestarteter Request darf weder den Cache noch
  einen nach dem Save gestarteten Request mit dem alten Ergebnis bedienen; die
  `rankingRevision` im Key wird geprüft. Save-dann-Suche prüft das Event nach Commit.
- **Integration:** Derby+H2-Repository, Migration v8→v9, Save/Reset, Rev-Konflikt,
  Start mit fehlender Tabelle und mit defekter Zeile, `doctor`-Diagnose; MockMvc
  Admin-Auth/CSRF.
- **Effektives Table-Gewicht:** Profil `tableBranchWeight` akzeptiert `null` (erben)
  oder `≥ 0`; `0` deaktiviert den Branch. `-1` ist nur der interne aufgelöste Sentinel
  „aus dem effektiven BM25-Gewicht ableiten“ und wird nicht als Payload-Wert akzeptiert.
  Der Service validiert die Kombination gegen das effektive `tableBoost`.
- **Phasenwirkung:** OR/AND (`LuceneSearchIndexTest:207`), RRF-Gewicht
  (`RrfFusionTest:36`), Table-Branch (`TableBranchPolicyTest` plus
  `SearchServiceTest` für `tableIntentDecision` bei global aus/Profil an), Heading
  (`HeadingTokenRerankTest`), Cross-Encoder (`CrossEncoderRerankerTest`), Passage
  (`PassageRerankSearchTest`), MMR (`MmrDiversifier`-Tests), Doc-Authority/Penalties
  (`DocumentAuthorityTest` und `LuceneSearchIndexTest:766`; ein neuer
  `LuceneBoostPolicy`-Test, weil die Klasse bisher keinen eigenen hat).
- **Scope-Isolation:** Nur das editierte Produkt ändert sich; andere Produkte/Unscoped
  bleiben gleich; `db2` deckt beide Plattformen nach der definierten Ordnung ab.
- **Upgrade-Alias:** Ein `db2`-Request mit einem bestehenden `db2-luw`-YAML-Profil und
  ohne DB-Zeile liefert vor und nach dem Upgrade dasselbe Ergebnis.
- **E2E:** Admin speichert ein Profil, sieht die effektiven Werte und die Herkunft,
  setzt zurück; CSRF/401; axe; zusätzlich Playwright-MCP-Prüfung Desktop/375 px.
- **Messung:** Nach Implementierung ein Profil mit einer Änderung auf dem Host messen:
  `scripts/eval-gate.sh`, `scripts/answerability-gate.sh`, optional `table-gate.sh`;
  Korpus-Fingerprint muss passen.

Befehle:

```bash
mvn -B -ntp test
mvn -B -ntp verify
mvn -B -ntp -Dtest=LuceneSearchIndexTest,SearchServiceTest,RrfFusionTest test
mvn -B -ntp -Dtest=DatabaseBootstrapTest,H2BootstrapTest test
cd frontend && npm run typecheck && npm run lint && npm test && npm run build && npm run test:e2e
scripts/check-test-count.sh
scripts/check-docs.sh
scripts/check-anchors.sh
```

## Risks

1. **Refactor-Blächenbrand:** `ProductProfiles` ist statisch und wird an vielen Stellen
   benutzt. Wave 2 bleibt mechanisch und testgetrieben; die Spring-Beans bekommen den
   Resolver per optionalem Setter, der bestehende Konstruktor bleibt für Tests. Nur die
   statischen Helper behalten Overloads. Kein Verhaltenswechsel vor Wave 3.
2. **Qualitätsregression durch Phasen-Schalter:** Ein Admin kann eine gemessene Phase
   abschalten. Gegenmittel: Defaults unverändert, Warnhinweise, Eval-Link, Gates,
   keine stillen Änderungen.
3. **Cache/In-Flight:** Ohne Revisionsschlüssel wirkt ein Save erst nach Neustart oder
   ein alter Request überschreibt das neue Ergebnis. Explizit testen.
4. **Alias-Schatten:** `db2` und `db2-luw`/`db2-zos` gleichzeitig; UI-Warnung und die
   totale Ordnung aus Abschnitt 2.
5. **Startup mit defekter DB-Zeile/fehlender Tabelle:** ignorieren + diagnostizieren,
   nicht abbrechen.
6. **Backup/Restore:** Profile liegen in Derby und reisen mit dem Backup; YAML nicht.
   Doku und Import-Hinweis nötig.
7. **Performance:** Snapshot-Lookup O(1), kein DB-Zugriff pro Suche; Speichern ist
   ein seltener Admin-Vorgang.
8. **Schema-Migration:** v9 muss idempotent sein und auf bestehenden H2/Derby-Homes
   laufen; Downgrade-Schutz bleibt; alle Doku-Stellen mit „Schema 8“ werden aktualisiert.
9. **Doku-Drift:** `AGENTS.md:128`, `docs/DEVELOPMENT.md:194`,
   `docs/OPERATIONS.md:424`, `docs/UPGRADING.md:59`, `docs/USAGE.md:81,86`,
   `docs/ARCHITECTURE.md:177`, `docs/README.md:105` nennen Schema 8; Wave 6 aktualisiert
   sie gemeinsam mit der v9-Zeile in `UPGRADING.md`. `CHANGELOG.md:250` ist eine
   historische Release-Notiz und wird nicht rückwirkend geändert; die neue Zeile kommt
   in den Unreleased-Abschnitt.

## Assumptions

- Die vorhandenen YAML-Profile (`maven`, `docker`, `clean-code`) bleiben als Fallback
  erhalten und werden nicht automatisch in die DB migriert. Prüfung: No-op-Test und ein
  Upgrade-Test mit bestehender YAML.
- `deep` erzwingt die Passage-Kaskade weiterhin; ein Produktprofil kann sie nur im
  `hybrid`-Modus abschalten. Prüfung: `SearchServiceTest` `deep`-Fall.
- Die YAML-Auswahl bleibt exakt das heutige `appliesToScope`-Verhalten; DB-Overlays
  ändern nur, was der Admin speichert. Prüfung: Upgrade-Alias-Test.
- Produktnamen werden getrimmt und case-insensitiv verglichen; erlaubt sind 1..64 Zeichen
  ohne Steuerzeichen, damit bestehende Sidecar-Produkte (auch mit Bindestrich/Punkt)
  funktionieren. Prüfung: Service-Test mit Groß-/Kleinschreibung und Leerzeichen.
- Die Admin-UI darf ohne separates Feature-Flag ausgeliefert werden, weil ohne
  DB-Zeile alles beim Alten bleibt.
- Listen (`anchors`, `canonicalRules`) sind atomar; die UI speichert sie nur, wenn sie
  bearbeitet wurden.

## Open questions

1. Soll ein Profil später auch die **KNN-Suche komplett überspringen** (nicht nur
   `rrfVectorWeight=0`)? (Entschieden für diesen Plan: nein; echtes Überspringen später,
   weil es Latenz und Kandidatenmenge ändert.)
2. Sollen Profile versioniert/historisiert werden (mehrere `rev`-Zeilen) oder reicht
   eine Zeile mit `rev` + Audit-Log? (Empfehlung: eine Zeile, Audit-Log; Historie später.)
3. Soll die optionale Preview-API später kommen? (Für diesen Plan ausgeschlossen;
   Messung über den Eval Lab.)

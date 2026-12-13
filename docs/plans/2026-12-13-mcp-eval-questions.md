---
status: active
updated: 2026-12-13
supersedes: []
---

# MCP-Eval-Fragen und Produktabdeckung

## Ziel
Ein MCP-Agent kann Eval-Sets inspizieren und validierte Gold-Fragen in **runtime-lokale**
Home-Sets unter `$KB_HOME/eval` ergänzen. Der Repo-Deliverable ist ein Satz neuer
`questions-<produkt>-coverage.yaml`-Fixtures, sodass jedes bekannte Produkt mindestens ein
Set mit `tune >= 10` und `validate >= 10` hat. Die bestehenden Benchmark-Sets und ihre
veröffentlichten Metriken bleiben unverändert.

## Nicht-Ziele
- Keine Änderung bestehender Sets (`questions-ibm.yaml`, `questions.yaml`,
  `questions-spring-batch.yaml`, `questions-<produkt>.yaml`).
- Kein LLM, keine automatische Qualitätsbewertung, kein Retrieval-/Ranking-Eingriff.
- Kein Löschen/Umbenennen/Reparieren über MCP; der Admin-Editor bleibt der Reparaturpfad.
- Keine Schema-Änderung, keine neue Dependency.
- Keine neuen Baseline-Metriken; die neuen Sets sind Coverage-only.

## Aktueller Stand (Audit 2026-12-13, `./data`, Default-Policy)
READY/EXPLORATORY: cics 23/20, db2-luw 24/29, cobol 19/13, zos 17/15, spring-boot 20/13.
BLOCKED/SMALL: clean-code 10/4, db2-zos max. 2/4, docker 10/7, gradle 8/5,
home-assistant 9/5, junit 5/7, kubernetes 4/9, maven 5/7, postgresql 9/10,
spring-batch 13/9, typescript 9/6. `hlasm` hat 4 Docs und 0 Fragen.
Docs: cics 8, clean-code 1, cobol 2, db2-luw 9, db2-zos 1, docker 300, gradle 338,
hlasm 4, home-assistant 3608, junit 65, kubernetes 189, maven 122, postgresql 1155,
spring-batch 63, spring-boot 118, typescript 37, zos 5.

MCP: sechs Read-Tools plus optional `kb_ingest`/`kb_ingest_status`
(`KbToolCatalog`). `AdminEvalSetService` schreibt `$KB_HOME/eval`;
`AdminEvalService.files()` listet Home/Dev/Bundled, `loadQuestions` ist privat;
`EvalFileResolver.resolve` kopiert Bundled-Dateien beim Lesen nach Home;
`EvalRunner.resolve` ist privat und akzeptiert Multi-Match-Titel. Die Repo-Sets liegen
gespiegelt in `src/main/resources/eval` und `src/test/resources/eval`.

## Constraints

### Flags, Surface, Manifest
- `kb.admin.eval-enabled` (Default false) schaltet `kb_eval_sets`/`kb_eval_questions`;
  `kb.admin.eval-write-enabled` (Default false, setzt eval-enabled voraus) schaltet
  `kb_eval_question_add`. Beide brauchen `kb.admin.enabled=true`. Der Write-Pfad ist nur
  verfügbar, wenn zusätzlich ein **nicht-leerer** `KB_MCP_TOKEN` konfiguriert ist.
- Surface-Matrix: admin off=6; admin only=6; admin+eval=8; admin+eval+write=9;
  admin+ingest=8; admin+eval+write+ingest=11. `KbToolCatalog` bekommt
  `Optional<AdminEvalTools>`; die drei Call-Sites (`KbToolCatalogContractTest`,
  `AdminIngestToolTest` Helper, Produktion) werden angepasst.
- `mcp-tools.json` bekommt die drei Tools mit `surface: "admin-eval"` (nicht `admin`,
  damit die exakte 8-Tool-Prüfung in
  `AdminIngestToolTest.checkedInManifestMatchesCatalogAnnotations` weiter gilt). Diesen
  Test um den Filter `surface != "admin-eval"` ergänzen und in Work-Item 1 nennen.
  `KbToolCatalogContractTest` prüft default=6 unverändert; `AdminEvalToolsTest` prüft die
  drei `admin-eval`-Einträge und alle vier Hints. Hints: sets/questions readOnly=true,
  destructive=false, idempotent=true, openWorld=false; add readOnly=false,
  destructive=false, idempotent=false, openWorld=false.

### Read-API und Resolver
- `AdminEvalService.questions(String name)` wird öffentlich (Wrapper um `loadQuestions`,
  Home→Dev→Bundled, ohne Copy) und **validiert den Namen** gegen
  `[A-Za-z0-9._-]+\.ya?ml` sowie gegen `/`, `\`, `..` vor jedem Resolve; Test für
  Path-Traversal. Read-Tools nutzen `AdminEvalService`, nicht `EvalFileResolver`; die
  Dev-Verzeichnis-Abhängigkeit (CWD) wird in `docs/USAGE.md` genannt.
- Neuer öffentlicher `EvalTargetResolver` (Paket `eval`, Konstruktor
  `SourceRepository, DocumentRepository`) mit
  `Resolution resolve(EvalQuestion question, boolean requireUnique)` und
  `Resolution(Set<Long> docIds, String reason)`:
  - `external_id` exakt, sonst eindeutiger Pfad-Suffix (wie heute);
  - `title_regex` `Pattern.find()`; `requireUnique=true` lehnt 0 und >1 aktive Docs ab;
  - `EvalRunner.resolve` delegiert mit `requireUnique=false` (Bestandsverhalten),
    `AdminEvalTools` und der Audit mit `true`.
  Der Resolver bekommt Tests für exakt/mehrdeutig/unbekannt; die Tool-/Audit-Validierung
  kann damit nicht von der Eval-Semantik abdriften.

### Write-Pfad
- `AdminEvalTools` schreibt nur Home-Sets. Ein Name, der als
  `ClassPathResource("eval/"+name)` existiert, ist **immer** read-only
  (`bundled_name_read_only`), auch wenn `EvalFileResolver` bereits eine Home-Kopie
  materialisiert hat (Optimizer/Admin-Lauf). Der Agent legt ein neues Home-Set an
  (`<name>-agent.yaml`) oder der Nutzer bearbeitet die Kopie im Admin-UI.
- Append: Home-Inhalt lesen, den neuen Frageblock **textuell** nach dem letzten
  Listeneintrag anhängen (Kommentare bleiben), dann `AdminEvalSetService.save(name,
  content)` (validiert via `EvalSetLoader`). Ein neues Set startet mit
  `version: 1\nquestions:\n` + Block. Kein Voll-Roundtrip des bestehenden YAML.
- Fragevalidierung: genau `external_id` oder `title_regex`, bekannte `source`, genau ein
  aktives Ziel-Dokument (`EvalTargetResolver.requireUnique=true`), keine doppelte ID,
  Namens-/Größenprüfung durch `AdminEvalSetService`.
- Audit über `AdminAudit` (`mcp-agent`, `optimizer.eval.question.add`,
  `<file>:<id>`, `ADDED`).

### Deliverable-Parität und Audit
- 12 neue Sets: clean-code, db2-zos, docker, gradle, hlasm, home-assistant, junit,
  kubernetes, maven, postgresql, spring-batch, typescript; je 20 Fragen.
- Die IDs werden **kuratiert**, nicht zufällig: der Generator wählt 10 IDs mit
  `EvalSplit.isTune(id, 42L) == true` und 10 mit `false` (Kandidaten-IDs iterieren), damit
  `tune=10/validate=10` exakt ist. `EvalSetCoverageTest` prüft über
  `OptimizerEligibility.evaluate(..., RankingOptimizationPolicy.defaults())`, nicht über
  eigene Arithmetik; Produktliste inkl. `db2`-Alias (18 Produkte).
- `EvalSetCoverageTest` lädt nur Dateien mit Top-Level `questions:` (kein
  `answerability-negatives.yaml`) aus `src/test/resources/eval`.
- Opt-in `EvalQuestionResolvabilityAuditTest` (`-Dkb.audit.eval=true`): nutzt den
  `EvalTargetResolver` mit den Live-JDBC-Repositories auf
  `jdbc:derby:./data/derby/kb;AUTO_SERVER=TRUE`, `serve` ist gestoppt (Ein-Prozess-Regel).
  Für jede Frage der 12 neuen Sets: `requireUnique=true`, kein Reason; d. h. jedes Ziel
  löst genau ein aktives Doc auf. Der Test ist nicht Teil des Default-CI.
- Einzel-Dokument-Produkte (clean-code, db2-zos) sind Coverage-only; die 20 Fragen nutzen
  unterschiedliche Section-/Heading-Varianten, die Doc-Ebene bleibt degeneriert. Das ist
  Risiko + Doku, kein Benchmark.

### Metriken und Doku
- Bestehende Sets und `docs/SOURCES.md`/`docs/SEARCH.md`-Zahlen bleiben unverändert; die
  12 Coverage-Sets werden dort als „coverage-only, nicht neu gemessen“ gelistet.
- Docs/Inventory: `src/main/resources/application.yml` (beide Flags),
  `docs/USAGE.md` (Agent-Workflow, Shadowing, kein Delete/Repair, Token-Pflicht),
  `docs/OPERATIONS.md` (Flag), `README.md` (Tool-Tabelle), `docs/MCP-TOOLS.md`
  (admin-eval-Surface + Hints), `docs/DEVELOPMENT.md` (Eval-Authoring),
  `CHANGELOG.md`, Testzahl in `README.md`/`AGENTS.md`.

## Ansatz
- `AdminEvalTools` (im `mcp`-Paket) mit den drei Tools; `KbToolCatalog` hängt es an.
- `AdminEvalService.questions` public; `EvalTargetResolver` shared; Write-Text-Append.
- Coverage-Daten aus den Audit-Dokumenten (external_id/Source/Titel; optional
  Section-Heading). 12 neue Sets, je 20 kuratierte Fragen; bestehende Sets unverändert.
- `EvalSetCoverageTest` + opt-in `EvalQuestionResolvabilityAuditTest` als Gates.

## Work breakdown
1. **MCP:** `AdminEvalService.questions` + Path-Test; `EvalTargetResolver` + Refactor
   `EvalRunner` + Tests; `AdminEvalTools` (read/add/validate/audit); Flags in
   `KbProperties.Admin` + `application.yml`; Token-Gate; `KbToolCatalog`-Konstruktor + die
   drei Call-Sites; `mcp-tools.json` (`surface: "admin-eval"`) + Manifest-Test-Filter;
   `docs/MCP-TOOLS.md`; Unit-Tests (Read/Write/Fehler/Annotationen/Surface-Matrix).
2. **Coverage:** 12 neue Sets in beiden Repo-Kopien; `EvalSetCoverageTest`;
   `EvalQuestionResolvabilityAuditTest` (opt-in, Live-DB); `check-eval-fixtures`.
3. **Doku/Verify:** die genannten Docs, `docs/SOURCES.md`/`docs/SEARCH.md`
   coverage-only, `mvn verify`, `scripts/mcp-contract.sh`, Doku-Gates, Reviewer,
   Test-Count.

## Test strategy
- Unit `AdminEvalTools`: Coverage, Filter, Add (gültig, unbekannte Source, Multi-Match,
  doppelte ID, Bundled-Name, deaktivierte Flags, Path-Traversal, Token-Pflicht),
  Annotationen/Manifest.
- Surface: 6/6/8/9/8/11; bestehende 6/8-Tests bleiben; Manifest-Test filtert
  `admin-eval`.
- Coverage: `EvalSetCoverageTest` 18 Produkte via `OptimizerEligibility`.
- Resolvability: opt-in Audit live-DB, `requireUnique` für alle 240 Fragen.
- Commands: `mvn -B -ntp verify`, `scripts/mcp-contract.sh`,
  `scripts/check-eval-fixtures.sh`, `scripts/check-docs.sh`,
  `scripts/check-test-count.sh`, opt-in Audit.

## Risiken
- Coverage-Gold ist kein Qualitätsbenchmark; die Optimierer-Gates bleiben aktiv.
- Einzel-Dokument-Sets sind auf Doc-Ebene degeneriert; `minScoreGain` kann eine Empfehlung
  verhindern. Sie sind Coverage-only; echte Fragen können später ergänzt werden.
- Home-Sets shadowen Bundled-Sets dauerhaft; Bundled-Namen sind über MCP read-only, das
  Admin-UI bleibt der Reparaturpfad.
- Token-lose Loopback-Instanzen exponieren den Write-Pfad nicht; der Read-Pfad bleibt
  flag-gated.
- MCP kann nur anhängen; ein Tippfehler im Repo-Fixture wird im Admin-Editor korrigiert.

## Annahmen
- Die Audit-Dokumente (external_id/Source/Titel) sind stabil; der Resolver validiert sie
  gegen den aktiven Index.
- Der Nutzer setzt `KB_ADMIN_ENABLED`, `KB_ADMIN_EVAL_ENABLED` und für Writes
  `KB_ADMIN_EVAL_WRITE_ENABLED` sowie einen MCP-Token; Defaults bleiben read-only.
- Die 12 Coverage-Sets genügen dem „theoretisch laufen“-Ziel; die bestehenden Benchmarks
  bleiben unverändert.

## Offene Fragen
- Keine blockierenden. Batch-Add wird bewusst nicht umgesetzt; die Sets werden nicht als
  exploratory markiert (10/10 ist eligible; die UI zeigt exploratory unabhängig).

## Nachtrag 2026-12-13: kanonische Sets erweitert
Nach der Abnahme wurde entschieden, nicht nur additive Coverage-Sets zu liefern: die
kanonischen Produkt-Sets wurden ebenfalls auf 10/10 gebracht (52 Fragen in zehn Sets,
Split per `EvalSplit.isTune(id, 42)`, Ziele gegen den Live-Korpus geprüft,
`EvalQuestionResolvabilityAuditTest` um diese Sets erweitert). Damit weicht dieser Nachtrag
bewusst von den ursprünglichen Nicht-Zielen „keine Änderung bestehender Sets“ ab. Die
Recall-/MRR-Werte in `docs/SOURCES.md` und `docs/SEARCH.md` wurden **nicht** neu gemessen
und sind dort als Vor-Erweiterungs-Baseline markiert. `db2-zos` und `hlasm` bleiben auf ihre
Coverage-Sets angewiesen; `questions-ibm.yaml` wurde nicht angefasst.

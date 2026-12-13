---
status: active
updated: 2026-12-13
supersedes: []
---

# Ranking-Optimierer: Assistent mit Statistik-Graphen und Richtlinien

Ziel: Ein lokaler Assistent optimiert die Ranking-Einstellungen **pro Produkt** messbar nach
Qualität und Performance. Er bekommt eine Richtlinie (Policy), nutzt die vorhandenen
Eval- und Query-Log-Metriken, zeigt Kandidaten und Empfehlungen als Graphen und wendet
nichts ohne ausdrückliche Freigabe an.

## Goal

Ein Admin wählt unter **Admin → Ranking → Optimieren** ein Produkt, ein Eval-Set und eine
Richtlinie. Der Assistent führt einen begrenzten, reproduzierbaren Suchlauf aus, bewertet
jeden Kandidaten gegen Qualitäts- und Latenz-Grenzen, zeigt die Kandidaten als Scatter-,
Delta- und Tabellenansicht und schlägt höchstens ein Profil vor. „Anwenden“ schreibt
dieses Profil als normales `ranking_profile`-Override; „Verwerfen“ lässt den Bestand
unverändert. Ohne Freigabe ändert sich nichts.

## Non-goals

- Kein externer LLM-/Cloud-Dienst, kein Netzwerkaufruf. Der Assistent ist deterministisch
  und lokal; Erklärungen sind aus Metriken und Regeln erzeugt.
- Kein automatisches Anwenden, kein Auto-Rollback im laufenden Suchbetrieb.
- Keine Per-Dokument-Optimierung und keine Änderung an Ingestion, Chunking, Embeddings,
  Answerability-Algorithmus oder MCP-Schemas.
- Keine freie Generierung von Ankern/Canonical Rules in v1; sie dürfen manuell im Profil
  stehen, werden aber nicht erfunden.
- Keine Änderung der Default-Ranking-Reihenfolge ohne gespeichertes Profil.

## Current state

### Rankingprofile und Eval

- Per-Produkt-Profile existieren als sparse DB-Override über YAML/Global
  (`ranking_profile`, Schema 9): `RankingProfileResolver.java:49-120`,
  `RankingProfilePayload.java:7-146`, `AdminRankingService.java:70-135`.
- Die effektiven Phasen sind pro Produkt schaltbar: Table-Branch, Heading, MMR,
  Cross-Encoder, Passage-Rerank, Post-Fusion-Boosts (`docs/plans/2026-12-10-product-ranking-profiles.md`).
- Eval-Infrastruktur: `EvalRunner.run/runAndWrite` mit Tune/Validate-Split
  (`EvalSplit.java:25-40`), Warmup, Korpus-Fingerprint (`EvalReport.java:57-75`),
  Recall/MRR/Strict, p50/p95, Citation-/Term-Raten, Tabellenmetriken
  (`EvalReport.java:13-36,81-123,207-223`).
- Per-Produkt-Eval-Abdeckung zeigt das Eval Lab (`AdminEvalService.productCoverage`,
  `AdminEvalService.java:130-184`); einige Produkte haben kein Set.
- `EvalReport.QuestionResult` hat **kein** `product`-Feld (`EvalReport.java:207-223`);
  der Filter läuft deshalb vor der Report-Erzeugung in `EvalRunner` (Produktfilter vor
  `EvalSplit`), nicht nachträglich über `results()`. Das Eval-Report-Schema bleibt
  unverändert.

### Statistikquellen

- `query_log` speichert pro Request Produkt, Modus, Latenz, Hit-Count, Answerability und
  Stage-Timings (`schema.sql:107-132`); `QueryLogRepository` aggregiert Counts über das
  gesamte Log und Latenzen über die letzten 20 000 Zeilen
  (`JdbcQueryLogRepository.java:116-150`), aber **Stage-Timings ohne Produkt**
  (`:60-73`).
- `StatsService.onlineMetrics` liefert pro Produkt Queries, Zero-Hit-Rate,
  Answerable-Rate, p50/p95 (`StatsService.java:201-249,423-433`); die Grundlage ist die
  letzten 20 000 Query-Log-Zeilen (`JdbcQueryLogRepository.java:139-150`), keine
  Zeitreihe.
- `metric_snapshot` hält den letzten Status-Snapshot inkl. `online_metrics` als JSON-CLOB
  (`StatusSnapshotService.java:218-257`), Retention 30 Tage
  (`MetricSnapshotService.java:28-40`), aber keine Zeitbereichsabfrage
  (`MetricSnapshotRepository.java:11-24`).
- Eval-Reports liegen nur als Dateien unter `$KB_HOME/eval/admin-*`; es gibt **keine
  persistierte Eval-Historie** (`EvalRunner.java:110-144,768-774`).
- Micrometer (`KbMetrics`) hat keine Produkt-Tags und ist nicht exportiert
  (`KbMetrics.java:50-75`, `application.yml:521-531`).
- `scripts/eval-gate.sh` (MRR/Recall-Drop ≤ 0.02, Korpus-Fingerprint),
  `scripts/answerability-gate.sh` (FPR ≤ 10 %, TPR ≥ 90 %),
  `scripts/table-gate.sh` (TableSectionTerm ≥ 80 %) sind die heutigen Standards.

### Jobs, Persistenz, UI

- `AdminJobService` hat einen Ein-Job-Slot, virtuelle Threads, Fortschritt, Cancel und
  Audit (`AdminJobService.java:163-340,623-784`); `EVAL` ist ein normales Job-Typ-Muster
  (`:404-433`).
- Schema v9, append-only Migrationen (`DatabaseBootstrap.java:38,145-174`); CLOB/`rev`/
  `updated_at`/`updated_by`-Muster in `ranking_profile` (`schema.sql:191-198`).
- Admin-API/React-Muster: `AdminRankingService`/`AdminApiController`,
  `AdminRankingPage`, `JobMonitor`, `ComparePanel` (Funktion in `AdminEvalsPage.tsx`),
  Captions/StatusBadges.
- Keine Chart-Bibliothek; nur React, Router und `yaml` (`frontend/package.json:24-28`);
  SVG/CSS/MetricCards/Tabellen sind der vorgesehene Weg.

## Constraints

- **Lokal und deterministisch:** keine externen Dienste, keine Zufallsquelle ohne Seed.
- **Live-Suche darf nicht manipuliert werden:** Kandidaten werden über einen
  Per-Request-Override ausgewertet, niemals durch Schreiben von `ranking_profile`.
- **Kein Auto-Apply:** der Mensch bestätigt; Apply läuft über den validierten
  `AdminRankingService`-Pfad inkl. `rev`-Konflikt und Event/Cache-Invalidierung.
- **Messpflicht:** Qualitäts- und Latenz-Grenzen aus der Policy; der Korpus-Fingerprint
  muss über alle Kandidaten konstant bleiben. Die bestehenden Gate-Skripte sind
  **Release-Gates für vollständige Sets**, keine Kandidatenvalidierung: sie matchen
  über den Eval-Dateinamen und vergleichen das ganze Korpus-Fingerprint-Objekt
  (`eval-gate.sh:91-94,119-129,227-250`). Produktgefilterte Reports werden intern
  geprüft; `eval-gate.sh`/`table-gate.sh` laufen nach der Umsetzung auf den vollen
  Produkt-Sets. Ein Schema-v10-Bump ändert `schemaVersion` im Fingerprint
  (`EvalRunner.java:540`); die Baselines müssen danach neu aufgezeichnet werden.
- **Ein Job pro Instanz:** ein Optimierungslauf blockiert andere Admin-Jobs wie heute.
- **Kein Query-Log-Rauschen:** Optimierungs-Evals schreiben keine `query_log`-Zeilen und
  umgehen den Ergebnis-Cache.
- **Derby und H2** müssen beide funktionieren; Schema v10 append-only.

## Approach

### 0. Per-Request-Override (Voraussetzung)

`SearchService` erhält Override-Varianten:

- `search(SearchRequest, EffectiveProductProfile override, boolean recordQuery)`
- `explain(SearchRequest, EffectiveProductProfile override, boolean recordQuery)`

Bestehende Methoden delegieren mit `override=null, recordQuery=true`. Die Signatur wird
durch `execute`, `retrieve` und `retrieveUncached` gereicht; `LuceneSearchIndex.search`
bekommt eine Override-Variante, `LuceneQueryFactory`, `TableBranchPolicy`,
`SearchWeights`, `LuceneBoostPolicy`, Passage- und Cross-Encoder nehmen das Override
statt des Resolvers, wenn es gesetzt ist. `EvalRunner` bekommt einen expliziten `EvalRunConfig` (Datei, Modus, TopK, Split,
Fragen-Subset, Produktfilter, Override, `recordQuery`, `warmup`) sowie eine
`evaluateNegatives(probeFile, override, productFilter, recordQuery)`-Variante, die
**nichts schreibt** und FPR/TPR aus den Gate-Ergebnissen liefert; die TPR-Positives
kommen aus den `lastPositiveSamples` des unmittelbar zuvor gelaufenen positiven
Kandidaten-`run` (seriell, ein Job). `EvalSplit` wird
public oder über `EvalRunConfig` gekapselt, damit der Optimierer Tune/Validate und
das 12-Fragen-Subset ohne temporäre YAML-Dateien fahren kann. Bei
`override != null`:

- Ergebnis-Cache und In-Flight-Koaleszenz werden für Get **und Put** umgangen (kein
  Kandidaten-Leak);
  zusätzlich enthält `SearchResultCache.Key` einen Override-/Profil-Hash, damit ein
  späterer Refactor den Bypass nicht versehentlich aushebelt,
- `query_log` wird für **alle** Pfade (Warmup, Suche, Negatives) nicht geschrieben und
  `KbMetrics.search/searchStage` werden für Optimierungs-Evals nicht erhoben (sonst
  mischen sich Eval- und Live-Timings). Die Flags `recordQuery`/`recordMetrics` sitzen in
  `SearchService.execute/retrieve` (dort werden `queryLog.log` und `metrics.*`
  aufgerufen); `SearchIndex` bekommt nur die Override-Variante ohne diese Flags,
- Live-Suchen mit `override=null` bleiben unverändert.

`EvalRunner` erhält einen Override-Parameter und reicht ihn an jede Frage weiter. Damit
kann der Optimierer beliebig viele Profile testen, ohne den aktiven Bestand oder die
Live-Suche zu verändern.

### 1. Per-Produkt-Eval

`EvalRunner.run` bekommt einen optionalen Produktfilter und behält nur Fragen, für die
`ProductScope.appliesToScope(question.product(), product)` gilt — dieselbe symmetrische
Regel wie die Suche. Der Filter greift **vor** dem Tune/Validate-Split, damit ein
IBM-Lauf nicht 162 Fragen pro Kandidat kostet, sondern nur die Fragen des Produkts.
Der `EvalReport` wird nach dem Filter erzeugt; damit sind Recall/MRR/Strict/p50/p95,
Citation/Term und `TableMetrics` produktbezogen. Die **Branch-Statuswerte** (`table_branch_enabled`,
`table_boost`, `table_branch_weight`) werden zusätzlich direkt aus dem Kandidatenprofil
in `metrics_json` gespeichert, weil `EvalReport.TableMetrics` sie heute aus den globalen
Properties schreibt (`EvalRunner.java:479-484`) und ein Override dort nicht ankommt.
**Answerability** liegt nicht im
`EvalReport`; der Optimierer liest die `AnswerabilitySample`-Zeilen über einen neuen
öffentlichen Accessor bzw. die nicht-schreibende Negativ-Auswertung. Produkte ohne
ausreichend Fragen werden abgelehnt: Default **≥ 10 Fragen je Tune-/Validate-Hälfte**,
unter 15 Warnung, 8–9 nur mit `allowSmallSets=true`; 10–19 gelten als „exploratory“
(Empfehlung mit Warnung, kein stilles Apply). `Docker` hat 9 Fragen total und ist damit
nicht optimierbar; PostgreSQL hat 19 (≈ 9/10).

### 2. Richtlinie (Policy)

JSON, versioniert, mit eingebautem Default und optionalen DB-Policies
(`optimizer_policy`). Der Default spiegelt die heutigen Standards:

| Bereich | Default |
|---|---|
| Qualität | Recall-/MRR-/Strict-MRR-Drop ≤ 0.02 gegen Baseline **und** `PairedBootstrap`-Intervall darf die Baseline nicht unterbieten; Citation-/Term-Rate nicht schlechter |
| Answerability | FPR ≤ 0.10, TPR ≥ 0.90; Default aktiv für Baseline und finale Empfehlung, Screen überspringt die Negativ-Probes (Policy kann es abschalten) |
| Tabellen | TableSectionTerm@10 ≥ 0.80, wenn der Table-Branch genutzt wird |
| Performance | p95 aus **3 interleaved Latency-Probes** (Median); Regression ≤ 10 % gegen Baseline; Deckel `max(p95FloorMs, Baseline×1.10)` (Floor 150 ohne Rerank, 400 mit; Policy überschreibbar); Latenz ohne belastbares CI nur **soft** |
| Ziel | Qualität 0.7, Latenz 0.3; primär MRR, Tie-Break Recall, dann niedrigere p95, dann weniger Änderungen |
| Suche | max. 24 Screen-Kandidaten, 4 Full-Kandidaten, 2 Validate-Kandidaten, 20 Minuten; ≥ 10 Fragen je Split (unter 20 nur „exploratory“), Screen-Sample `min(8, max(1, tuneHalf/2))`, `splitSeed` 42 |
| Sicherheit | manuelles Apply, Korpus-Fingerprint, Baseline muss die Gates bestehen, Index-Generation/Commit müssen über alle Kandidaten konstant bleiben |

Beispiel (gekürzt, die Defaults stehen im Code):

```json
{
  "version": 1,
  "quality": {"maxRecallDrop": 0.02, "maxMrrDrop": 0.02,
              "maxStrictMrrDrop": 0.02, "minQuestionsPerSplit": 10,
              "allowSmallSets": false, "exploratoryBelow": 20},
  "answerability": {"enabled": true, "maxFpr": 0.10, "minTpr": 0.90},
  "performance": {"maxP95RegressionPct": 0.10, "p95FloorMs": 150,
                  "rerankP95FloorMs": 400},
  "objective": {"qualityWeight": 0.7, "latencyWeight": 0.3,
                "qualityMetric": "mrr"},
  "budget": {"screenCandidates": 24, "fullCandidates": 4,
             "validateCandidates": 2, "maxRuntimeMinutes": 20, "splitSeed": 42},
  "scope": {"allowedKnobs": ["bm25Operator", "rrfBm25Weight", "rrfVectorWeight",
             "maxChunksPerDoc", "tableBranchEnabled", "tableBranchWeight",
             "tableBoost", "headingTokenRerank", "headingVectorBoost",
             "mmrLambda", "crossEncoderEnabled", "crossEncoderTopN",
             "passageRerankEnabled", "docAuthorityBoost", "navigationPenalty",
             "appendixPenalty"]},
  "safety": {"requireManualApply": true, "requireCorpusFingerprint": true}
}
```

Die Policy ist **strukturiertes JSON** (versioniert); natürlichsprachliche Richtlinien
sind nicht Teil dieses Plans, weil sie einen LLM-/Netzwerkdienst voraussetzen würden.
Die UI bietet Import/Export und ein Formular für die strukturierten Felder.

Die Policy listet die erlaubten Knöpfe mit **eigenen Wertebereichen**:

- `bm25Operator`: AND/OR
- `rrfBm25Weight`/`rrfVectorWeight`: 0–5
- `maxChunksPerDoc`: 1–12
- `tableBranchWeight`: 0–5; `tableBoost`: 0–2
- `headingVectorBoost`: 0–30 (Default 14.0)
- `mmrLambda`: 0.5–1.0
- `crossEncoderTopN`: 3–10
- `docAuthorityBoost`: 0–1; `navigationPenalty`/`appendixPenalty`: 0–1
- `headingTokenRerank`, `tableBranchEnabled`, `crossEncoderEnabled`,
  `passageRerankEnabled`: true/false
- Anker/Canonical Rules: nur manuell, nicht generiert

Die Baseline wird gegen dieselben Bereiche validiert; `allowSmallSets=false` lehnt
8–9 Fragen je Split ab, `exploratoryBelow=20` markiert 10–19 als „exploratory“
(Empfehlung nur mit Warnung). Unbekannte Felder
werden abgelehnt; die UI kann JSON importieren/exportieren und auf den Default
zurücksetzen. Eine Policy kann als Datei übergeben oder im UI bearbeitet werden.

### 3. Suchalgorithmus

Deterministisch und budgetiert:

1. **Baseline:** aktives Profil auf Tune- und Validate-Hälfte evaluieren; Gates prüfen.
   Ist die Baseline schon außerhalb der Policy, wird nicht optimiert (nur Bericht).
   Answerability-Negatives (`evaluateNegatives`, nicht schreibend) und der Table-Gate
   laufen für Baseline und finale Empfehlung, nicht für jeden Screen-Kandidaten
   (Kosten); ein Kandidat, der sie verletzt, wird verworfen. Der Table-Gate wird aus
   `EvalReport.TableMetrics` (produktgefiltert) plus der Pin aus
   `scripts/table-target.json` berechnet: `table_target_total`,
   `table_section_term_count`, `eval_file_sha256`, Branch-Status und 80-%-Schwelle;
   die Werte werden im Kandidaten-Metrics-JSON gespeichert. Vor jedem Kandidaten wird der Korpus-Fingerprint (Index-Generation,
   Derby-Rev, Commit) gegen die Baseline geprüft; jede Abweichung bricht den Lauf ab.
   Ein laufender MCP-Ingest (`AdminIngestService`) oder Index-Catch-up blockiert den
   Start. Dafür entsteht ein expliziter `MaintenanceGuard`-Bean, den
   `AdminIngestService.launch`, der Optimierer und der Job-Start gemeinsam nutzen;
   `kb_ingest` wird während `OPTIMIZE` abgelehnt.
2. **Screen:** vom Baseline-Profil aus je eine erlaubte Einzeländerung aus einem
   **diskreten Wertraster**: Operator {AND, OR}; RRF-Gewichte {0, 0.5, 1, 1.5, 2, 3, 5};
   Cap {1, 2, 4, 6, 8, 12}; Table-Branch {false, true}; Table-Gewicht {0, 1, 2, 3};
   Table-Boost {0, 0.5, 1}; Heading-Vektor {0, 7, 14, 21, 30}; MMR {0.5, 0.7, 0.8, 0.9,
   1.0}; Cross-TopN {3, 5, 8, 10}; die booleschen Phasen {false, true}. Kandidaten werden
   nach Knopfname und Wert sortiert, der aktuelle Wert ausgelassen, die ersten 24
   genommen. Die Tune-Stichprobe wird deterministisch nach
   `SHA-256(splitSeed + ":sample:" + questionId)` sortiert und auf
   `min(8, max(1, tuneHalf/2))` gekürzt. No-op-Regeln: Wert bereits aktiv; Phase für das
   Produkt wirkungslos (Heading außerhalb IBM, Mode `keyword`, keine Tabellenfragen);
   Modell fehlt; widersprüchliche Kombination (Table-Boost + Branch); Identität. Diese
   Kandidaten werden ohne Eval verworfen.
3. **Full:** die besten 4 Kandidaten plus Baseline auf der vollen Tune-Hälfte
   evaluieren.
4. **Validate:** die besten 2 plus Baseline auf der Validate-Hälfte evaluieren; ein
   Kandidat, der die Holdout-Grenzen verletzt, wird verworfen.
5. **Empfehlung:** höchster Policy-Score unter den feasible Kandidaten; Pareto-Front
   (Qualität vs. p95) wird mitgeliefert. Ohne feasible Kandidaten: keine Empfehlung,
   nur die Gründe. Score:
   `qualityScore = 0.5×MRR + 0.3×Recall + 0.2×Strict-MRR`,
   `latencyScore = clamp((p95Ceiling − p95) / p95Ceiling, 0, 1)`,
   `score = qualityWeight×qualityScore + latencyWeight×latencyScore`.
   Harte Policy-Grenzen sind davon unabhängig; ein Kandidat mit besserem Score, aber
   einer verletzten Grenze, ist nicht empfehlbar. Der Score wird **nur auf der
   Tune-Hälfte** gebildet; die Validate-Hälfte ist ausschließlich Pass/Fail-Gate und
   fließt nicht in die Auswahl ein. Qualitätsdeltas werden mit `PairedBootstrap` über
   die Per-Frage-Ergebnisse geprüft; ein Drop von 0.02 ist bei 10 Fragen unter der
   Auflösung, deshalb entscheidet das Intervall, nicht die Punktzahl allein.
6. Optional eine zweite Koordinatenrunde, wenn Budget übrig ist; Default 1 Runde.
7. **Latenz:** Es gibt **einen gemeinsamen Modell-Warmup** vor der ersten Messung.
   Qualität kommt aus einem vollen Tune-Lauf pro Kandidat; zusätzlich läuft ein
   **Latency-Probe** auf einer festen 8-Fragen-Stichprobe dreimal interleaved
   (Baseline/Kandidat), cache-kalt, `warmup=false`; der Median der p95-Werte zählt.
   Das kostet 3×8 statt 3×volle Tune-Hälfte. Die absolute p95 ist cache-kalt
   dokumentiert; ohne belastbares Intervall ist Latenz ein Soft-Ausschluss. Eine
   Deadline (`maxRuntimeMinutes`) wird zwischen Kandidaten und Fragen geprüft.

Jeder Kandidat ist eine Profiländerung gegenüber Baseline; die Kandidatenzahl und die
Fragenzahl werden im Job-Fortschritt angezeigt. `RankingOptimizer` bekommt einen
`ProgressCallback`/`BooleanSupplier` für Fortschritt und Abbruch (nicht die private
`JobState`-Klasse); geprüft wird zwischen Kandidaten und Fragen, ein bereits laufender
`EvalRunner`-Aufruf wird nicht mitten in der Frage abgebrochen (kooperativ, wie beim
heutigen EVAL-Job).

### 4. Persistenz (Schema v10)

- `optimizer_policy(id, name, policy_json CLOB, rev, updated_at, updated_by)`
- `optimizer_run(id, product, eval_file, policy_json CLOB, baseline_json CLOB,
  baseline_ranking_rev BIGINT, baseline_profile_json CLOB, yaml_profile_hash VARCHAR(64),
  status, job_id, corpus_fingerprint, created_by, created_at, started_at, finished_at,
  recommendation_candidate_id, applied_candidate_id, applied_at, applied_by,
  applied_rev, applied_fingerprint, discarded_at, rev)`
- `optimizer_candidate(id, run_id, seq, stage, profile_json CLOB, metrics_json CLOB,
  feasible, score, note, captured_at)`; `profile_json` ist ein **sparse Delta** gegen
  `baseline_profile_json` (nicht das volle Profil), damit Apply YAML-Anker nicht
  einfriert. `metrics_json` enthält die gefilterte
  Report-Zusammenfassung (Recall/MRR/Strict, p50/p95, Citation/Term, Answerability,
  Table, Kategorien) und die Per-Frage-Ränge für die Graphen.

Statuspfade: `QUEUED → RUNNING → COMPLETED|FAILED|CANCELLED|INTERRUPTED`; Apply setzt
`applied_candidate_id/at/by/rev/fingerprint`, Discard setzt `discarded_at`; ein bereits
applizierter Lauf ist unveränderlich. Indizes auf `run_id/seq`, `product/created_at`. Retention: Läufe älter als 90 Tage oder
mehr als 50 Läufe pro Produkt prune (Muster `MetricSnapshotService`, nicht `admin_job`);
Kandidaten werden **zuerst** im selben Transaktionslauf gelöscht (Derby hat kein
Cascade), `recommendation_candidate_id` wird vorher genullt; sonst bleiben Waisen.
Ein Kandidat ist **kein** aktives Profil; nur Apply schreibt `ranking_profile` über den
validierten Admin-Pfad und publiziert `RankingProfileChangedEvent`. Der Lauf speichert
`baseline_ranking_rev` und `baseline_profile_json` (die aktive DB-Zeile oder leer) plus
einen Hash der YAML-Profilkarte. Apply ist nur erlaubt, wenn die aktuelle
`ranking_profile.rev`, der YAML-Hash und der aktuelle Korpus-Fingerprint exakt der
Baseline entsprechen; sonst 409 „Profil/Korpus hat sich seit dem Lauf geändert“
(optional `force` nur mit Audit). Der applied-Fingerprint wird am Lauf gespeichert. Die Kandidaten-Deltas werden auf die
Baseline-Zeile gemerged, validiert und mit `expectedRev` geschrieben; damit bleiben
YAML-Anker erhalten, und der gemessene Zustand wird exakt reproduziert. Es gibt einen
gemeinsamen Modell-Warmup vor der ersten Messung; alle Kandidaten laufen danach mit
`warmup=false` über `EvalRunner.run` (ohne Datei-Output). Nur Baseline und finale
Empfehlung schreiben Diagnose-/Negativ-Artefakte in
`$KB_HOME/eval/optimizer-<runId>/`; dieses Verzeichnis erscheint **nicht** in der
Eval-Lab-Liste (die nur `admin-*` liest).

### 5. Job und API

- Neuer `AdminJobType.OPTIMIZE`; Parameter `runId`, `product`, `set`, `mode` (Default
  `hybrid`), `topK`; **kein** Policy-JSON im Job-Parameter (die 256-Zeichen-Grenze von
  `safeParameters` würde es abschneiden). Die volle Policy liegt in
  `optimizer_run.policy_json`. `RankingOptimizer` ist der **einzige** Policy-Loader für
  einen Lauf; `AdminOptimizerService` macht nur CRUD/Lesen/Apply. `ignoreProduct=false`;
  ein gemeinsamer Warmup vor der ersten Messung, danach `warmup=false` für alle
  Kandidaten.
  Der **Kern** `RankingOptimizer` (ohne `AdminJobService`) führt den Lauf aus und
  schreibt `optimizer_run`/`optimizer_candidate`; `AdminJobService` ruft ihn im
  `OPTIMIZE`-Case über einen `ObjectProvider<RankingOptimizer>` auf (wie die optionalen
  Collaborators heute). `AdminOptimizerService` bleibt für Lesen/Apply/Policy zuständig.
  Die API legt den Lauf **synchron** an (Run-ID vor dem Job), startet
  `AdminJobService.start(OPTIMIZE, runId, …)` und markiert den Lauf als `FAILED`, wenn
  der Start am Ein-Job-Slot scheitert (`AdminJobConflictException`); `job_id` wird nach
  `start()` nachgetragen. So kann der Job keine Kandidaten vor der Run-Zeile schreiben. Beim Start werden verwaiste `RUNNING`-Läufe ohne
  laufenden Job als `FAILED`/`INTERRUPTED` versöhnt (INTERRUPTED = Prozessende ohne Abschluss). Fortschritt: Kandidaten und
  Fragen. Ein Job-Slot wie heute.
- Die Eval-Datei-Auflösung (`AdminJobService.evalFile`) wird in einen kleinen
  `EvalFileResolver` gezogen, den Job und Optimierer gemeinsam nutzen.
- Produktabdeckung wird **pro gewähltem Set** aus den Fragen berechnet
  (`ProductScope.appliesToScope`), nicht aus der globalen `AdminEvalService`-Summe;
  der Wizard und die Startvalidierung nutzen dieselbe Zahl.
- `GET /api/admin/optimizer/policies`, `POST .../policies` (mit `expectedRev`, 409 bei
  Konflikt), `POST .../policies/reset`
- `POST /api/admin/ranking/optimize` (Start, liefert Job/Run-ID)
- `GET /api/admin/optimizer/runs`, `GET /runs/{id}`
- `POST /api/admin/optimizer/runs/{id}/apply` (candidateId, expectedRev des Ranking-Profils)
- `POST /api/admin/optimizer/runs/{id}/discard`
- `GET /runs/{id}/export` (JSON für externe Auswertung, optional)

Alles admin-only, CSRF, Audit (`optimizer.start`, `optimizer.apply`, `optimizer.discard`,
`optimizer.policy.save`), 400/409/404 nach bestehendem Muster.

### 6. UI und Graphen

Neue Route `/admin/ranking/optimize` (oder Tab auf `/admin/ranking`):

- **Wizard:** Produkt (nur mit Eval-Set), Policy, Eval-Set, Modus/TopK, Budget; Start →
  Job-Monitor.
- **Run-Ansicht:**
  - Scatter: MRR (y) gegen p95 (x), Baseline und Empfehlung markiert, feasible/
    verworfen/Pareto-Front unterscheidbar (Farbe **und** Text/Symbol).
  - Delta-Balken/Table: Recall, MRR, Strict-MRR, p95, Citation/Term, Answerability,
    TableSectionTerm gegen Baseline.
  - Kandidatentabelle: Rang, Änderung, Stage, feasible, Score, p95, MRR, Gründe.
  - Empfehlung: Diff des Profils, „Anwenden“ (ConfirmDialog, `rev`), „Verwerfen“.
  - Historie: frühere Läufe mit Produkt, Policy, Empfehlung, Apply-Status.
- **Policy-Editor:** strukturierte Felder für Qualität/Performance/Ziel/Budget/
  erlaubte Knöpfe, JSON-Import/-Export, „Auf Default zurücksetzen“.
- **Assistenten-Text:** eine aus den Metriken erzeugte Zusammenfassung („Baseline
  Recall 0.94, MRR 0.86, p95 145 ms; Empfehlung senkt p95 um 8 % ohne MRR-Verlust;
  Table-Branch bleibt aus, weil …“) plus die konkreten Policy-Verletzungen je
  Kandidat. Keine freie Textgenerierung, keine erfundenen Zahlen.
- Charts als **inline SVG ohne neue Abhängigkeit**, mit `role="img"`,
  `aria-labelledby`, Textalternative und einer Caption-Tabelle mit den exakten Werten.
  Keine Farbe allein; `prefers-reduced-motion` beachten.

### 7. Statistik

- Qualität/Latenz pro Kandidat kommen aus dem Eval-Report (gleiche Fragen, gleicher
  Warmup, gleicher Modus), nicht aus dem Live-Query-Log.
- Das Live-Query-Log (letzte 20 000 Zeilen) und `kb_stats.query_metrics_by_product`
  werden als Kontext neben dem Lauf gezeigt (Sample-Größe, p50/p95, Zero-Hit-Rate),
  aber nicht zur Kandidatenauswahl verwendet.
- Eval-Historie wird über `optimizer_run`/`optimizer_candidate` persistiert; die
  Graphen lesen ausschließlich diese Daten.

## Work breakdown

| Welle | Inhalt | Dateien | Verifikation |
|---|---|---|---|
| 1 | Per-Request-Override, cache-/log-frei, `EvalRunner`-Override + Produktfilter/no-warmup, Negatives ebenfalls override-fähig | `SearchIndex`, `SearchService`, `LuceneSearchIndex`, `EvalRunner`, `EvalRunner.runNegatives`, `EvalRunnerTest`, `SearchServiceTest` | Ranking-Tests, Eval-Tests, kein Live-Effekt |
| 2 | Policy-Modell/Codec/Default + Schema v10 + Repositories + Retention | `RankingOptimizationPolicy`, Codec, `optimizer_*`-Tabellen, `DatabaseBootstrap`, `schema.sql`, Tests | Derby/H2, v9→v10, Codec-Grenzen |
| 3 | Optimierer-Kern: Kandidaten, Scoring, Pareto, Split, Budget, Abbruch, Maintenance-Guard | `RankingOptimizer`, `AdminOptimizerService`, neuer `MaintenanceGuard`, `AdminIngestService`, `IngestProgressTracker`, Tests | deterministische Kandidaten, Policy-Grenzen, Ingest-Sperre |
| 4 | Job `OPTIMIZE` + API + Apply/Discard + Audit | `AdminJobType`, `AdminJobService`, `AdminOptimizerService`, `AdminApiController`, Tests | MockMvc 401/403/400/409, Apply-Event, Job-Cancel |
| 5 | React: Wizard, Run-Ansicht, SVG-Charts, Policy-Editor, Historie | `AdminOptimizerPage`, `OptimizerCharts`, `api/admin.ts`, `types/api.ts`, `App.tsx`, Nav/Title, E2E | typecheck/lint/test/build, Playwright, axe, 375 px |
| 6 | Doku, Messung, Defaults, Testzahlen; **Baselines nach v10 neu aufzeichnen** | `docs/USAGE.md`, `docs/FRONTEND_DEVELOPMENT.md`, `docs/SEARCH.md` (Messwerte), `docs/DEVELOPMENT.md`, `docs/OPERATIONS.md`, `docs/UPGRADING.md`, `docs/ARCHITECTURE.md`, `docs/README.md`, `docs/MCP-TOOLS.md`, `AGENTS.md`, `README.md`, `CHANGELOG.md`, `docs/plans/README.md` (alle Schema-9/10-Stellen) | `mvn verify`, `check-test-count`, `check-docs`, `check-anchors`, `check-eval-fixtures`, Eval-Gates |

## Test strategy

- **Override-Isolation:** Live-Suche mit `override=null` unverändert; Kandidaten-Suche
  mit Override beeinflusst weder `ranking_profile` noch `query_log` noch den Cache.
  `EvalSplit` wird für den Optimierer zugänglich gemacht (public) oder über eine
  `EvalRunner`-Filter-API gekapselt.
- **Policy:** unbekannte Keys, Grenzen, Default-Werte, Import/Export, Baseline-Fehler;
  dynamischer p95-Deckel, Mindestfragen, `allowSmallSets`, Answerability/Table nur
  Baseline+Finale. Answerability nutzt explizit die `strict`-Zeile aus
  `NegativeReport.rules()` (nicht `falsePositiveRate()`), `answerability-negatives.yaml`;
  der Table-Check nutzt die produktgefilterten Zähler und die 80-%-Schwelle, **nicht**
  den set-weiten Pin; Citation-/Term-Raten sind advisory Policy-Floors.
- **Algorithmus:** deterministische Kandidaten bei Seed 42; max. Budget; Tune/Validate
  disjunkt; keine Validate-Daten für die Auswahl; Pareto korrekt; keine Empfehlung bei
  Verletzungen.
- **Persistenz:** Derby/H2, v9→v10, Rev-Konflikte, Retention, Apply schreibt Profil und
  publiziert das Event, Discard ändert nichts.
- **Job:** Fortschritt, Cancel, Ein-Job-Slot, Fehlerpersistenz.
- **UI/E2E:** Wizard, Run-Status, Chart-Alternative, Apply-Confirm, Policy-Reset,
  CSRF/401, Desktop + 375 px, 0 Konsolenfehler. Der E2E-Server startet mit leerem Home;
  der Test legt daher zuerst eine kleine Quelle und ein Fixture-Set mit ≥ 24 Fragen
  (12 je Split) an, `keyword`, 2 Kandidaten und eine Test-Policy mit
  `allowSmallSets`/reduziertem Budget, `answerability.enabled=false` (die Probes haben
  kein `e2e`-Produkt) und einem erhöhten `test.setTimeout`. Das Fixture liegt **außerhalb** der gespiegelten
  `src/main/resources/eval`/`src/test/resources/eval`-Verzeichnisse (z. B. unter
  `frontend/tests/fixtures`), damit `check-eval-fixtures.sh` nicht bricht. Kein echter
  160-Fragen-Lauf im CI.
- **Messung:** Ein echter Lauf auf einem Produkt mit Set (z. B. `spring-batch`) mit
  kleinem Budget; die internen Policy-Grenzen und der Fingerprint werden geprüft.
  Danach laufen `eval-gate.sh`/`answerability-gate.sh`/`table-gate.sh` auf den vollen,
  ungefilterten Sets als Release-Gate; die Baselines werden nach dem v10-Bump neu
  aufgezeichnet. `table-gate.sh` bleibt den IBM-Tabellensets vorbehalten
  (`blind|natural|fresh12`), nicht einem produktgefilterten Lauf.

## Risks

1. **Overfitting kleiner Goldsets:** harte Holdout-Grenzen, Mindestfragen, Default
   eine Koordinatenrunde, keine freie Anker-Generierung.
2. **Eval-Kosten:** Screening-Stichprobe, Kandidatenlimits, Zeitbudget, Abbruch.
3. **Live-Suche:** Override-Pfad muss strikt getrennt sein; Cache/Log-Tests.
4. **Policy-Gaming:** harte Floors, keine Gewichtung ohne Grenzen, keine Auto-Apply.
5. **Korpus-Drift:** Fingerprint-Pflicht; Läufe über verschiedene Korpora werden
   abgelehnt.
6. **Modell fehlt:** Cross-Encoder/Passage-Kandidaten werden nur mit verfügbarem Modell
   bewertet; sonst als „nicht messbar“ markiert.
7. **Ein Job-Slot / MCP-Ingest:** Optimierung blockiert Admin-Jobs; MCP-Ingest läuft
   heute an der Admin-Slot-Prüfung vorbei. Der neue `MaintenanceGuard` wird in
   `AdminIngestService.launch`, den Optimierer und den Job-Start injiziert; Start
   verweigern, wenn Ingest/Catch-up läuft, und `kb_ingest` während `OPTIMIZE` ablehnen.
   Zusätzlich bricht eine Fingerprint-Abweichung den Lauf ab.
8. **Datenmenge:** Kandidaten-Tabellen wachsen; Retention/Prune und Export.
9. **Erwartung an „KI“:** Der Assistent ist bewusst deterministisch, lokal und
   erklärbar; ein LLM ist nicht Teil dieses Plans.

## Assumptions

- Nur Produkte mit ausreichendem Eval-Set werden optimiert; andere zeigen eine Lücke.
- Der Optimierer darf das aktive Profil lesen, aber nicht während des Laufs ändern.
- Anker/Canonical Rules werden in v1 nicht automatisch erzeugt oder verändert.
- Der Default p95-Deckel hängt davon ab, ob der Kandidat Rerank/Passage aktiviert; die
  Policy kann ihn überschreiben.
- Apply bleibt manuell; die Empfehlung ist ein Vorschlag, kein Selbstlauf.

## Open questions

1. Soll eine spätere Ausbaustufe einen LLM-Erklärungstext (nur lokal/optional) bieten,
   oder bleibt es bei templatisierten Erklärungen? (Empfehlung: deterministisch bleiben.)
2. Sollen mehrere Kandidaten gleichzeitig auf einem größeren Host evaluiert werden
   (parallele Eval-Runner)? (Empfehlung: sequenziell im Ein-Job-Slot.)
3. Sollen Anker/Canonical Rules später durch ein separates, regelbasiertes Verfahren
   vorgeschlagen werden? (Nicht Teil dieses Plans.)
4. Sollen Läufe automatisch nachts laufen? (Nicht Teil dieses Plans; manueller Start.)

## Nachtrag 2026-12-13: Eligibility, Gates und Empfehlungsqualität

**Gefundene Lücke.** Die erste Umsetzung prüfte die Mindestfragen nur im asynchronen Job. Ein Lauf für `kubernetes` mit einem 4/9-Split startete scheinbar erfolgreich und scheiterte erst als Job; die Run-Ansicht zeigte danach „No feasible recommendation“ statt der Ursache. Coverage-API, `allowSmallSets`/`exploratory`, Baseline-Gates sowie die Tabellen- und Holdout-Feasibility fehlten im ausgelieferten Pfad.

**Umgesetzt (Stand 2026-12-13).**
- `OptimizerEligibility` + `GET /api/admin/optimizer/coverage`; `POST /api/admin/ranking/optimize` lehnt ein nicht optimierbares Produkt synchron mit HTTP 400 ab, bevor ein Lauf/Job entsteht.
- `allowSmallSets` (8–9) und `exploratoryBelow` (10–19) umgesetzt; die UI zeigt Tune/Validate, READY/EXPLORATORY/BLOCKED und deaktiviert Start.
- Baseline-Gates für Tabelle und Answerability auf Tune **und** Validate; `strict`/`v1` (weitere Gate-Namen für Alt-Policies akzeptiert, v1-Zahlen), leere Nenner als Advisory.
- Tabellen-Evidenz über `targetTotal` (nicht Treffer); positive Tabellenwerte zuerst; Tabellen-only ohne Tabellen-Gold bricht mit „No screenable knobs“ ab.
- `quality.minScoreGain` (Default 0.005) und der Baseline-Full-Tune-Score verhindern neutrale Empfehlungen; alte Policies ohne das Feld parsen mit 0.005.
- VALIDATE kombiniert Tune- und Holdout-Feasibility; der Score bleibt der Tune-Score; `apply` akzeptiert nur einen feasible VALIDATE-Finalisten.
- `BASELINE`-Kandidat auf der 8-Fragen-Latenzstichprobe (Chart-Baseline); `startedAt`/`finishedAt` gesetzt; Coverage pro Lauf gecacht.
- UI: FAILED zeigt die echte Job-Meldung; Holdout-Metriken und Full-Tune-Score getrennt; No-Recommendation zeigt besten feasible Finalisten vs. Schwelle; mobile Karten für Coverage/History/Chart/Candidates.
- Tests: Java **1855**, Playwright **23**; voller Pipeline-Test mit gemocktem EvalRunner, Eligibility-/Gate-/Apply-/Cache-Tests, E2E-Coverage-/FAILED-/Apply-Szenarien.

**Verifikation.** `mvn -B -ntp verify` → 1855 Tests, 0 Failures/Errors, 11 skipped, BUILD SUCCESS, PMD-Gate grün; `check-test-count`/`check-docs`/`check-anchors`/`check-eval-fixtures` grün; echter `cics`-Default-Lauf `COMPLETED` mit Empfehlung `rrfVectorWeight=0.5` (Score gleich FULL, Tabellen-Gate bei positiven Tabellen-Kandidaten ausgelöst).

**Review-Status.** Code-Review final LGTM. Ein formeller `plan-critic`-PASS wurde für diesen Nachtrag nicht erteilt; die Ursprungsplanung hatte keinen PASS. Die vier finalen Low-Hinweise (Apply-API auf VALIDATE begrenzt, Validate feasible-first, Service-`fail`-Test, Coverage-Cache) sind umgesetzt.

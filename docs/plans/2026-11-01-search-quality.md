---
status: active
updated: 2026-11-01
supersedes: []
---

# Plan: Suchqualität nach Google-Search-Review (2026-11-01)

**Status:** Umsetzung läuft. Acht Pakete, je ein eigener Git-Worktree.
**Bezug:** [SEARCH.md](../SEARCH.md) · [AUDIT-2026-10-29-KB-MCP.md](../archive/reports/2026-10-29-mcp-audit.md) ·
[PLAN-GERMAN-EXECUTION.md](2026-10-31-german-execution.md) · [../AGENTS.md](../../AGENTS.md)
**Methode:** Code- und Doku-Review. Keine neuen Messläufe in diesem Plan; alle Zahlen
stammen aus dem Repository. Wo eine Zahl fehlt, steht „nicht gemessen“, nicht „geschätzt“.

## 1. Befund

Der Retrieval-Kern ist gut: BM25 + KNN, RRF mit scopebhängigen Gewichten, Heading-Rerank,
MMR, fixiertes Evidence-Fenster, testverankerte Invarianten. Die größten Lücken liegen
nicht im Ranking, sondern in drei Stellen:

1. **Default-Pfad ohne Produkt-Scope.** Der MCP-Default ruft `kb_search` ohne `product`
   ([SEARCH.md](../SEARCH.md), Abschnitt „Gefiltert vs. ungefiltert“). Dieselben Fragen
   verlieren ungescoped 15–25 MRR-Punkte; produktgebundene Glossar-Aliase und
   Canonical Rules feuern gar nicht (`QueryExpander.java`).
2. **Answerability-Präzision.** `mixed` liegt bei FPR 15,3 % / TPR 91,3 %
   ([SEARCH.md](../SEARCH.md), „Mixed-Gate“). Für einen LLM-Client ist das die
   Halluzinationsquelle: ~1 von 6,5 Off-Corpus-Fragen gilt als beantwortbar.
3. **Messung endet am Abschnitt.** Das Eval prüft eine Gold-Sektion; nDCG ist dort
   mathematisch MRR (`RetrievalMetrics.java`). Es gibt keine Metrik für „die Passage
   stützt die Antwort“. `pi-sample` schreibt eine `supported`-Spalte, aber nichts liest
   sie zurück (`PiSampler.java`).

Daraus folgen acht Pakete. Reihenfolge = erwarteter Nutzen, nicht Aufwand.

## 2. Priorisierung

| Rang | Paket | Hebel | Benefit | Reichweite | Aufwand | Worktree |
|---|---|---|---|---|---|---|
| 1 | **W1** | Auto-Produkt-Scope im Default-Pfad | hoch | alle ungescopten Queries | 1–2 T | `w1-auto-scope` |
| 2 | **W2** | Answerability: Produkt-Prior + Mismatch-Regel | hoch | jede Frage mit genanntem Produkt | 1–2 T | `w2-answerability-prior` |
| 3 | **W3** | Answer-Support-Rate + `pi-report` | hoch (Enabler) | alle künftigen Entscheidungen | 3–5 T | `w3-answer-support` |
| 4 | **W4** | Release-Gate + deutscher Eval im Standardlauf | hoch (Enabler) | jede Ranking-/Korpus-Änderung | 1–2 T | `w4-release-gate` |
| 5 | **W5** | Passage-Extraktion statt Highlighter-Fenster | mittel–hoch | jeder Treffer | 2–4 T | `w5-passage-extraction` |
| 6 | **W6** | Glossar-Hot-Reload + Phrasen-Vorrang | mittel | deutsche Nutzer, Alias-Pflege | 1 T | `w6-glossary-reload` |
| 7 | **W7** | Dokument-Autorität (Design + Flag, Default aus) | mittel | COBOL, Near-Duplicate-Handbücher | 2–3 T | `w7-doc-authority` |
| 8 | **W8** | Typo-Toleranz / „did you mean“ | niedrig–mittel | Identifier-Tippfehler | 1–2 T | `w8-typo-tolerance` |

## 3. Pakete

### W1 — Auto-Produkt-Scope

**Ziel:** Wenn die Frage genau ein Produkt nennt und der Aufrufer keins setzt, wird
dieses Produkt automatisch gesetzt. Kein stilles Raten bei Mehrdeutigkeit.

**Befund:** Ungescpot verliert Spring MRR 0,902 → 0,651, Spring Batch 0,854 → 0,675
([SEARCH.md](../SEARCH.md)). `ZeroHitDiagnosis.suggestedProduct` erkennt Produkte bereits,
nutzt das Ergebnis aber nur im Zero-Hit-Text.

**Umsetzung:**
- `ProductScope.detectProducts(String query)` → `List<String>`: leer = keins,
  Größe 1 = eindeutig, Größe > 1 = mehrdeutig. Muster: `spring-batch`, `spring-boot`,
  `cics`, `cobol`, `db2`, `zos` (inkl. `z/os`, `jcl`, `racf`, `commarea`, `dfh`).
- `ZeroHitDiagnosis.suggestedProduct` delegiert: nur bei Größe 1 den Wert, sonst `null`.
- Neues Flag `kb.search.auto-scope` (Default `false`). Bei `true`, leerem `product`
  und eindeutiger Erkennung wird das Produkt vor Glossar-Expansion gesetzt, damit
  produktgebundene Aliase greifen.
- `query_log.product` zeigt das effektive Produkt. **Keine** Änderung an
  `SearchResult`, MCP-Schema oder UI.

**Nicht-Scope:** Kein Default-Umschalten ohne Messlauf. Keine Änderung an
Produkt-Gewichten, Doc-Cap oder Ankern.

**Acceptance:**
- Flag aus → byte-identisches Verhalten (bestehende Tests grün).
- `"How do I lock a table in Db2?"` → `db2`; `"Spring Batch with Db2"` → kein Scope;
  `"How do I lock a table?"` → kein Scope; explizites `product` gewinnt immer.
- Neue Tests in `SearchServiceTest` (Fake-Index, capture `SearchRequest.product()`).

**Test:**
```bash
flock /tmp/opencode/kb-mvn.lock mvn -B -ntp -T1 -DforkCount=1 \
  -Dtest=SearchServiceTest,ZeroHitDiagnosisTest,ProductScopeTest test
```

**Risiko:** Harter Filter kann Cross-Product-Antworten verstecken. Deshalb Flag,
Mehrdeutigkeits-Sperre und späterer `--kb.eval.ignore-product=true`-Vergleich.

---

### W2 — Answerability: Produkt-Prior und Mismatch-Regel

**Ziel:** Eine Frage, die Produkt P nennt, darf nicht durch einen Treffer aus Produkt Q
`answerable=true` werden.

**Befund:** `mixed` FPR 15,3 % ([SEARCH.md](../SEARCH.md)). Die verbleibenden False
Positives sind lexikalische Near-Misses; ein Produkt-Prior fehlt.

**Umsetzung:**
- Nutzt `ProductScope.detectProducts` aus W1 (Merge-Reihenfolge: W1 zuerst).
- Neue Regel in `SearchService`: Wenn die Query genau ein Produkt nennt, `page` nicht
  leer ist und `topHit.product()` nicht in `ProductScope.filterValues(detected)` liegt,
  dann `answerable=false`, `confidence=0.0`, neuer Reason `product_mismatch` in
  `Answerability`.
- Gilt nicht für `offset_exhausted` und nicht für leere Seiten.
- Keine Änderung an `confidence`-Formel, Schwellen oder Gate-Auswahl.

**Nicht-Scope:** Kein neues Modell, keine neuen Labels, kein Default-Wechsel von
`answerability-rule`.

**Acceptance:**
- Bestehende `AnswerabilityTest` und `SearchServiceTest` unverändert grün.
- Neue Tests: Db2-Frage + CICS-Top-Hit → `false`; Db2-Frage + Db2-Top-Hit → unverändert;
  keine Produktnennung → unverändert; `product=db2`-Alias akzeptiert beide Plattformen.
- `answerability_method` bleibt das aktive Gate; der Mismatch ist ein Override davor.

**Test:**
```bash
flock /tmp/opencode/kb-mvn.lock mvn -B -ntp -T1 -DforkCount=1 \
  -Dtest=AnswerabilityTest,SearchServiceTest test
```

---

### W3 — Answer-Support-Rate und `pi-report`

**Ziel:** Eine belastbare Metrik für „eine der Top-5-Passagen stützt die Antwort“,
reproduzierbar aus dem vorhandenen `pi-sample.csv`.

**Befund:** `PiSampler` schreibt `supported` als leere Spalte, es gibt keinen Leser
(`PiSampler.java`). Eval misst nur Abschnittstreffer. Damit ist keine Aussage über
Antwortqualität möglich.

**Umsetzung:**
- Neuer Modus `pi-report` (Datei rein, Report raus, keine DB, kein Suchlauf).
- Eingabe: CSV aus `pi-sample`; Label-Werte `1/0/true/false/yes/no`; leer = unlabeled
  und wird ausgeschlossen. Unbekannter Wert → Fehler mit Zeilen-ID, kein stilles Zählen.
- Ausgabe: `$KB_HOME/eval/pi-support.md` und `.json` mit
  `supported_rate` gesamt, pro `top_product`, pro `answerable_mixed`-Bucket und
  Konfusionsmatrix `answerable × supported`.
- `PiSampler.run` bleibt unverändert; nur der Report kommt dazu.
- Neues Property `kb.eval.pi-labels` (Pfad) und `pi-report` in `ModeRunner`.

**Nicht-Scope:** Keine automatische Annotation, kein LLM-Judge, keine Änderung am
Gate. Labels bleiben menschlich.

**Betrieb:** Der Modus läuft inzwischen vor Spring und ist **lock-frei** (analog
`probe`, siehe W11). Er liest keine DB und sucht nicht, kann also bei laufendem
`serve` ausgeführt werden.

**Acceptance:**
- Parser-Tests: Anführungszeichen/Kommas, leere Labels, CRLF, unbekannter Wert.
- Aggregation-Tests: 12 Zeilen (6 supported, 4 nicht, 2 leer) → Rate 0,6, Nenner 10
  (gelabelte Zeilen), `unlabeled=2`.
- `mvn -Dtest=PiSampleReportTest test` grün; `pi-sample`-CSV aus `data/eval/` lesbar
  (nur lesen, nicht schreiben).

**Test:**
```bash
flock /tmp/opencode/kb-mvn.lock mvn -B -ntp -T1 -DforkCount=1 \
  -Dtest=PiSampleReportTest,PiSamplerTest test
```

---

### W4 — Release-Gate und deutscher Eval im Standardlauf

**Ziel:** Ranking-Regressionen fallen vor dem Release auf, nicht nach dem nächsten
Korpus-Update.

**Befund:** CI führt nur `mvn test` aus (`.gitea/workflows/build-and-push.yml`). Eval
ist manuell. `scripts/reload-and-eval.sh` läuft IBM, Spring, Spring Batch, Chunking —
**nicht** `questions-de-freeform.yaml`. Ein stiller Rang-Kipp nach Korpusänderung ist
dokumentiert (`cics-abend-handling`, [SEARCH.md](../SEARCH.md)).

**Umsetzung:**
- `scripts/eval-gate.sh <run-dir> [baseline-dir]`: vergleicht je Set
  `recallAtK`/`mrrAtK` aus `eval-report.json`. Schwellen über
  `KB_EVAL_MAX_MRR_DROP` (Default `0.02`) und `KB_EVAL_MAX_RECALL_DROP` (Default `0.02`).
  Exit 0 = grün, 1 = Regression, 2 = fehlende/kaputte Reports. Tabellenausgabe.
- `scripts/reload-and-eval.sh`: `de-freeform` als fünften Lauf ergänzen, Summary-Zeile.
- `scripts/eval-summary.sh`: de-freeform mit ausgeben.
- CI bleibt bei Unit-Tests: Auf dem Gitea-Runner liegt kein Index und kein `data/`.
  Das Gate läuft auf dem Host und wird in `docs/DEVELOPMENT.md` als Release-Schritt
  dokumentiert. Kein Fake-CI-Job.
- Baseline: erster Lauf schreibt `$KB_HOME/eval/baseline/`; spätere Läufe vergleichen.

**Nicht-Scope:** Kein Eval im CI ohne Daten. Kein automatisches Merge-Blocking im
Gitea-Workflow.

**Acceptance:**
- `bash -n` für alle geänderten Skripte.
- `scripts/eval-gate-selftest.sh` mit synthetischen Reports: grün, -0,03 MRR → Exit 1,
  fehlender Report → Exit 2.
- Lauf gegen vorhandenes `data/eval/` read-only, keine Schreibzugriffe außer `$KB_HOME/eval`.

**Test:**
```bash
bash -n scripts/eval-gate.sh scripts/reload-and-eval.sh scripts/eval-summary.sh
bash scripts/eval-gate-selftest.sh
```

---

### W5 — Passage-Extraktion statt Highlighter-Fenster

**Ziel:** Das Snippet zeigt die Passage, die die Frage stützt — nicht das erste
Highlighter-Fenster.

**Befund:** `SnippetExtractor` nutzt `UnifiedHighlighter` mit `maxChars = Tokens × 4`
(`SnippetExtractor.java`). Bei langen Chunks gewinnt oft ein frühes, generisches
Fenster. Ein SQL-Code-Sonderfall existiert, sonst keine Satzlogik.

**Umsetzung:**
- Neue reine Funktion `selectPassage(body, queryTerms, maxChars)`: Satzgrenzen
  (`.`, `!`, `?`, Zeilenumbruch, Tabellenzeile), Satz-Score = Anzahl Query-Inhaltstoken,
  längster zusammenhängender Block bis `maxChars`; keine Schnitte mitten im Wort.
- Highlighter bleibt Primärpfad. Nur wenn Fragment leer ist oder keinen Query-Term
  enthält, greift `selectPassage`. SQL-Code-Zentrierung bleibt unverändert.
- Keine API-Änderung, kein neues Feld, Default-Tokenbudget bleibt 300.

**Nicht-Scope:** Keine Änderung an `SearchHit`, MCP-Schema oder Default-Tokenbudget.
Keine semantische Satzauswahl mit Modell.

**Acceptance:**
- `SnippetExtractorTest` und `LuceneSearchIndexTest` grün.
- Neue Tests: Satzgrenze statt Wortmitte; Query-Term im gewählten Fenster; leerer
  Body; Code-Fenster unverändert.
- Kein `<b>`/HTML im Output.

**Test:**
```bash
flock /tmp/opencode/kb-mvn.lock mvn -B -ntp -T1 -DforkCount=1 \
  -Dtest=SnippetExtractorTest,LuceneSearchIndexTest test
```

---

### W6 — Glossar-Hot-Reload und Phrasen-Vorrang

**Ziel:** Alias-Änderungen wirken ohne Neustart; mehrteilige Begriffe gewinnen gegen
kürzere.

**Befund:** `QueryExpander` lädt den Alias-Cache einmalig und invalidiert nie
(`QueryExpander.java`). `SEARCH.md` dokumentiert den Neustart als Betriebsregel.
Die Sortierung nach `termDe`-Länge existiert bereits, ist aber nicht getestet.

**Umsetzung:**
- Neues Property `kb.search.glossary-refresh-seconds` (Default `300`, `0` = nie).
- `QueryExpander` merkt `loadedAt`; bei Ablauf wird unter Lock neu geladen
  (Double-Checked). `invalidate()` für Tests/Admin.
- Test für Phrasen-Vorrang: `buffer pool` gewinnt gegen `pool`.
- `SEARCH.md`: Neustart-Hinweis auf TTL umstellen, `0` als altes Verhalten nennen.

**Nicht-Scope:** Kein Admin-Endpoint, keine Änderung an `term_alias`, kein neues
Synonym. Kein Query-Time-Übersetzungsmodell.

**Acceptance:**
- TTL 0 → genau ein `findAll()`; TTL kurz → Reload nach Ablauf; kein Reload davor.
- Paralleler Zugriff liefert nie eine halb gefüllte Liste.
- Bestehende `QueryExpanderTest` grün.

**Test:**
```bash
flock /tmp/opencode/kb-mvn.lock mvn -B -ntp -T1 -DforkCount=1 \
  -Dtest=QueryExpanderTest test
```

---

### W7 — Dokument-Autorität (Design + Flag, Default aus)

**Ziel:** „Richtiges Thema, falsches Handbuch“ adressierbar machen, ohne das Ranking
blind zu ändern.

**Befund:** COBOL verliert, weil Gold und Top-1 in Language Reference vs. Programming
Guide liegen; der Heading-Rerank wirkt nur innerhalb eines Dokuments
([SEARCH.md](../SEARCH.md), „Grenzen“). COBOL-nDCG im Rerank-Experiment: 0,803.

**Umsetzung:**
- Design-Dokument `docs/plans/2026-11-01-doc-authority.md`: Quellen, Signale, Grenzen, Messplan.
- Neues Flag `kb.search.doc-authority-boost` (Default `0.0` = aus).
- Neue Klasse `index/DocumentAuthority`: Titel-Heuristik
  `language reference`/`reference` = 1,0, `programming guide`/`guide` = 0,8,
  `redbook` = 0,6, sonst 0,7. Nur bei Boost > 0: `score *= 1 + boost * (level - 0.7)`.
- Keine Änderung am Lucene-Schema, kein Rebuild nötig.

**Nicht-Scope:** Kein Default-Umschalten, keine Messbehauptung, kein Indexfeld.
Wenn ein Indexfeld nötig erscheint: stoppen und berichten.

**Acceptance:**
- Boost 0 → identische Scores (Property-Test).
- Muster-Mapping-Tests (Reference, Guide, Redbook, unbekannt).
- Design-Dokument nennt Messplan gegen `questions-ibm.yaml` und COBOL-Strata.

**Test:**
```bash
flock /tmp/opencode/kb-mvn.lock mvn -B -ntp -T1 -DforkCount=1 \
  -Dtest=DocumentAuthorityTest,LuceneSearchIndexTest test
```

---

### W8 — Typo-Toleranz und „did you mean“

**Ziel:** Ein Tippfehler führt zu einem Treffer oder einer konkreten Korrektur, nicht
zu einer leeren Seite.

**Befund:** Es gibt keine Spell-Korrektur. Zero-Hit liefert nur generische Vorschläge
(`ZeroHitDiagnosis.java`). Bei Identifiern ist ein Tippfehler fatal.

**Umsetzung:**
- Neues Flag `kb.search.auto-correct` (Default `false`).
- Neue Klasse `search/QueryCorrector`: Levenshtein ohne neue Dependency.
  Kandidaten aus `title`/`heading_path`-Vokabular; Tokenlänge ≥ 4; Distanz 1 für
  Länge < 8, sonst 2; höchstens 5 Kandidaten; nur **ein** eindeutiger Kandidat mit
  höchster `docFreq` wird übernommen.
- Nur bei null Treffern und **ohne** erkannten Identifier (`IdentifierExtractor`).
- Retry genau einmal; die korrigierte Query erscheint im vorhandenen
  `expanded_query`. Kein neues Response-Feld.
- Bei Identifiern nur Vorschlagstext in `ZeroHitDiagnosis.suggestions`.
- `ZeroHitDiagnosis` bekommt optional den Korrekturvorschlag.

**Nicht-Scope:** Keine neue Maven-Dependency, kein Lucene-`SpellChecker`-Modul,
keine automatische Korrektur von Identifiern.

**Acceptance:**
- `"savepiont"` → `savepoint`; `"exteranl configuration"` → `external configuration`;
  gültige Query unverändert; zwei gleich gute Kandidaten → keine Korrektur.
- Flag aus → identisches Verhalten.
- `IdentifierExtractor`-Query bleibt unangetastet.

**Test:**
```bash
flock /tmp/opencode/kb-mvn.lock mvn -B -ntp -T1 -DforkCount=1 \
  -Dtest=QueryCorrectorTest,ZeroHitDiagnosisTest,SearchServiceTest test
```

## 4. Hardware- und Parallelregeln

Host: **Intel Xeon E3-1225 v3, 4 Kerne / 4 Threads, 32 GB, kein AVX-512, kein VNNI**.
Damit gilt für jeden Agenten:

- **Genau ein Maven-Prozess gleichzeitig.** Jeder Maven-Aufruf wird mit
  `flock /tmp/opencode/kb-mvn.lock` serialisiert, auch über Worktrees hinweg.
- `MAVEN_OPTS="-Xmx1g -XX:+UseSerialGC"`, `-T1`, `-DforkCount=1`.
- **Nur gezielte Tests** (`-Dtest=…`). Kein `mvn test`, kein `package`, kein `verify`,
  kein `-DskipTests package`.
- Keine Modi `serve`, `batch`, `eval`, `rerank-eval`, `rebuild-index`, `doctor`,
  `preflight`, `backup`, `export`, `retry-failed`. Diese brauchen den Instanz-Lock,
  schreiben `./data` oder starten ONNX (SIGSEGV-Risiko bei zu vielen Threads).
- Keine Schreibzugriffe auf `./data`, `target/`, `logs/`, keine Modell-Downloads,
  kein Netz.
- Laufzeitgrenze pro Kommando: 10 Minuten. Danach abbrechen und berichten.
- Kein `git commit`, `git push`, `git rebase`. Änderungen bleiben im Worktree.

## 5. Wellen und Merge-Reihenfolge

Die Worktrees sind unabhängig; Agenten mergen nicht. Wellen vermeiden geteilte APIs.

| Welle | Pakete | Grund |
|---|---|---|
| 1 | W4, W3, W6, W5 | disjunkte Dateien; keine Abhängigkeit |
| 2 | W1, W7 | W1 legt `ProductScope.detectProducts` an; W7 arbeitet nur im Index |
| 3 | W2, W8 | beide bauen auf W1 auf (`SearchService`, Produkterkennung) |

**Merge-Reihenfolge:** W4 → W3 → W6 → W5 → W1 → W7 → W2 → W8.
Konflikte sind erwartet nur in `SearchService` (W1/W2/W8) und `KbProperties`
(W1/W2/W6/W8); die spätere Version gewinnt, Tests beider Pakete bleiben Pflicht.

## 6. Definition of Done

Pro Paket:
- Gezielte Tests grün, mit zitierter Surefire-Zusammenfassung.
- Kein neues Maven-Modul, keine neue Dependency, keine Schema-/MCP-API-Änderung.
- Kurzbericht: geänderte Dateien, Testbefehl, Ergebnis, Risiken, offene Punkte.

Nach dem Merge (auf dem Host, einmalig):
```bash
mvn -B -ntp test
# serve vorher stoppen:
scripts/reload-and-eval.sh
scripts/eval-gate.sh data/eval/reload-<stamp> data/eval/baseline
```

Gates:
- Ranking-neutrale Pakete (W5, W7, W8): 0 Rang-Diffs auf IBM, Spring, Spring Batch,
  Chunking.
- W1/W2: IBM und Spring dürfen nicht unter das Release-Gate fallen; die
  Answerability-FPR wird gegen die 300 Sonden gemessen, Ziel ≤ 10 % bei TPR ≥ 90 %.
- W6: `de-freeform` MRR ≥ 0,68, englischer IBM-Satz unverändert.
- W3/W4: Report und Gate laufen reproduzierbar; keine stillen fehlenden Labels.

## 7. Nicht-Ziele

- Kein neues Embedding-Modell, kein bge-m3, kein IBM-Cross-Encoder.
- Keine Query-Zeit-Übersetzung (auf dieser Hardware verworfen, 410 ms p95).
- Kein Voll-Rescan, keine Parser-/Chunker-Änderung.
- Keine neue Datenbank, kein Cloud-Dienst.
- Keine Änderung an öffentlichen MCP-Schemas ohne separate Entscheidung.

## 8. Umsetzungsstand (2026-11-01)

Alle acht Pakete sind umgesetzt und in `main` integriert (**Arbeitsbaum, kein Commit**).
Sammel-Gate: `mvn -B -ntp -T1 test` → **1091 Tests, 0 Fehler, 6 übersprungen**;
`git diff --check` sauber; `eval-gate-selftest.sh` 3/3 grün. Die Einzelwerte unten sind
die gezielten Läufe der Pakete (keine Summe, weil sich Testklassen überschneiden);
`LuceneSearchIndexTest` ist im Sammel-Gate enthalten.

| Paket | Worktree | Status | Gezielte Tests | Offen |
|---|---|---|---|---|
| W1 | `w1-auto-scope` | integriert | 49 grün | Flag Default aus; `Db2 for z/OS` bewusst mehrdeutig |
| W2 | `w2-answerability-prior` | integriert | 61 grün | FPR/TPR nicht gemessen |
| W3 | `w3-answer-support` | integriert | 6 grün | lock-frei (W11) |
| W4 | `w4-release-gate` | integriert | Selbsttest 3/3, `bash -n` 0 | kein CI-Eval (kein Index auf Runner) |
| W5 | `w5-passage-extraction` | integriert | 7 grün | im Sammel-Gate enthalten |
| W6 | `w6-glossary-reload` | integriert | 46 grün | `AGENTS.md`-Satz zum Cache veraltet; Seed weiter Neustart |
| W7 | `w7-doc-authority` | integriert | 43 grün | Heuristik ungemessen, nur Hybrid-Pfad |
| W8 | `w8-typo-tolerance` | integriert | 51 grün | erste zwei Zeichen fix; MCP-Zero-Hit-Text nicht verdrahtet |

**Eval-Lauf 2026-11-01 (Dev-Home `./data`, 35 836 Chunks, Hybrid Top-10):**

| Set | Fragen | Recall@10 | MRR@10 | p95 |
|---|---|---|---|---|
| IBM | 162 | 0,981 | 0,865 | 87 ms |
| Spring | 33 | 1,000 | 0,795 | 85 ms |
| Spring Batch | 22 | 1,000 | 0,964 | 301 ms |
| Chunking | 29 | 1,000 | 0,899 | 115 ms |
| Deutsch free-form | 35 | 0,971 | 0,694 | 121 ms |

**A/B gegen `HEAD` auf demselben Index:** alle fünf Sets exakt identisch
(Spring 0,795, IBM 0,981/0,865). Die Abweichung zu den älteren Werten in
`SEARCH.md` (Spring 0,902, IBM 0,988) kommt vom heutigen Dev-Korpus, nicht von
diesen Änderungen. `eval-gate.sh` gegen
`data/eval/baseline-search-quality-2026-11-01/` ist grün (alle Deltas 0,000).
Answerability mit 300 Sonden: mixed FPR **14,3 %** / TPR **91,2 %**; das
10 %-Ziel ist nicht erreicht. Baseline und Reports liegen lokal unter
`data/eval/` (gitignored).

**Merge-Hinweise:**
- Reihenfolge wie in §5: W4 → W3 → W6 → W5 → W1 → W7 → W2 → W8.
- W2 und W8 enthalten die W1-Dateien (`ProductScope`, `SearchService`,
  `ZeroHitDiagnosis`, `KbProperties`, `application.yml`) als unveränderte
  Voraussetzung. Beim Mergen für diese Dateien den Diff gegen den W1-Worktree
  verwenden, nicht gegen `main`.
- Erwartete Konflikte: `KbProperties.java`, `application.yml`, `SearchService.java`,
  `ZeroHitDiagnosis.java`. Beide Seiten behalten, nicht eine überschreiben.
- Kein Worktree hat committet; es gibt keine Branches zum Mergen, nur Working-Tree-Diffs.

## 9. Hebel-Messung 2026-11-01 (Nachtrag)

Nach dem ersten Integrationslauf waren alle Flags aus; das Eval zeigte deshalb nur
Ranking-Neutralität. Die Hebel wurden anschließend isoliert auf demselben Index
gemessen (`./data`, 35 836 Chunks, Hybrid Top-10).

**W1 Auto-Scope** (neuer Jar, `--kb.eval.ignore-product=true`, Flag aus → an):

| Set | Recall aus → an | MRR aus → an |
|---|---|---|
| Spring | 0,727 → **0,909** | 0,605 → **0,667** |
| Spring Batch | 0,909 → 0,909 | 0,696 → **0,769** |
| IBM | 0,728 → **0,815** | 0,527 → **0,644** |
| Deutsch free-form | 0,829 → 0,829 | 0,476 → **0,529** |
| Chunking | 0,793 → **0,966** | 0,551 → **0,793** |

Entscheidung: `kb.search.auto-scope` ist jetzt **Default `true`**. Skopierte Evals
bleiben unverändert; `KB_SEARCH_AUTO_SCOPE=false` stellt das alte Verhalten her.

**W7 Doc-Authority** (IBM, Boost 0 → 1,0): Gesamt-MRR 0,8648 → 0,8647 (neutral),
COBOL-MRR 0,758 → **0,794** (+3,5 pp), COBOL-Recall unverändert 0,969. Auf Spring
und Spring Batch ändert Boost 0,5/1,0 **nichts** (Spring 0,795, Spring Batch 0,964):
Die Titel-Heuristik erkennt Reference vs. How-to nicht. Bleibt Default `0.0`;
Kandidat für einen IBM-scoped Boost.

**W2 Product-Mismatch** (300 Sonden): mixed FPR/TPR **14,3 % / 91,2 %** vor und nach
der Regel identisch. Kein messbarer FPR-Gewinn auf dem vorhandenen Sondensatz; die
Regel bleibt als korrekter Guard aktiv, ist aber kein Qualitätshebel.

**W8 Typo** (großes Set, 11 Queries, Auto-Correct aus → an): Recall 0,727 → **0,909**,
MRR 0,682 → **0,818**. Auf 10 Off-Corpus-Fragen korrigierte der Modus aber **4** falsch
(u. a. „Helm“ → „help“, „stake“ → „state“, „Rust“ → „rus“). Bleibt Default `false`;
ein Default braucht einen Guard gegen Falsch-Korrekturen.

**W1 Cross-Product** (8 Diagnosefragen, ungescoped): 8/8 valide, Recall 0,875,
MRR 0,492. Mehrdeutige Produktfragen bleiben ungescoped (Unit-Tests); der Satz liegt
unter `src/main/resources/eval/questions-cross-product.yaml`.

**W3 Answer-Support** (99 Zeilen): LLM-Pass 0,798; Mensch A 0,646; blinde
Persona-B (Modell) 0,606; A-vs-B **kappa 0,828**. Final adjudiziert:
**59/99 = 0,596**, Spring Boot **5/9 = 0,556**. Der LLM-Pass überschätzt
(A-vs-LLM kappa 0,535); B ist ein Modell, kein Mensch. Details:
[REVIEW-2026-11-01-SPRING-CORPUS.md](../archive/reviews/2026-11-01-spring-corpus.md).

**Ohne messbaren Qualitätsgewinn:** W5 (Snippet-Fallback, nur Robustheit),
W6 (Hot-Reload, Betrieb), W3 (Report-Werkzeug, `pi-sample.csv` hat 0 Labels),
W4 (Release-Gate, Prozessschutz).

## 10. Abarbeitung 2026-11-01

| Punkt | Status | Ergebnis |
|---|---|---|
| Spring-Einbruch | **erledigt** | Ursache: 29 neue Spring-Docs; Code A/B identisch; Report `REVIEW-2026-11-01-SPRING-CORPUS.md` |
| Spring-Cleanup | **erledigt** | Navigation-/Appendix-Penalty 0,5 + Gold-Hygiene + How-to-Ref `main`; Spring MRR **0,795 → 0,856**, IBM/SB/Chunking unverändert |
| Passage-Rerank | **Phase 1 gemessen** | Top-1-Support **0,232 → 0,596** (+36,4 pp), aber p95 **4,4 s**; Kaskade (Top-5 × 2 Passagen, jina-tiny) nötig; Report `REVIEW-2026-11-01-PASSAGE-RERANK.md` |
| Baseline `docs/SEARCH.md` | **erledigt** | Aktueller Stand oben, alte Tabelle als historisch markiert |
| W7 Doc-Authority | **gemessen** | IBM COBOL +3,5 pp; Spring/Spring Batch 0; bleibt aus |
| W8 Typo | **gemessen** | 11er-Set R 0,727→0,909, MRR 0,682→0,818; 4/10 Falsch-Korrekturen → bleibt aus |
| W2 Mismatch | **gemessen** | 300 Sonden unverändert 14,3 %/91,2 %; Guard, kein Hebel |
| W1 Cross-Product | **erledigt** | 8 Diagnosefragen, 8/8 valide, R 0,875/M 0,492; Set im Repo |
| W3 Answer-Support | **gemessen** | 78/99 = 0,788; Spring Boot nur 0,333; 99 LLM-Labels |
| W4 Release-Gate | **erledigt** | `scripts/release-check.sh` + `eval-gate.sh` + Doku |
| W5 Snippet-Fallback | **gemessen** | 0,43–1,21 % der Fenster; fast nur deutsche Queries; Robustheit |
| W6 Glossar-Reload | **erledigt** | TTL, `invalidate()`, 46 Tests |
| Online-Metriken | **erledigt** | `kb_stats`: zero_hit_rate, answerable_rate, p50/p95, pro Produkt |
| pi-report lock-frei | **erledigt** | Pre-Spring-Dispatch; läuft bei aktivem serve |
| Eval-Sets/Split | **erledigt** | `questions-typo.yaml`, `questions-cross-product.yaml`, `kb.eval.split` |
| Testzahlen | **erledigt** | README/AGENTS auf 1112 |
| Worktree-Aufräumen | **offen** | destruktiv, braucht Freigabe |
| Korpus-Lint | **analysiert** | 74 Prosa-Artefakte; Fix braucht Rescan, nicht umgesetzt |
| Deployment | **ausgeschlossen** | nicht Teil dieses Auftrags |

**Tests:** `1112, Failures: 0, Errors: 0, Skipped: 6`. Release-Gate für die fünf
Standard-Sets: alle Deltas 0,000. Typo-Set ist diagnostisch und nicht Teil des
Release-Gates.

## 11. Offene Entscheidungen

1. `auto-scope` nach Messlauf standardmäßig an? Erst nach `ignore-product`-Vergleich.
2. Dokument-Autoritätsstufen fachlich bestätigen (Reference > Guide > Redbook ist
   eine Hypothese, keine Messung).
3. Wird `supported_rate` ein Release-Gate oder bleibt es ein Diagnosewert?
4. Soll `product_mismatch` auch `confidence` auf 0 setzen oder nur `answerable=false`?
   Dieser Plan setzt beides, weil ein fremdes Produkt kein Teilbeleg ist.

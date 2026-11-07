---
status: active
updated: 2026-11-06
supersedes: []
---

# Evidenz, Provenienz und Tabellen-Verifikation

Diese Planung reagiert auf die externe Bewertung vom 2026-11-06 (Gesamtnote
8,3/10). Sie optimiert **nicht** auf die Note, sondern auf die drei Stellen, an
denen die Bewertung eine belastbare Entscheidung verhindert:

1. Der laufende Index ist keinem Build/Commit zuordenbar.
2. Zitate sind nach einem Re-Ingest still nicht mehr stabil.
3. Tabellenqualität wurde an Suchtreffern statt an Tabellen-Chunks gemessen.

Der bestehende Plan [2026-11-05-pdf-table-quality.md](2026-11-05-pdf-table-quality.md)
bleibt gültig: Er hat die PDF-Tabellenextraktion und den HTML-Renderer
verbessert und den Dev-Re-Ingest abgeschlossen. Dieser Plan ergänzt die
Verifikation und die Retrieval-Seite; er ersetzt keine Parser-Neubewertung.

## Ausgangslage (belegt)

### Index und Korpus

- Dev-DB (`KB_HOME=/home/dominik/rag-mcp/data`): **38 100 Chunks**, 207 Dokumente.
- `SA.chunk` nach Kind: 32 985 `PROSE`, 4 101 `TABLE`, 533 `CODE`, 481 `LIST`.
- Davon PDF-Tabellen: **3 900** mit gespeicherter `<table>`-Präsentation.
- Die übrigen **201** `TABLE`-Chunks sind der Spring-Boot-Anhang (`HTML_DIR`);
  HTML-Quellen erhalten keine Ingest-Präsentation, daher `presentation IS NULL`.
- Tabelle ist damit **10,8 % des Korpus**, nicht „1 von 35“.

### Warum die 34/35-Probe keine Parser-Aussage ist

Die Bewertung sampelte `kb_search`-Treffer zu Tabellenfragen. Das ist eine
**Retrieval**-Stichprobe, keine Extraktionsmessung:

- Ein Treffer kann ein Prosa-Chunk sein, obwohl die Tabelle korrekt als
  `TABLE`-Chunk existiert.
- `chunk_kind` steht pro Treffer zur Verfügung; die Probe hat es nicht
  ausgewertet.
- Snippets sind Ausschnitte und enthalten oft keinen Tabellen-Markup.
- Tabellen-Chunks sind strukturell benachteiligt: atomar, lang, BM25-
  längenormalisiert, Embedding-Truncation bei 512 Tokens, Per-Dokument-Cap 2/4.
- Es gibt **keinen** `chunk_kind`-Filter und keine Kind-Aufschlüsselung in
  `kb_search`/`kb_stats`.

Die DB zeigt das Gegenteil der Bewertung: PDF-Tabellen werden erkannt und zu
100 % als HTML präsentiert. Offen ist, ob die **Zellen** korrekt sind und ob
Tabellen-Evidenz **auffindbar** ist.

### Zitat-Drift ist real, aber der Vertrag ist widersprüchlich

- `kb_search`-Treffer: `id` (Chunk-ID), `citation` als `[doc:Lx-Ly]`,
  `lines`, `chunk_kind`, `section_ordinal`. `index_generation`/`indexed_at`
  liegen nur auf Root-Ebene.
- `kb_get_document(lines=...)` löst zuerst exakt, sonst per größter Überlappung
  auf (`DocumentService.chunkForLines`). Ein veralteter, aber noch überlappender
  Bereich liefert damit **still** einen anderen Chunk.
- `lines_out_of_range` kommt nur bei Bereich außerhalb des Dokuments oder ohne
  jede Überlappung.
- Doku und Tool-Beschreibung versprechen teils „exact passage“ und „stable
  citation“, während der Code bewusst „greatest overlap“ macht.
- `index_generation` ist `index_state.lucene_gen`, ein Wartungszähler: Er wird
  bei jedem Start/Catch-up erhöht, auch ohne geänderte Chunks. Er ist **kein**
  Korpus-Fingerprint.
- `document.content_hash`, `document.rev` und `chunk.chunk_hash` existieren,
  werden aber in MCP-Antworten nicht ausgeliefert.
- `chunk_id` wird bei Re-Ingest eines geänderten Dokuments neu vergeben und
  schlägt dann laut fehl (`unknown_chunk`) statt still falsch aufzulösen.

### Build ≠ HEAD ist erklärt, aber nicht nachweisbar

- Worktree-HEAD: `3c459b0`; Worktree ist **dirty** (PDF-Tabellen + ONNX-Lock).
- Hauptrepo `/home/dominik/rag-mcp` ist clean; die Bewertung hat nur dort
  geschaut. Das erklärt „kein neuer Commit“.
- Laufendes `target/kb.jar`: 137 963 353 Bytes, passt zum Worktree-Build.
- Es gibt keinen `git.properties`-Eintrag, keine Build-SHA und kein
  Dirty-Flag in `kb_health`/`kb_stats`/MCP.

Ohne Build-Stempel ist die +44-%-Zeileninflation von Doc 113 (66 578 → 95 983)
nicht sauber einem Commit oder einer Config zuzuordnen. Sie darf deshalb
**nicht** als Parser-Verbesserung oder -Regression gewertet werden.

### Bewertungsmethodik

Die 8,3/10 ist nicht reproduzierbar:

- Dimensionen sind ungewichtet, überlappen sich (Citation-Mechanik vs.
  Citation-Stabilität) und haben keine Skalenanker.
- Stichproben: 35 Treffer, 9 Gates, 45 gelesene Chunks; keine
  Konfidenzintervalle, keine Zufallsauswahl, keine Negativkontrolle.
- Die Parser-Dimension basiert auf der falschen Population (Suchtreffer).
- Die Note mischt Produktqualität, Betriebszustand und Messbarkeit.

Ersatz: eine Scorecard mit Gewichten, Population, Stichprobengröße,
Konfidenz und harten Gates. Die Note bleibt Kommunikationsmittel, nicht
Steuerungsgröße.

## Umsetzungsstand 2026-11-06

- **P0 umgesetzt:** `git-commit-id-maven-plugin` schreibt `git.properties`,
  `maven-antrun-plugin` schreibt zusätzlich den Worktree-HEAD und den
  `git status --porcelain`-Status nach `git-commit.txt`/`git-dirty.txt`.
  `BuildInfo` (mit `KB_BUILD_*`-Overrides) liefert SHA/Dirty/Zeit/Branch;
  stderr landet in `target/*.err`, nicht im Feld. Ungültige Werte werden zu
  `unknown` normalisiert, statt eine Git-Fehlermeldung als SHA auszugeben.
  `corpus_fingerprint` ist `chunk_count:document_count:max_document_rev:sha256`
  und in `kb_stats`, `kb_health` und `doctor` sichtbar.
  `scripts/deploy-check.sh` vergleicht beide Homes und bricht bei dirty Build
  oder abweichender SHA/Fingerprint ab. Der aktuelle Worktree ist dirty; das
  Skript verweigert deshalb korrekt ein Deployment, bis committet oder bewusst
  mit `KB_BUILD_*` gearbeitet wird.
- **P1 umgesetzt:** `kb_get_document` liefert `line_range_alignment`
  (`exact`/`overlap`), `unaligned_range`, `resolved_citation`,
  `resolved_chunk_id`, `line_range_warning`, `doc_rev`, `content_hash`,
  `chunk_hash`, `index_generation` und `indexed_at`. `chunk_id` ist in Doku und
  Tool-Beschreibung der exakte Anker; `lines` bleibt best effort.
  Tests: `KbToolCatalogContractTest`, `JdbcDocumentRepositoryTest`,
  `BuildInfoTest`.
- **P2 Extraktion/Präsentation umgesetzt:** `kb_stats`/`kb_health` liefern
  `chunks_by_kind`; `TableQualityMeasurementTest` prüft 40 positive und 9
  negative Seiten aus `src/test/resources/table-eval/labels.yaml` (Extraktion,
  Mindestzeilen/-spalten, HTML vs. `<pre>`). Aktuell 40/40 positiv, 0/9
  Fehlpositive. Die 25–40 tabellenspezifischen Retrieval-Queries fehlen noch.
- **P4 teilweise:** Der Markdown-Tabellenpfad durchläuft jetzt den
  Zeichenraster-Guard; 9 Gitter/EBCDIC-Blöcke fallen bewusst auf `<pre>`
  zurück, 3 895 von 3 904 Tabellen bleiben HTML. Feature-Matrizen mit
  Label-Spalte bleiben Tabellen. Die restlichen 2-Spalten-Läufe sind offen.
- **P3 Baseline gemessen:** `scripts/table-retrieval-audit.sh` wertet
  `questions-ibm-table-retrieval.yaml` (28 Fragen) in zwei Varianten aus:

  | Variante | Section@10 | Term@10 | TABLE@10 |
  |---|---:|---:|---:|
  | headed (Frage nennt Heading) | 28/28 | 26/28 | 20/28 |
  | blind (Frage ohne Heading) | 10/28 | 19/28 | 9/28 |

  Die alte 7er-Chunking-Probe (2/7) war zu pessimistisch, weil mehrere Fragen
  in Prosa beantwortbar sind. `TABLE@10` allein unterschätzt den Nutzen, weil
  der Tabelleninhalt auch als Prosa-Chunk im Top-10 liegen kann; `Section@10`
  allein überschätzt ihn, wenn die Frage das Heading nennt. Deshalb bleiben
  alle drei Kennzahlen nebeneinander. Nächster Schritt: kuratierte Blindfragen
  erweitern, dann Filter/Boost messen.
- **P5 Scorecard entworfen:** Gewichte und harte Gates stehen unten; die
  Automatisierung in `eval-gate.sh` fehlt noch.
- **Dev-Re-Ingest 2026-11-07:** Full-Rescan exit 0 (10m42s, 205 Kandidaten,
  0 failed); danach `doctor` READY, 38 100 Chunks und 3 891 PDF-Tabellen mit
  `<table>`-Präsentation. Der DISP-Chunk bleibt `PROSE`: bekannte
  Zweispalten-Lesereihenfolge, kein Tabellenfall.

## Zielbild

- Jede Antwort kann ihren Build und Korpus-Stand belegen.
- Ein Zitat ist entweder exakt (Chunk-ID) oder sichtbar „best effort“
  (Zeilenbereich); stilles Falsch-Auflösen ist ausgeschlossen.
- Tabellenqualität wird auf drei Ebenen gemessen: Extraktion, gespeicherte
  Präsentation, Retrieval. Keine Parser-Änderung ohne diese Baseline.
- Die Bewertung nennt Population, Stichprobe und Unsicherheit.

## Nicht-Ziele

- Keine pauschale Parser-Neunimplementierung.
- Keine Änderung des `[doc:Lx-Ly]`-Formats (bricht Regex-Tests, Web-Deep-Links,
  Copy-Funktionen).
- Kein Table-Boost, bevor die Retrieval-Baseline steht.
- DISP-/Zweispalten-Interleaving, Tabellen in Figures, einzeilige Tabellen und
  Scans bleiben separate Layout-/OCR-Themen.

## Arbeitspakete

### P0 — Provenienz und Korpus-Fingerprint (zuerst)

**Ziel:** Jeder Index ist einem Build und einem Korpus zuzuordnen.

- Build-Identität: `git.commit`, `git.dirty`, `build.time` über
  `git-commit-id-maven-plugin` oder ein kleines `build-info.properties`;
  Ausgabe in `/actuator/info`, `kb_health.details` und `kb_stats`.
- Korpus-Fingerprint: `chunk_count`, `document_count`, `max_document_rev`,
  `content_hash_aggregate` (z. B. SHA-256 über sortierte
  `document.id:content_hash`). In `kb_stats`, `kb_health` und `doctor`; nicht in
  jedem Suchtreffer, um den heißen Pfad nicht mit einem Dokument-Scan zu belasten.
- Deployment-Gate: `scripts/deploy-check.sh` vergleicht Build-SHA + Dirty-Flag
  + Korpus-Fingerprint zwischen Dev und Ziel; bricht bei Abweichung ab.
- Vor dem ersten Messlauf: Worktree committen oder als Patch/Branch einfrieren;
  kein Deployment aus einem dirty Tree.

**Exit:** `kb_health` nennt SHA, Dirty-Flag und Korpus-Fingerprint; zwei
Deployments mit gleichem Fingerprint liefern dieselbe Zitatbasis.

### P1 — Zitat-Vertrag härten

**Ziel:** Kein stilles Falsch-Auflösen mehr, ohne das Format zu brechen.

- `kb_get_document` liefert additiv:
  - `line_range_alignment`: `exact` | `overlap`;
  - bei `overlap` eine Warnung mit angefordertem und aufgelöstem Bereich;
  - `doc_rev`, `content_hash`, `chunk_hash`, `index_generation`, `indexed_at`.
- `kb_search`-Treffer behalten `id`; Doku und Tool-Beschreibung sagen klar:
  `chunk_id` ist der exakte Weg, `lines` ist best effort über Re-Ingests.
- Keine Änderung des Citation-Strings. Optional später `strict_lines=true`,
  das `unaligned_range` als Fehler liefert.
- Tests: exakter Bereich → `exact`; überlappender Fremdbereich → `overlap` +
  Warnung; alter Bereich ohne Überlappung → `lines_out_of_range`; Antwort
  enthält `doc_rev`/`content_hash`/`chunk_hash`.
- Web-Pfad: gleiche Warnung im Reader, mindestens im `?lines=`-Fallback.

**Exit:** Ein veraltetes `[113:L10897-L10918]` liefert sichtbar `overlap` und
den aufgelösten Bereich; ein Client kann die Antwort verwerfen oder neu
suchen, statt falschen Text zu zitieren.

### P2 — Tabellen-Baseline messen (vor jeder Parser-Änderung)

**Ziel:** Die 34/35-Probe durch eine belastbare Messung ersetzen.

- Label-Set `src/test/resources/table-eval/labels.yaml`: 40–60 Seiten,
  stratifiziert:
  - positive: dichte 3+-Spalten-Tabelle, 2-Spalten-Key/Value, mehrseitig,
    headerlos, leere Zelle, umbrochene Zelle, Symbolmatrix;
  - negative: Index/TOC, zweispaltige Prosa, EBCDIC-/Zeichenraster,
    Code-Fragment mit weiten Gaps.
- Extraktionsmetriken: Tabelle erkannt (Recall/Precision), Spalten-/Zeilen-
  Grid, Header, leere Zellen, umbrochene Zellen.
- Präsentationsmetriken auf **gespeichertem** `chunk.presentation`:
  HTML parsebar, Zeilenbreite = Header-Breite, leere `<td>` erhalten, kein
  `<pre>` für positive Labels, kein `<table>` für negative Labels.
- Retrieval-Metriken: 25–40 Fragen, deren Antwort nur in einer Tabellenzelle
  steht; `SearchHit.chunkKind()` auswerten, nicht Snippets. Kennzahlen:
  Table-Evidence Recall@10, MRR@10, Prose-only-Rate.
- Bestehenden `PdfTableQualityAuditTest` weiterverwenden, aber als
  Diagnose kennzeichnen; er ist keine Assertion.

**Exit:** `target/table-audit/inventory.md`, `extraction.md`,
`presentation.md`, `retrieval.md` mit Baseline und Konfidenz. Erst danach
entscheidet P3/P4 über Änderungen.

### P3 — Tabellen-Retrieval only bei belegter Lücke

**Ziel:** Tabellen-Evidenz auffindbar machen, ohne Parser zu verbiegen.

- Zuerst messen, dann entscheiden:
  - `chunk_kind`-Filter/Breakdown in `kb_search`/`kb_stats`;
  - optionaler Table-Boost oder zweiter Retrieval-Zweig für Tabellen;
  - Embedding-/Chunking-Policy für lange Tabellen prüfen (Truncation 512,
    Per-Doc-Cap).
- Nicht-IBM-Tabellen sind absichtlich `PROSE`; die Retrieval-Metrik darf
  „Table-Evidenz“ nicht ausschließlich an `chunk_kind=table` festmachen.

**Exit:** Baseline zuerst; Zielwerte erst nach P2 festlegen (Vorschlag:
Table-Evidence Recall@10 ≥ 0,80, MRR@10 ≥ 0,60, Prose-only ≤ 20 %) und keine
Regression > 0,02 auf IBM-/Chunking-Eval.

### P4 — Parser-Lücken aus Labels, nicht aus Eindrücken

**Ziel:** Nur die belegten Fehlerklassen schließen.

- Restliche 2-Spalten-Läufe (aktuell 82) auf ≤ 30 senken.
- Markdown-Pfad durchläuft den Gitter-Guard (Zeichenraster/EBCDIC).
- Umbruch-/Leerzellen-Fehler nur dort erweitern, wo Labels es belegen.
- Non-IBM-TABLE-vs-PROSE-Policy entscheiden und dokumentieren.

**Exit:** Label-Fehler = 0 in den bearbeiteten Klassen; Audit-Zahlen auf
demselben Korpus; keine Regression bei bereits grünen Labels.

### P5 — Bewertungs-Scorecard statt Note

**Ziel:** 8,3/10 durch nachvollziehbare Gates ersetzen.

- Dimensionen mit Gewicht, Population, Stichprobe, Konfidenz:
  Trefferqualität, Zitatstabilität, Tabellen-Extraktion,
  Tabellen-Präsentation, Tabellen-Retrieval, answerable, Latenz, Betrieb.
- Harte Gates (z. B. Zitat `exact`-Rate, 0 stille Overlaps bei gespeicherten
  Zitaten, 0 Label-Fehlpositive).
- `scripts/eval-gate.sh` um Korpus-/Build-Fingerprint und Tabellenmetriken
  erweitern; Note nur noch aus Gate-Erfüllung ableiten.

**Exit:** Eine Wiederholung der Bewertung nennt SHA, Fingerprint, n, CI und
Gate-Status; die Note ist reproduzierbar.

## Scorecard (P5)

| Dimension | Gewicht | Gate |
|---|---:|---|
| Trefferqualität (IBM/Spring/Chunking) | 25 % | keine Regression > 0,02 gegenüber Baseline |
| Zitatstabilität | 20 % | gespeicherte `chunk_id` exakt; `lines`-Overlap sichtbar |
| Tabellen-Extraktion | 15 % | 40/40 Labels, 0 Fehlpositive |
| Tabellen-Präsentation | 10 % | 0 Zeilenbreiten-Fehler, 0 Gitter als HTML |
| Tabellen-Retrieval | 10 % | Recall@10 ≥ 0,80 nach Baseline |
| Answerability | 10 % | FPR ≤ 10 %, TPR ≥ 90 % |
| Latenz | 5 % | p95 nicht schlechter als Baseline |
| Provenienz/Betrieb | 5 % | Build-SHA + Fingerprint, Deployment nicht dirty |

Die Note ist nur die gewichtete Summe der Gate-Erfüllung; ohne `n`, CI und
Fingerprint wird keine Note vergeben.

## Reihenfolge und Aufwand

| Paket | Abhängigkeit | Aufwand |
|---|---|---:|
| P0 Provenienz | keine | 0,5–1 Tag |
| P1 Zitat-Vertrag | P0 (Fingerprint in Antwort) | 0,5–1 Tag |
| P2 Tabellen-Baseline | P0, Label-Set | 2–3 Tage |
| P3 Tabellen-Retrieval | P2 | 1–2 Tage |
| P4 Parser-Lücken | P2 | 2–3 Tage |
| P5 Scorecard | P0–P4 | 1 Tag |

## Offene Fragen

1. Welcher Build erzeugte `gen 182`? Worktree-Jar-Hash vs. laufendes
   `/app/kb.jar` und Deployment-Log festhalten.
2. Woher kommen +44 % Zeilen in Doc 113? Erst nach Build-Stempel bewerten;
   die Tabellenänderung allein erklärt es nicht.
3. Soll `strict_lines=true` langfristig Default werden? Erst nach
   Migrationsfenster für alte Zitate.
4. Sollen Tabellen einen expliziten Retrieval-Boost bekommen, oder reicht ein
   `chunk_kind`-Filter/Breakdown? Entscheidung nach P2.
5. Non-IBM-PDF-Tabellen: standalone `TABLE` oder weiter in `PROSE`? Entscheidung
   nach P2, nicht vorher.

## Evidenz und Befehle

```bash
# Tabellen-Inventar (Dev-DB, serve gestoppt)
KB_HOME=./data mvn -B -ntp -Dtest=TableQualityMeasurementTest \
  -Dkb.audit.table=true test

# bestehender Extraktions-Audit
mvn -B -ntp -Dtest=PdfTableQualityAuditTest -Dkb.audit.table=true test

# Zitat-Tests
mvn -B -ntp -Dtest=DocumentServiceTest,KbToolCatalogContractTest test

# Korpus-/Build-Fingerprint (nach P0)
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
```

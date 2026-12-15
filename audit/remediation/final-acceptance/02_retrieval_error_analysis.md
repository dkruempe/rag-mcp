# 02 — IBM-Retrieval-Fehleranalyse

**Datensatz:** `questions-ibm.yaml`, 162 Fragen, hybrid, top-10, unscoped
(`ignore-product=true`), Fingerprint `97313:6243:24178:a20a…ff464a`.
**Aktueller Stand:** Recall@10 **0,790** (128/162), MRR@10 **0,632**;
34 Fragen verfehlen den Gold-Abschnitt in top-10. Zusätzlich liegen 37 Treffer
innerhalb top-10, aber nicht auf Rang 1 (MRR-Verluste).
**Vergleich:** Der Ausgangsstand dieser Runde war 0,784/0,626. Die Differenz ist die
Identifier-/Analyzer-Korrektur aus `03_optimization_results.md`, nicht eine
Holdout-Anpassung.

Die vollständige Zeilenliste aller 71 nicht-optimalen Fragen — 34 Recall-Misses und
37 Rang-2-bis-10-Fälle — steht in
[`retrieval_error_analysis.csv`](retrieval_error_analysis.csv). Jede Zeile enthält
Gold-Produkt, Produkt-Evidenz, Top-1, Rang 10, Rang 50 und die Kategorie.

## 1. Kategorien der 34 Recall-Misses

| Kategorie | Anzahl | Bedeutung |
|---|---:|---|
| Produkt-/Versionsambiguität | **15** | Die Evidenz entscheidet kein Produkt (WEAK/AMBIGUOUS/NONE); die Suche bleibt unscoped und die Top-1 kommt aus einem anderen Produkt. |
| Dokument-/Abschnittszuordnung | **13** | Das Gold-Dokument ist in den top-50-Kandidaten, aber die gesuchte Section/Heading wird nicht als Treffer gerankt; teils liegt nur ein Nachbarabschnitt vor. |
| Ranking Failure (Rang 11–50, top-10-Cut) | **6** | Das Gold-Dokument ist vorhanden, liegt aber hinter dem top-10-Fenster; ein anderer Kandidat wird bevorzugt. |
| Candidate Generation Failure | **0** | In diesem Lauf war jedes Gold-Dokument mindestens einmal in top-50. Reine Kandidatengenerierung ist damit nicht die dominierende Ursache. |
| Korpusabdeckung | **0** (Gold-Set) | Alle Gold-Ziele sind im Korpus; die separate `db2-zos`-Codes-only-Grenze bleibt dennoch eine Produktgrenze. |
| Fehlerhafte/mehrdeutige Gold-Referenz | **0 belegt** | Alle 162 Ziele lösen auf; die 13 Mapping-Fälle sind keine ungültigen Gold-Ziele, können aber zu spezifische Heading-Erwartungen enthalten. |

**Wichtige Konsequenz:** Der verbleibende IBM-Abstand ist überwiegend ein
Produkt-/Section-Entscheidungsproblem, nicht „die richtige Seite fehlt im Index“.
Ein höherer Produktprior oder ein breiterer Kandidatenabruf würde deshalb zunächst
die 15 Ambiguitäts- und 13 Mapping-Fälle adressieren müssen.

## 2. Alle 34 Recall-Misses

Die Evidenzspalte zeigt die Top-4-Produkt-Scores `(Rohscore/Coverage)` der
`ProductEvidence`-Entscheidung. `Rang 50` ist der Rang im separaten top-50-Lauf;
`0` bedeutet: auch in top-50 kein Treffer.

| ID | Gold-Produkt | Kategorie | Produkt-Evidenz (Top 4) | Top-1 in top-10 | Rang 50 |
|---|---|---|---|---|---:|
| `db2-lock-table` | db2-luw | Produkt-/Versionsambiguität | db2-luw 1.119, db2-zos 0.850, postgresql 0.776, spring-batch 0.767 | PostgreSQL LOCK | 0 |
| `db2-merge` | db2-luw | Ranking (11–50) | postgresql 1.223, db2-zos 1.151, db2-luw 1.145, cobol 0.985 | PostgreSQL MERGE | 18 |
| `cics-async-start-retrieve` | cics | Produkt-/Versionsambiguität | spring-batch 1.547, cics 1.529, zos 0.919, db2-luw 0.770 | PostgreSQL START TRANSACTION | 0 |
| `cics-define-file` | cics | Ranking (11–50) | cics 1.706, cobol 0.787, zos 0.718, spring-batch 0.661 | CICS Configuring CICS | 13 |
| `cics-de-racf` | cics | Dokument/Section | cics 2.363, zos 1.225, db2-zos 0.609 | CICS RACF Security Guide | 0 |
| `cobol-ident-evaluate` | cobol | Produkt-/Versionsambiguität | cobol 1.077, cics 0.882, kubernetes 0.755, postgresql 0.641 | Choose | 0 |
| `cobol-ident-string` | cobol | Ranking (11–50) | typescript 1.292, cobol 1.274, hlasm 1.074, cics 0.916 | Field Selectors | 11 |
| `cobol-ident-sort` | cobol | Produkt-/Versionsambiguität | db2-zos 1.571, cobol 1.274, spring-batch 0.981, db2-luw 0.863 | Sort a list | 0 |
| `cobol-nat-nested-if` | cobol | Produkt-/Versionsambiguität | clean-code 0.938, cobol 0.886, postgresql 0.711, gradle 0.659 | Test if in sequence | 0 |
| `cobol-nat-binary-search` | cobol | Produkt-/Versionsambiguität | spring-batch 0.934, db2-zos 0.850, zos 0.764, db2-luw 0.751 | PostgreSQL Index Scanning | 0 |
| `cobol-nat-declaratives` | cobol | Dokument/Section | clean-code 1.119, spring-batch 0.987, cobol 0.985, cics 0.919 | PostgreSQL Error Handling | 0 |
| `cobol-nat-inline-perform` | cobol | Produkt-/Versionsambiguität | cobol 1.117, clean-code 0.958, spring-batch 0.762, zos 0.757 | PostgreSQL Source Repository | 0 |
| `cobol-nat-vsam-close` | cobol | Produkt-/Versionsambiguität | cics 1.181, cobol 0.763, spring-batch 0.759, clean-code 0.753 | Blind is closed | 0 |
| `cobol-nat-vsam-add-record` | cobol | Dokument/Section | cics 1.186, cobol 1.121, db2-zos 0.943, zos 0.934 | Update a to-do | 0 |
| `cobol-nat-nested-programs` | cobol | Dokument/Section | zos 1.102, hlasm 1.033, cics 1.031, cobol 0.959 | z/OS Assembler Services | 0 |
| `cobol-de-redefines` | cobol | Produkt-/Versionsambiguität | keine informativen Terme | CICS Developing Applications | 0 |
| `cobol-de-move` | cobol | Dokument/Section | keine informativen Terme | Project Team | 0 |
| `cobol-de-share-data` | cobol | Dokument/Section | keine informativen Terme | Google Sheet | 0 |
| `db2-sql-truncate` | db2-luw | Produkt-/Versionsambiguität | db2-luw 1.028, postgresql 0.998, db2-zos 0.821, cics 0.643 | PostgreSQL DROP TABLE | 0 |
| `db2-sql-create-index` | db2-luw | Produkt-/Versionsambiguität | db2-luw 1.213, postgresql 1.160, db2-zos 1.111, spring-batch 0.556 | PostgreSQL CREATE INDEX | 0 |
| `db2-sql-savepoint` | db2-luw | Produkt-/Versionsambiguität | db2-luw 0.878, spring-batch 0.820, cics 0.750, kubernetes 0.744 | Home Assistant | 0 |
| `db2-sql-explain` | db2-luw | Produkt-/Versionsambiguität | db2-luw 1.296, postgresql 0.908, cics 0.651, db2-zos 0.645 | Db2 Performance Tuning | 0 |
| `db2-sql-create-sequence` | db2-luw | Ranking (11–50) | cobol 1.264, hlasm 0.926, cics 0.882, zos 0.783 | PostgreSQL CREATE SEQUENCE | 14 |
| `db2-sql-listagg` | db2-luw | Dokument/Section | keine informativen Terme | nina | 0 |
| `db2-cmd-restore` | db2-luw | Produkt-/Versionsambiguität | db2-luw 1.263, docker 0.916, spring-batch 0.593, postgresql 0.585 | Restore from full backup | 0 |
| `db2-cmd-reorg-table` | db2-luw | Ranking (11–50) | db2-luw 1.463, db2-zos 1.137, kubernetes 0.690, docker 0.558 | Db2 Performance Tuning | 18 |
| `db2-cmd-load` | db2-luw | Ranking (11–50) | zos 1.374, hlasm 1.313, db2-luw 1.002, cics 0.878 | PostgreSQL LOAD | 11 |
| `db2-ha-hadr` | db2-luw | Dokument/Section | db2-luw 1.184, clean-code 0.968, postgresql 0.782, spring-batch 0.615 | Db2 Data Recovery and HA | 0 |
| `db2-sec-lbac-policies` | db2-luw | Dokument/Section | db2-luw 1.189, kubernetes 0.878, cics 0.694, docker 0.621 | Db2 Security Guide | 0 |
| `db2-plsql-cursor` | db2-luw | Dokument/Section | db2-zos 1.187, db2-luw 1.073, postgresql 1.036, spring-batch 0.763 | Db2 PL/SQL Support | 0 |
| `zos-jcl-disp` | zos | Dokument/Section | zos 1.384, cobol 1.322, hlasm 1.207, cics 1.148 | z/OS Basics | 0 |
| `zos-load-library` | zos | Produkt-/Versionsambiguität | zos 1.206, hlasm 1.162, cobol 0.874, cics 0.836 | PostgreSQL Bug Reporting | 0 |
| `zos-binder-message-exit` | zos | Dokument/Section | zos 1.567, hlasm 1.283, db2-zos 0.998, cobol 0.829 | z/OS Basics | 0 |
| `zos-dataset-naming-de` | zos | Dokument/Section | keine informativen Terme | z/OS Basics | 0 |

## 3. Repräsentative Ursachen

### 3.1 Produkt-/Versionsambiguität

- `db2-lock-table`: db2-luw 1.119 vs. db2-zos 0.850, aber der Clear-Margin von 1.6 wird
  nicht erreicht; PostgreSQL LOCK (0.776) gewinnt im unscoped Ranking. Die beiden
  Db2-Plattformen sind beide oben, die gemeinsame Evidenz reicht nach der aktuellen
  Regel aber nicht für einen `db2`-Scope.
- `db2-sql-truncate` und `db2-sql-create-index`: db2-luw liegt knapp vor PostgreSQL;
  die Evidenz ist ehrlich mehrdeutig, weil dieselben SQL-Begriffe in beiden Handbüchern
  vorkommen. Eine schwellenbasierte Entscheidung wäre hier geraten, nicht gemessen.
- `cobol-nat-binary-search` / `cobol-ident-evaluate`: Die Frage nennt COBOL nicht und
  enthält generische Such-/Kontrollflussbegriffe. Die Statistik sieht COBOL, aber
  Spring Batch, clean-code oder PostgreSQL liegen innerhalb der Ambiguitätsgrenze.
- `zos-load-library`: zos 1.206 vs. hlasm 1.162; der Margin ist zu klein für einen
  Produkt-Scope, obwohl z/OS und HLASM hier benachbart sind.

### 3.2 Dokument-/Abschnittszuordnung

- `db2-ha-hadr`: Das Gold-Dokument (Data Recovery and HA) ist in top-50, aber die
  gesuchte HADR-Section wird von allgemeineren Synchronisations-/Sicherheitsabschnitten
  verdrängt. Das ist keine fehlende Seite, sondern eine Section-Ranking-Frage.
- `db2-sec-lbac-policies` und `db2-plsql-cursor`: Das richtige Handbuch wird gefunden,
  der exakte Gold-Heading aber nicht. Die Heuristik `heading_contains` ist hier
  bewusst streng; ein Treffer auf derselben Seite im Nachbarabschnitt zählt nicht.
- `cics-de-racf`, `cobol-nat-declaratives`, `cobol-nat-vsam-add-record`: Das Gold-Dokument
  ist in top-50, die Section wird aber nicht als besserer Treffer gerankt als ein
  generischer Abschnitt desselben oder eines benachbarten Produkts.

### 3.3 Ranking Failure

- `db2-merge` (Rang 18), `db2-cmd-reorg-table` (18), `cics-define-file` (13),
  `db2-sql-create-sequence` (14), `cobol-ident-string` (11), `db2-cmd-load` (11):
  Der Gold-Abschnitt ist im Kandidatensatz, aber die Fusion/RRF-/BM25-Reihenfolge
  schiebt ihn hinter top-10. Ein reiner Kandidatenabruf hilft hier nicht; es braucht
  eine bessere Ranking-Entscheidung, nicht mehr Kandidaten.

## 3.4 QueryPlanner und QueryExpander

Der `QueryPlanner` erkennt Produktnamen, Identifier, Intents und Db2-Plattformen rein
regelbasiert; er liefert keine Produkt-Statistik. Die `QueryExpander`-Canonical-Rules
(z. B. „delete every row“ → `truncate table`, „share working-storage“ → `external
clause`) sind bewusst produktgebunden und feuern nur, wenn ein Produkt bereits bekannt
ist. Genau deshalb ist die Kette bei produktneutralen IBM-Fragen zirkulär:

- `db2-sql-truncate` wird erst durch `ProductEvidence` als Db2 erkannt; solange die
  Evidenz zwischen db2-luw und PostgreSQL mehrdeutig ist, bleibt die Regel aus und der
  Query-Text enthält nicht das kanonische `truncate table`.
- `cobol-de-move` / `cobol-de-share-data` werden ohne Produkt-Scope nicht auf die
  COBOL-Fachbegriffe (`MOVE`, `EXTERNAL`) abgebildet; die Evidenz sieht für die
  deutschen Wörter keine informativen Terme.

Die Analyse bestätigt damit die Grenze aus dem Abschlussbericht: Weitere Namensregexe
würden das Problem nicht lösen; nötig wären entweder verlässlichere Produkt-Evidenz
oder ein produktunabhängiger, gemessener Kandidaten-/Canonical-Pfad.

## 4. Identifier-Normalisierung

Der wichtigste in dieser Runde behobene Fehler lag **vor** der Ranking-Stufe:
`ProductEvidence` und die per-Produkt-Termstatistik haben Query-Tokens roh als
Lucene-Terme nachgeschlagen. Der Index analysiert Tokens aber mit
StandardTokenizer + LowerCase + ASCIIFolding. Dadurch waren unter anderem
`-803`, `spring.config.import`, `z/OS` und `ß`/Umlaute für die Produktstatistik
unsichtbar. Die Korrektur analysiert den Token mit dem Body-Analyzer und bildet die
Term-Intersection pro Produkt.

Messbare Wirkung:

- Produktzuordnung: **109/112 = 97,32 %** insgesamt, **109/110 = 99,09 %** auf Fragen
  mit Gold-Produkt; vorher 106/109 bzw. 106/107.
- IBM unscoped: Recall@10 0,784 → **0,790**, MRR@10 0,626 → **0,632**.
- Beispiel: `cobol-de-changing-case` wurde durch die korrekte Umlaut-/Analyzer-
  Statistik von einem Miss zu Rang 1.
- Keine neue Fehlzuordnung im Audit; die drei Audit-Fehler bleiben dieselben
  (`de-free-properties`, zwei Fragen ohne Gold-Produkt).

## 5. Holdout-Abgrenzung

Der Holdout wurde in dieser Runde **nicht** zum Tuning verwendet. Er ist mit
`holdout.sha256` eingefroren (`a7b26905…27e57a`, 240 Fragen). Nach dem Einfrieren der
Parameter wurde er einmal bestätigend gemessen: **0,758/0,603**, exakt der
Referenzwert aus dem Vormonat, mit identischem Fingerprint und identischer
Eval-Datei-SHA. Die Fehleranalyse und alle Dev-Vergleiche liefen ausschließlich auf
`questions-ibm.yaml`, Mixed, Spring Boot, Spring Batch, IBM chunking, Deutsch und
Cross-product.

## 6. Bewertung

- Der IBM-unscoped-Zielwert 0,90/0,75 bleibt **nicht erreicht**; das ist keine
  Erfolgsmeldung.
- Die Ursachen sind jetzt quantifiziert: 15 Ambiguitätsfälle, 13 Section-Mapping-Fälle,
  6 Ranking-Fälle. Candidate Generation und Korpuslücken sind im Gold-Set nicht die
  Hauptursache.
- Eine weitere Produkt-Evidenz-Erweiterung (Titel-/Heading-Terme) oder ein
  Top-Produkt-Boost wäre nur mit einem neuen Dev-Messlauf und einer breiten
  Regressionsmatrix vertretbar; ohne diesen Nachweis wurde sie nicht als Default
  aktiviert.

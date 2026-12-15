# 03 — Optimierungsergebnisse und Entscheidungsmatrix

**Regel dieser Runde:** Änderungen nur mit technischer Ursache und messbarer Wirkung;
Holdout nicht zum Tuning; jede Änderung gegen Mixed, Deutsch, Cross-product, Spring Boot,
Spring Batch, IBM scoped und IBM unscoped prüfen. Der Holdout wurde erst nach dem
Einfrieren der Parameter einmal bestätigend gemessen.

## 1. Aktivierte Änderung: Analyzer-/Identifier-Normalisierung in `ProductEvidence`

### Problem

Die per-Produkt-Termstatistik hat Query-Tokens als **rohe** Lucene-Terme nachgeschlagen.
Der Body-Index analysiert Tokens aber mit `StandardTokenizer + LowerCase + ASCIIFolding`.
Damit hatten Identifier und deutsche Sonderzeichen keine Evidenz:

- `-803` wurde als `-803` gesucht, der Index enthält `803`;
- `spring.config.import` wurde als ein Term gesucht, der Index enthält drei Terme;
- `z/OS` und Wörter mit `ß`/Umlauten wurden nicht ASCII-gefaltet;
- `ProductEvidence` konnte dadurch genau die seltenen, produktprägenden Tokens nicht
  verwenden, obwohl `Answerability.contentTokens` sie bereits lieferte.

### Änderung

`LuceneSearchIndex.productTermStats` analysiert den Token jetzt mit dem Body-Analyzer.
Die erzeugten Terme werden pro Produkt als Filter-Intersection gezählt. Der Cache-Key
bleibt der gefaltete Query-Token; die Generation wird vor und nach der Berechnung
geprüft, damit keine Statistik unter einer falschen Generation gecacht wird.

Zusätzlich wurden zwei Randfehler behoben:

- `ProductEvidence.Config.minScore` wird gegen `rawScore` statt gegen den auf 1,0
  normalisierten Score geprüft (der alte Vergleich war toter Code).
- `MultiQueryFusion` verankert den Original-Top-Treffer nur noch, wenn dessen Dokument
  den `maxChunksPerDoc`-Cap nicht bereits ausgeschöpft hat.

### Messung (identischer Fingerprint, hybrid, top-10)

| Set | vorher R/M | nachher R/M | Delta |
|---|---:|---:|---:|
| Holdout 240 unscoped | 0,758 / 0,603 | **0,758 / 0,603** | 0 / 0 (eingefroren, einmal bestätigt) |
| IBM 162 unscoped | 0,784 / 0,626 | **0,790 / 0,632** | **+0,006 / +0,006** |
| Mixed 20 unscoped | 0,950 / 0,850 | 0,950 / 0,850 | 0 / 0 |
| Spring Boot 33 unscoped | 0,879 / 0,712 | 0,879 / **0,697** | 0 / **−0,015** |
| Spring Batch 23 unscoped | 0,957 / 0,922 | 0,957 / 0,922 | 0 / 0 |
| IBM chunking 29 unscoped | 0,862 / 0,776 | 0,862 / 0,776 | 0 / 0 |
| Deutsch 35 unscoped | 0,657 / 0,493 | 0,657 / 0,493 | 0 / 0 |
| Cross-product 8 unscoped | 0,750 / 0,363 | 0,750 / 0,363 | 0 / 0 |
| IBM 162 scoped | 0,969 / 0,852 | 0,969 / 0,852 | 0 / 0 |

Der Spring-Boot-Verlust ist genau eine Query: `de-ssl-keystore` wechselt von Rang 1 auf
Rang 2, weil die nun korrekte Spring-Boot-Evidenz den Query-Scope aktiviert und damit
die produktspezifischen Fusion-Gewichte statt der Unscoped-Gewichte gelten. Recall bleibt
gleich; alle anderen Segmente und der Holdout bleiben unverändert.

**Materialitätsbewertung:** Ein einzelner Rangwechsel ohne Recall-Verlust und ohne
Holdout-Effekt ist kein „erheblicher Nachteil“ im Sinne der Aufgabe, aber er wird
transparent als Trade-off dokumentiert. Die Änderung bleibt Default, weil sie einen
nachgewiesenen Normalisierungsfehler behebt und die Produktzuordnung um drei korrekte
Entscheidungen verbessert. Falls ein Betreiber strikte Segment-MRR-Gleichheit verlangt,
ist die Änderung die einzige aktive Default-Änderung und kann als eine Code-Änderung
zurückgenommen werden; ein verstecktes Config-Tuning gibt es nicht.

### Produktzuordnungs-Audit

| Kennzahl | vorher | nachher |
|---|---:|---:|
| Betrachtete produktneutrale Fragen | 288 | 288 |
| `CLEAR`-Entscheidungen | 109 | **112** |
| korrekt insgesamt | 106 | **109** |
| Genauigkeit insgesamt | 106/109 = 97,25 % | **109/112 = 97,32 %** |
| Fragen mit Gold-Produkt | 107 | **110** |
| korrekt auf Gold-Produkt | 106 | **109** |
| Genauigkeit gelabelt | 106/107 = 99,07 % | **109/110 = 99,09 %** |
| Fragen ohne Gold-Produkt | 2 | 2 |
| neue Fehlzuordnungen | – | **0** |

Die zwei Fragen ohne Gold-Produkt (`unscoped-sb-commit-interval`,
`unscoped-de-log-rotation`) werden im Audit weiterhin als „assigned, aber nicht
bewertbar“ geführt; sie sind keine Fehler im Gold-Nenner. Die einzige echte
Fehlzuordnung bleibt `de-free-properties: postgresql != spring-boot`.

## 2. Nicht aktivierte Optimierungen — Entscheidungsmatrix

| Kandidat | Technische Grundlage | Messbare Wirkung | Risiko / Status | Entscheidung |
|---|---|---|---|---|
| Db2-Plattformen ohne stärkere gemeinsame Evidenz zu `db2` verschmelzen | `db2-lock-table` zeigt db2-luw 1.119 vs. db2-zos 0.850; gemeinsame Evidenz ist nicht stärker | Kein belastbarer Recall-Gewinn; die Ambiguitätsgrenze müsste gesenkt werden | Würde die bewusst konservative Enthaltung aufweichen; keine Messung | **nicht aktiviert** |
| Top-Produkt-Soft-Boost auf Kandidaten bei AMBIGUOUS/WEAK | 15 Ambiguitätsfälle könnten profitieren | Nur 3 der 6 Ranking-Fälle haben das Gold-Produkt in den Evidenz-Top-2; der Rest nicht | Hohes Cross-product-/Mixed-Risiko; kein gemessener Nettonutzen | **nicht aktiviert** |
| Titel-/Heading-Term-DF zusätzlich zur Body-DF | Kandidat aus `13_remaining_work.md` | Nicht gemessen; erfordert neue Indexstatistik und Dev-Matrix | Zusätzliche Posting-Intersections; Rescan-/Cache-Auswirkungen | **zurückgestellt** |
| Weitere Produkt-/Regex-Sammlungen | Keine belastbare neue Evidenz | Keine | Würde die bereits gemessene Regelbasis überdehnen | **verworfen** |
| Multi-Query als Default | Varianten + RRF sind implementiert | Bestehende Messung: IBM 0,735/0,550, Spring Boot 0,818/0,624, Deutsch MRR −0,019 | Negativer Default-Befund | **Default aus** (bleibt opt-in) |
| `db2-zos`-Korpus anreichern | Lizenz-/Produktentscheidung | Nicht messbar in dieser Umgebung | Keine freigegebenen Quellen | **BLOCKED** |
| Answer-Synthesis-Freigabe | Architektur/Verifier vorhanden | Keine echte Provider-Messung | Kein Ollama, kein Docker-Zugriff | **BLOCKED**, `provider=none` |

## 3. Holdout-Disziplin

- Der Holdout wurde nach dem Einfrieren der Parameter genau einmal bestätigend gelaufen.
- Ergebnis: **0,758 / 0,603**, 240/240 gültig, p95 134 ms, identischer Fingerprint,
  Eval-Datei-SHA `a7b26905…27e57a`.
- Es wurden keine Schwellen, Produktprior-Gewichte oder RRF-Parameter nach diesem Lauf
  verändert. Weitere Änderungen an Answer/Multi-Query/EvidenceClusters betreffen den
  Default-Retrieval-Pfad nicht.

## 4. Ergebnis

Die einzige Default-Änderung mit messbarer Retrieval-Wirkung ist die
Analyzer-/Identifier-Normalisierung. Sie verbessert IBM unscoped und die
Produktzuordnung, lässt den Holdout unverändert und kostet eine einzelne
Spring-Boot-Rangposition. Alle anderen diskutierten Hebel bleiben bewusst nicht
Default; die Entscheidungsmatrix ist damit vollständig und nachvollziehbar.

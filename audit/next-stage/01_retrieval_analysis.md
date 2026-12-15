# 01 – Retrieval-Analyse

**Korpus:** 6.243 Dokumente / 97.313 Chunks / 63.798 Sektionen, 22 Quellen,
Fingerprint `97313:6243:24178:a20a203e…ff464a`
**Messungen:** bestehende Eval-Reports (gleicher Fingerprint) plus eigene Läufe auf einer
Korpuskopie. `./data` wurde nicht beschrieben.

---

## 1. Pipeline und Ist-Zustand

```
Query
  → Normalisierung (NFKC, ≤512 Zeichen)
  → Identifier-Erkennung (SQLCODE, SQLSTATE, EXEC CICS, DFH*, CODE-803, dotted keys)
  → Lucene-Escaping
  → Glossar (DE→EN, term_alias, ~170 Begriffe) + kanonische Regeln + Funktionswortfilter
  → Auto-Scope (genau ein genanntes Produkt)
  → BM25 (Top 50, Felder title^3, heading^2, body^1, body_stemmed^1.5)
  → Body-KNN (e5-base, 768, Top 50)
  → optional Tabellen-Branch (nur Lookup-Fragen, dritte RRF-Liste)
  → RRF (k=60, Gewichte produktabhängig)
  → Heading-Token-/Heading-Vektor-Rerank (nur IBM)
  → MMR (λ=0,9) + Doc-Cap
  → Answerability-Gate (v1/v2/mixed/strict/calibrated)
  → Snippet + Zitation
```

Code: `search/SearchService.java:191`, `index/LuceneSearchIndex.java:410`,
`index/LuceneQueryFactory.java`, `search/QueryExpander.java:192`,
`search/AnswerabilityGate.java:54`, `index/MmrDiversifier.java`.

### Gemessener Zustand (alle Werte in dieser Sitzung reproduziert oder aus dem
passenden, datierten Report mit identischem Fingerprint)

| Set | Modus | Filter | Fragen | Recall@10 | MRR@10 | p95 |
|---|---|---|---:|---:|---:|---:|
| IBM 162 | hybrid | produktgescoped | 162 | **0,969** | **0,852** | 148 ms |
| IBM 162 | hybrid | **unscoped** | 162 | **0,728** | **0,546** | 136 ms |
| IBM Chunking | hybrid | gescoped | 29 | 0,966 | 0,847 | 280 ms |
| Spring 33 | hybrid | gescoped | 33 | 0,970 | 0,843 | 140 ms |
| Spring Batch 23 | hybrid | gescoped | 23 | 1,000 | 0,965 | – |
| Mixed unscoped | hybrid | unscoped | 20 | 0,900 | 0,800 | 208 ms |
| Deutsch frei (de-freeform) | hybrid | gescoped | 35 | 0,971 | 0,707 | 174 ms |
| Negativset (strict) | hybrid | – | 300 | FPR **4,67 %** | TPR **93,63 %** | – |

Der Unterschied IBM gescoped/unscoped ist der wichtigste Einzelbefund dieser Analyse:
**−24,1 pp Recall, −30,6 pp MRR** (RET-01).

---

## 2. Befunde

### RET-01 – Der MCP-Default ist der schwächste Pfad (VERIFIED, hohe Schwere)

`kb_search` ruft ohne `product` den ungefilterten Pfad auf. Dort gilt
`rrf-bm25-weight-unscoped=3.0`, `rrf-vector-weight-unscoped=0.4`, der IBM-Heading-Rerank
ist aus, Produktanker und Produkt-Doc-Cap greifen nicht. Auto-Scope hilft nur, wenn die
Frage **genau ein** Produkt nennt.

Messung: IBM 162 identisch, nur `--kb.eval.ignore-product=true`:
**0,728/0,546** statt **0,969/0,852**. Die Tool-Beschreibung rät zu `product`, aber der
Default bleibt der ungefilterte Aufruf. Ein Agent, der nur „How do I lock a table?“
fragt, bekommt ein anderes Qualitätsniveau als ein Mensch, der „Db2“ auswählt.

**Ursache:** Der ungefilterte Pfad ist bewusst konservativ (kein Heading-Boost für
IBM, gedämpfte Vektoren), aber die Produkt-Disambiguierung fehlt. Es gibt keine
Rückfrage und keinen Hinweis „mehrere Produkte passen; bitte wählen“.

**Empfehlung:** (a) `effective_product` im Response, (b) Auto-Scope um Produktnamen in
Titeln/Headings und um deutsche Produktnamen erweitern, (c) bei mehreren plausiblen
Produkten `product_ambiguous=true` + Kandidatenliste, (d) den ungefilterten Pfad mit
einem leichten Produkt-Prior (z. B. Source-Penalty für Home-Assistant bei technischen
Fragen) messbar verbessern. Akzeptanz: IBM unscoped ≥ 0,90/0,75.

### RET-02 – Auto-Scope ist unsichtbar und inkonsistent (VERIFIED, mittlere Schwere)

Antwort auf „How do I start a Db2 subsystem?“ ohne Produkt:

- tatsächlich angewendet: `product=db2` (Log: „Auto-scoped search to product=db2“),
- `filters.product` im Response: **null**,
- Treffer: `db2-luw`, `db2-luw`, `db2-zos`, …,
- `platform_ambiguous`: **false**, weil der *Request*-Produktwert null ist
  (`KbToolCatalog.platformAmbiguous` prüft `ProductScope.isDb2Alias(request.product())`).

Ein Agent kann damit nicht erkennen, dass eine Plattformmischung vorliegt. Bei
explizitem `product=db2` ist `platform_ambiguous=true`; bei Auto-Scope nicht.

**Empfehlung:** `effective_product`, `effective_version`, `platform_ambiguous` auf Basis
des **effektiven** Scopes berechnen; `query_log.product` bleibt die Wahrheit für den
Betreiber.

### RET-03 – Db2-Plattformalias und Korpuslücke (VERIFIED, hohe Schwere)

- `product=db2` ist ein Alias für `db2-luw` + `db2-zos`.
- `db2-zos` enthält **genau ein Dokument**: „Db2 12 for z/OS: Codes“ (3.415 Chunks).
  `db2-luw` enthält neun Dokumente (SQL Reference, Command Reference, Performance
  Tuning, …).
- „Wie starte ich ein DB2-Subsystem?“ mit `product=db2` liefert als Top-4 ausschließlich
  das z/OS-Codes-Buch (Reason Codes), `answerable=true`, Confidence 0,60. Mit
  `product=db2-luw` ist der Top-Treffer `db2start – Start Db2` (richtig).
- „How do I start a Db2 subsystem?“ mit `product=db2` liefert zwar `db2start` als
  Top-1, aber die Seite mischt LUW und z/OS; `platform_ambiguous=true`.

**Ursache:** Der Alias ist als Kompatibilitätspfad gedacht, aber die Suche behandelt
ihn wie ein echtes Produkt mit einem gemeinsamen Ranking. Die z/OS-Codes-Seiten
enthalten „subsystem“, „start“, „reason“ und gewinnen gegen die LUW-Kommandoseite.

**Empfehlung:** (a) Bei `product=db2` immer `platform_ambiguous=true` und eine
Plattformfrage im Text, sobald beide Plattformen im Korpus existieren; (b) Auto-Scope
soll bei einem generischen „Db2“ nicht stillschweigend beide Plattformen mischen,
sondern `db2-luw` als Default vorschlagen (das ist die einzige Plattform mit
vollständigem Korpus) oder nachfragen; (c) Korpusentscheidung: entweder die z/OS-
Administration/Commands-Manuals ingestieren oder `db2-zos` im UI/Agenten als
„nur Codes“ kennzeichnen.

### RET-04 – Mehrprodukt-Fragen werden als unbeantwortbar abgewiesen (VERIFIED, hohe Schwere)

„How does Spring Batch write to a Db2 table?“ (ohne Filter):
`answerable=false`, `reason=entity_absent`, Confidence 0,0; Top-Treffer sind
Spring-Batch-Intro-Seiten, die „Db2“ nicht enthalten. Der strikte Gate prüft die
technische Entität „Db2“ gegen die Top-5-Evidenz und findet sie nicht – obwohl der
Korpus beide Produkte enthält.

Das ist eine **False Negative**-Klasse, die das bestehende Cross-Product-Set nicht
abdeckt: `questions-cross-product.yaml` prüft nur, ob irgendein Dokument aus einem der
Produkte in den Top-10 ist (Titel-Regex), nicht die Antwortbarkeit oder die
Teilantwort.

**Empfehlung:** Mehrprodukt-Fragen in Teilfragen zerlegen (deterministisch: Produkt-
und Verb-Erkennung), pro Teilfrage scopen, Evidenz zusammenführen, `answerable` nur
negativ setzen, wenn **kein** Teil belegt ist; im Response `sub_questions` mit eigenen
Zitaten. Ohne LLM machbar, wenn die Zerlegung regelbasiert bleibt.

### RET-05 – Widersprüchliche Dokumentation liefert Klappentexte (VERIFIED, mittlere Schwere)

„How does Db2 for z/OS differ from Db2 LUW for locking?“ (unscoped):
`answerable=false`, Confidence 0,45; Top-1 „About this information“, Top-2 „Glossary“
aus dem Codes-Buch, Top-3 ein CICS-Performance-Kapitel. Die eigentlichen Lock-Seiten
fehlen in den Top-5.

Zwei Ursachen:

1. Der IBM-Boilerplate-Filter entfernt Contents/Notices/Index/Preface/About this book/
   Bibliography, aber **nicht** „About this information“ und „Glossary“.
2. Die Frage nennt zwei Produkte und eine Vergleichsabsicht; es gibt keine
   Vergleichs-/Konfliktlogik.

**Empfehlung:** Boilerplate-Liste erweitern (produktscoped) und nach dem Ingest per
Doctor-Lint prüfen; für Vergleichsfragen beide Produkte getrennt retrieven und die
Treffer mit `product`/`version` gruppiert zurückgeben, plus `comparison=true`.

### RET-06 – Deutsche Frage kollidiert mit Home-Assistant-Vokabular (VERIFIED, hohe Schwere)

„Tabelle ist gesperrt, was tun?“ (unscoped):
`answerable=false`, Confidence 0,25; Top-1/2 sind Home-Assistant-Seiten
„Lock locked“ / „Lock is locked“ (Smart-Home-Schlösser). Mit `product=db2`:
`answerable=true`, Top-1 `LOCK TABLE` (SQL Reference).

Ursache: Das Glossar expandiert `gesperrt → locked`; die Db2-Evidenz enthält „lock“,
nicht „locked“. Gleichzeitig liefert der ungefilterte BM25-Treffer die HA-Seiten, weil
„locked“ dort wörtlich vorkommt. Die Frage nennt kein Produkt, also greift Auto-Scope
nicht.

**Empfehlung:** (a) Alias `gesperrt → lock` (nicht `locked`) und `Sperre → lock`;
(b) deutsche Produktbegriffe („Datenbank“ → db2, „Transaktion“ → cics) nur bei
eindeutigem Kontext; (c) bei deutscher Frage und technischem Nomen ohne Produkt eine
Scope-Rückfrage oder einen Hinweis „mehrere Produkte möglich“; (d) HA-Dokumente bei
technischen Query-Termen („table“, „lock“, „transaction“) abschwächen.

### RET-07 – Identifier: gute Treffer, aber blinde Flecken und irreführende Vector-Hits (VERIFIED)

- `SQLCODE -803` unscoped und `product=db2-zos`: `answerable=true`,
  `identifier_match`, Top-Treffer Codes-Buch. Mit `product=db2-luw`:
  `answerable=false`, `identifier_absent`, 27 irrelevante BM25-Treffer – weil das
  LUW-Codes-Manual nicht im Korpus ist. Ein Agent bekommt keinen Hinweis „Code nur in
  db2-zos“.
- `DSNTIJMS` (z/OS-Utility, nicht im Korpus): Auto-Mode erkennt den Identifier nicht
  (kein Muster), BM25 hat 0 Treffer, der Vector-Branch liefert CICS-Treffer;
  `answerable=false`, Confidence 0. Die Treffer sind semantischer Müll, bleiben aber
  im strukturierten Response.

**Empfehlung:** Identifier-Muster um IBM-Utility-Namen (`DSNT*`, `DSN*`, `IEB*`,
`IDCAMS`, `DFH*`) erweitern; bei `identifier_absent` und 0 BM25-Treffern die
Vector-only-Hits als `unverified` markieren oder leeren; Cross-Platform-Hinweis
„Code ist nur in db2-zos indexiert“.

### RET-08 – Answerability misst Term-Coverage, nicht Antwortstützung (VERIFIED/OBSERVED, hohe Schwere)

Der Gate entscheidet über die Abdeckung der Query-Inhaltstokens in Titel, Heading und
Volltext der ersten fünf Treffer (`coverage_v1 = 0,6·Top1 + 0,4·Top5`,
`answerable = identifier_anchored || coverage ≥ 0,55`, deutsch 0,40). Lange PDF-Chunks
enthalten viele Wörter; dadurch erreicht auch thematisch falsche Evidenz hohe Werte.

Beleg: „Wie starte ich ein DB2-Subsystem?“ mit `product=db2` → `answerable=true`,
Confidence 0,60, Top-Treffer z/OS-Reason-Codes. Die UI zeigt „The knowledge base can
answer this“ (Screenshot `shots/audit-german-unscoped.png`). Das ist keine Anzeige-
inkonsistenz mehr wie im Vor-Audit, sondern eine **inhaltliche** Fehlaussage.

Die Dokumentation ist ehrlich („confidence is not correctness“), aber die Binäraussage
`answerable` wird vom Agenten als Freigabe gelesen.

**Empfehlung:** Zwei getrennte Signale: `evidence_coverage` (wie heute) und
`answer_support` (neue, strengere Regel: Top-1/2 muss die Entität und die
Frageabsicht tragen; Tabellen-/Code-Treffer nur mit Zellentreffer; bei Mehrprodukt
nur mit Produktübereinstimmung). Der positive Banner darf nur auf `answer_support`
basieren. Ohne neue Messung keine Schwelle ändern.

### RET-09 – Das Negativset ist für den heutigen Korpus ungültig (VERIFIED, hohe Schwere)

`src/main/resources/eval/answerability-negatives.yaml` (300 Probes) beschreibt den
Korpus als „IBM Z manuals + Spring Boot 4.0 / Spring Batch 6.0“. Der aktive Korpus
enthält zusätzlich PostgreSQL, Docker, Kubernetes, Gradle, JUnit, Maven, TypeScript,
Home Assistant und Clean Code.

Fünf der 14 in `answerability.json` gemeldeten False Positives sind heute **korrekte
Antworten** (eigene Gegenproben mit Produktfilter):

| Probe | Heutige Antwort | Ergebnis |
|---|---|---|
| `off-en-01` PostgreSQL autovacuum | „24.1.6 The Autovacuum Daemon“ | `answerable=true`, 0,80 |
| `off-en-27` Docker iptables | „Docker with iptables“ | `true`, 0,667 |
| `off-en-62` Gradle Daemon | „Gradle Daemon“ | `true`, 1,00 |
| `off-de-14` Persistent Volumes | „Persistent Volumes“ | `true`, 0,85 |
| `off-en-20` Conditional Types | „Conditional Types“ | `true`, 0,70 |

Damit ist die veröffentlichte FPR von 4,67 % **keine gültige Schätzung** für den
heutigen Korpus. Die gute Nachricht: Die echte FPR ist vermutlich niedriger. Die
schlechte: Es gibt keine belastbare FPR/TPR für HA, PostgreSQL, Docker, Kubernetes,
Gradle, JUnit, Maven, TypeScript – also für neun Produkte außerhalb von IBM/Spring.

**Empfehlung:** Negativset neu labeln (off-corpus, near-miss, mehrdeutig), je Produkt
schichten, mindestens 50 echte Off-Corpus-Probes pro großem Produkt, 95-%-Wilson-CI,
und die Probes bei Korpuswachstum automatisch gegen den Index prüfen
(`-Dkb.verify.probes=true` existiert bereits).

### RET-10 – Es gibt keinen gemessenen „Support“-Wert (VERIFIED/HYPOTHESIS)

Recall/MRR messen, ob die Gold-Sektion in den Top-k ist. Sie messen nicht, ob die
Passage die Frage beantwortet. Der Passage-Rerank-Report nennt Support@1 0,505 bei
365 ms p95 – und ist deshalb standardmäßig aus. Für die Kernaussage „answerable“ gibt
es keinen entsprechenden, produktweit gemessenen Wert.

**Empfehlung:** `Support@1/@5` als reguläre Metrik einführen, mit einem
deterministischen Rubric (Entität + Antworttyp + Zitat), doppelt annotiert, Cohens κ
berichten. Das ist die Grundlage für RET-08.

### RET-11 – Chunking ist stark, aber lange Chunks verwässern Evidenz (VERIFIED)

350 Token, sektionsgebunden, Code/Tabellen atomar, Katalog-Einträge mit Breadcrumb,
Boilerplate-Filter, Multi-Page-Tabellen. Das ist überdurchschnittlich. Nachteile:
PDF-Chunks können mehrere Seiten umfassen (Snippets 1.200 Zeichen, Chunks bis ~8.000),
und ein einzelner 9,8k-Zeichen-Tabellenchunk ist für bloße Code-Lookups schwach
(PostgreSQL-Report). Für die Coverage-Heuristik sind lange Chunks ein Nachteil
(RET-08).

**Empfehlung:** Keine Änderung ohne Rescan; aber für die Answerability die Evidenz
auf den **besten Absatz** (Passage) statt den ganzen Chunk beziehen; Tabellen-Chunks
an Zeilengrenzen teilen (nur neue Ingests).

### RET-12 – Reranking ist bewusst asymmetrisch (VERIFIED)

Cross-Encoder ist standardmäßig nur für `spring-batch` aktiv (MRR 0,854 → 0,941 bei
p95 284 ms); für IBM gemessen negativ (0,858 → 0,843 bei 370 ms); Passage-Rerank ist
aus (Support 0,505, 279/365 ms). Das ist eine vernünftige, messbasierte Entscheidung –
aber neun Produkte haben keinen Rerank; seine Wirkung ist dort nicht gemessen.

**Empfehlung:** Rerank-Kandidaten pro Produkt nur mit Holdout und Latenzbudget
evaluieren; keine pauschale Aktivierung. Der deterministische Heading-Rerank bleibt
der beste Preis/Leistungs-Hebel für IBM.

### RET-13 – Evidenz- und Zitationsqualität ist die stärkste Eigenschaft (VERIFIED)

`kb_get_document` liefert den vollständigen Chunk (nicht das Snippet), Nachbarn,
`next_chunk_id`, `line_range_alignment`, `resolved_citation`, `truncated`. Die
Zitation `[doc:Lx-Ly]` ist auflösbar, PDF-Seiten sind physisch, Quellzeilen sind
1-basiert. Das ist die Grundlage für jede weitere Intelligenzschicht.

**Empfehlung:** Nicht antasten. Nur ergänzen: `section_ordinal`-Liste (siehe MCP),
`evidence_id` pro Treffer für Cluster/Conflict.

### RET-14 – Query-Expansion ist konservativ, aber additiv und intransparent (VERIFIED)

`QueryExpander` hängt Begriffe an, entfernt nur bei deutscher Frage Funktionswörter,
schützt Identifier und Lucene-Syntax. Beobachtung: „How do I start a Db2 subsystem?“
wird zu „… startup“ ergänzt (kanonische Regel/Anker), ohne dass der Agent sieht,
**welcher** Begriff hinzugefügt wurde (`expanded_query` zeigt den ganzen String).
Zusätze können das Ranking verbessern oder Rauschen erzeugen; es gibt keine
`expansion_terms`-Liste und keine per Term erklärte Herkunft.

**Empfehlung:** `expansion: [{term, source: glossary|canonical|anchor, product}]` im
Response; `expand=false` bleibt der Notausgang. Keine Änderung der Retrieval-Semantik.

### RET-15 – Vektor branch: korrekt gedämpft, aber korpusabhängig fragil (VERIFIED)

e5-base, 768 Dimensionen, `(1+cos)/2`, Query-Cache 256, Result-Cache 64. Ungefiltert
werden Vektoren auf 0,4 gedämpft, weil lange PDF-Chunks nahe am Korpuszentroid liegen.
Das ist richtig, aber es bedeutet: Ohne Produktfilter trägt der Vektor kaum zur
Präzision bei; die Last liegt auf BM25. Genau dort entstehen die HA-Kollisionen
(RET-06) und die Codes-Buch-Treffer (RET-03).

**Empfehlung:** Produkt-Prior aus Query und Korpusstatistik (nicht aus einem LLM),
z. B. Dokumenthäufigkeit der Query-Tokens pro Produkt; das ist deterministisch und
billig. Erst messen, dann defaulten.

### RET-16 – MMR und Doc-Cap sind sinnvoll, aber sie verstecken Sektionen (VERIFIED)

MMR λ=0,9, Cap 2 (IBM 4, HA 6, Clean Code 12); der lexikalische Anker gilt nur
ungefiltert und nur für den BM25-Top-1. Auf dem IBM-Set ist das gemessen optimal; bei
Fragen, deren Antwort in der dritten Sektion desselben Dokuments liegt, kann der Cap
die Evidenz abschneiden.

**Empfehlung:** Keine pauschale Änderung. Aber `section_ordinal`-Sichtbarkeit und
„mehr aus diesem Dokument“ als expliziter Folgeschritt (deterministisch) anbieten.

### RET-17 – Tabellen-Branch ist ein echtes Qualitätsmerkmal (VERIFIED)

Nur für Lookup-Fragen, dritte RRF-Liste, cap-exempt, `table_rank` im Hit. Messung:
TableSectionTerm@10 9/36 → 34/36 (blind), 13/36 → 30/36 (natural). Das ist einer der
größten gemessenen Einzelgewinne.

**Grenze:** Der Branch läuft nur bei Lookup-Form und nur hybrid mit Query-Vektor; bei
„Welche Spalte …“ ohne Lookup-Wort greift er nicht. **Empfehlung:** Intent-Erkennung
auf deutsche/semantische Formen ausweiten und die Trefferzahl im Response erklären
(`table_branch: active|inactive|no_hit`).

### RET-18 – Produktspezifische Optimierung ist messbar, aber überfittinggefährdet (VERIFIED/HYPOTHESIS)

Beispiele: `heading-vector-boost=14.0` kippt `cics-abend-handling` zwischen 13 und 14;
Anker wurden für konkrete Goldfragen formuliert; Home-Assistant-Gewicht 10.0,
Maven 1.5, JUnit 3.0. Die Zahlen sind echt, aber die Sets sind klein (20–37 Fragen) und
wurden nach Sicht der Ergebnisse kuratiert. Es gibt kein eingefrorenes Holdout für die
meisten Produkte.

**Empfehlung:** Pro Produkt ein **vor** dem Tuning eingefrorenes Holdout (≥ 15 Fragen),
das nur zur Freigabe, nie zur Optimierung verwendet wird. Der bestehende Tune/Validate-
Split ist ein Anfang, aber Validate wird vom Optimizer zur Auswahl genutzt.

### RET-19 – Mehrsprachigkeit ist ein Glossar, keine Sprachfähigkeit (VERIFIED)

Deutsch: 0,971/0,707 gescoped (35 freie Fragen), aber unscoped falsch (RET-06).
Andere Sprachen: nicht unterstützt. Der MCP-Text sagt korrekt „English only“. Die
deutsche Schwelle 0,40 und die Funktionswortliste sind pragmatisch, aber die
Erkennung ist eng (nur Funktionswörter, Umlaute, 17 Nomen).

**Empfehlung:** Keine vollständige Mehrsprachigkeit versprechen. Drei Stufen:
(a) DE→EN-Glossar + Scope-Hinweis (heute), (b) deterministische Produkt-/Themen-
Disambiguierung für deutsche Fragen, (c) optional LLM-Übersetzung/Query-Rewrite, aber
nur mit `query_original` + `query_used` und ohne Default.

### RET-20 – Latenz ist single-user gut, Fan-out schlecht (VERIFIED, Details in `04`)

p95 148 ms (IBM, gescoped), 136 ms unscoped; 8 Clients: p50 465 ms, p95 911 ms,
13,6 qps. Der Engpass ist „Rest“ (Lucene + Gates + Query-Log), nicht das Embedding
(30–40 %). Ein Agent, der fünf Suchen parallel startet, sieht p95 nahe 1 s.

---

## 3. Was bereits gut funktioniert

- **Identifier-Treffer** auf IBM (SQLCODE, EXEC CICS, DFH*, COBOL-Verben) – präzise,
  mit Identifier-Boost und Katalog-Breadcrumb.
- **Belegketten:** Chunk-ID, Zeilen, Seiten, Quellzeilen, vollständiger Chunk,
  `next_chunk_id`; das ist die stärkste Funktion des Produkts.
- **Tabellen-Branch** für Lookup-Fragen.
- **Deutsch gescoped:** 0,971 Recall; die verbleibenden Fehler sind Vokabular, nicht
  Struktur.
- **Konservative Fusion:** RRF ohne Score-Vergleich, `score_raw`/`score_boost`,
  `keyword_rank`/`vector_rank`; das ist ehrlich und debugbar.
- **Abbruchverhalten:** `invalid_query` statt 500, `offset_exhausted`, `unknown_product`,
  `unknown_version`, `product_mismatch`, `query_too_generic`.

---

## 4. Evaluierungskonzept (Vorschlag)

### 4.1 Positive Retrieval-Sets

| Achse | Fragen | Kriterium |
|---|---:|---|
| IBM (Db2 LUW, CICS, COBOL, z/OS, HLASM) | ≥ 200 | 1/3 Identifier, 1/3 natürliche Sprache, 1/3 deutsche Paraphrasen; **Holdout vor Tuning einfrieren** |
| Spring Boot / Spring Batch | ≥ 60 | inkl. Konfigurationsschlüssel und Fehlercodes |
| HA, PostgreSQL, Docker, Kubernetes, Gradle, JUnit, Maven, TypeScript | je ≥ 30 | produktgescoped; 10 davon Holdout |
| Mehrprodukt | ≥ 30 | zwei Produkte, Teilfragen, erwartete Route |
| Widersprüche/Versionen | ≥ 20 | beide Seiten müssen in den Top-5 sein, Konfliktmarker erwartet |
| Deutsch/Englisch parallel | ≥ 50 | Delta Recall/MRR und Answerability-Übereinstimmung |

Metriken: Recall@10, MRR@10, nDCG@10, **Support@1/@5** (neuer Rubric), Citation
Resolvable, p50/p95. Jede Zahl mit Corpus-Fingerprint; kein Vergleich über Korpora.

### 4.2 Negative Answerability-Sets

| Klasse | Anzahl | Erwartung |
|---|---:|---|
| Echt off-corpus (Thema fehlt) | 100 | `answerable=false` |
| Near-Miss (Vokabular da, Entität fehlt) | 100 | `false`, `entity_absent`/`identifier_absent` |
| Mehrdeutig (zwei Produkte) | 50 | `false` + `ambiguous` oder Teilantwort |
| Falsches Produkt | 50 | `product_mismatch`, nicht `false` ohne Hinweis |
| Deutsch off-corpus | 50 | `false` |

Bericht: FPR/TPR je Produkt und Sprache, Wilson-95-%-CI, Konfusionsmatrix. Probes
müssen gegen den Live-Index verifiziert werden; ein Probe, dessen Anchor im Korpus
auftaucht, wird **ersetzt**, nicht umetikettiert.

### 4.3 Robustheit

- 30 Typo-/Trennzeichen-Varianten, 20 Operator-/Lucene-Syntax-Fälle,
  20 überlange Queries, 20 leere Filter, 20 Pagination-Grenzen.
- Wiederholbarkeit: identische Query 10× → identische Top-10 (Cache an/aus).

### 4.4 Abnahme

Ein Lauf gilt nur als Freigabe, wenn (a) Fingerprint unverändert, (b) Holdout nicht
im Tuning war, (c) p95 im Budget, (d) FPR/TPR-CI dokumentiert, (e) Support@5 nicht
gefallen ist. Der bestehende `eval-gate.sh` prüft (a) bereits.

---

## 5. Priorisierte Empfehlungen

| ID | Maßnahme | Aufwand | Wirkung | Risiko |
|---|---|---|---|---|
| RET-R1 | `effective_product`/`platform_ambiguous` konsistent, Auto-Scope erweitern | S | hoch | niedrig |
| RET-R2 | Negativset neu labeln + Support-Metrik | M | sehr hoch | mittel (Labels) |
| RET-R3 | Db2-Plattform entflechten, z/OS-Korpus entscheiden | M | hoch | mittel |
| RET-R4 | Mehrprodukt-Zerlegung + Teilantworten | L | hoch | mittel |
| RET-R5 | Deutsche Glossar-/Scope-Korrekturen | S | hoch | niedrig |
| RET-R6 | Boilerplate-Filter „About this information“/„Glossary“ | S | mittel | niedrig |
| RET-R7 | Identifier-Muster (DSNT*, IEB*, IDCAMS) + Cross-Platform-Hinweis | S | mittel | niedrig |
| RET-R8 | Answerability in Coverage + Support trennen | L | sehr hoch | hoch (Kalibrierung) |
| RET-R9 | Holdout-Sets pro Produkt, Tuning/Validate trennen | M | hoch | niedrig |
| RET-R10 | Tabellen-Intent erweitern, Branch-Status im Response | M | mittel | niedrig |

Die Reihenfolge folgt dem Vertrauen: erst die Aussage „answerable“ und der Default-Pfad,
dann Komfort und Abdeckung. Details und Abhängigkeiten: `07_implementation_roadmap.md`.

# 06 – Produktstrategie und Positionierung

**Ausgangspunkt:** RAG-MCP ist heute eine **lokale Evidenz- und Retrieval-Schicht**
für technische Dokumentation, erreichbar über MCP und eine read-only UI. Es ist
**kein** Chatprodukt und **kein** Enterprise-Suchsystem. Diese Entscheidung ist richtig
– sie muss aber deutlicher werden, weil der Name „RAG“ und die Erwartungshaltung der
Zielgruppe auseinanderfallen.

---

## 1. Positionierung

### 1.1 Was das Produkt heute ist

> „Eine lokale, belegbare Wissensbasis für technische Handbücher, die einem Agenten
> oder Menschen die **richtige Passage mit Zitat** liefert – ohne Cloud, ohne
> externes Vector-DB, ohne LLM-Zwang.“

Drei Eigenschaften bilden den Kern:

1. **Evidenz statt Antwort.** Jeder Treffer ist auflösbar (`[doc:Lx-Ly]`, Chunk-ID,
   Seite, Quellzeile); der vollständige Chunk ist nachlesbar.
2. **Lokal und ressourcenschonend.** Ein JVM, Derby/H2, Lucene, ONNX auf der CPU,
   keine ausgehenden Calls.
3. **Messbar.** Goldsets, Negativset, Corpus-Fingerprint, Optimizer, Stage-Timings.

### 1.2 Für wen

| Passt gut | Warum |
|---|---|
| Entwickler/Betrieb mit IBM- (Db2, CICS, COBOL, HLASM, z/OS) und Spring-Doku | PDF-Layout, Kataloge, Codes, Tabellen, Zitate |
| Einzelperson oder kleines Team auf einem Host | Ein Prozess, ein Datenverzeichnis, keine Cluster |
| Agenten-Nutzer (OpenCode, Claude Desktop, IDE) | MCP mit 6 Tools, Hints, Pagination, Deep-Links |
| Datenschutz-/Offline-Anforderungen | Keine Cloud, keine Telemetrie nach außen |

| Passt nicht | Warum |
|---|---|
| Unternehmensweite Suche für Hunderte Nutzer | Single-JVM, ein Lucene-Writer, kein Sharding |
| Multi-Tenant/SaaS | Keine Mandantentrennung, keine per-User-Auth |
| Chat-First-Erwartung | Der Server formuliert keine Antwort (by design) |
| OCR-lose Scans | Kein OCR-Pipeline |
| Hochverfügbarkeit/SLA | Keine Replikation, kein Failover |

**PROD-01 (VERIFIED):** Die README-Fit-Tabelle ist ehrlich und deckt diese Grenzen
weitgehend ab. Sie nennt aber **keine Mindest-RAM-Anforderung** und keine konkrete
Nutzergrenze („einige wenige Nutzer“ bleibt vage); die Messung zeigt p95 0,9 s bei
8 parallelen Clients (PERF-01). Das sollte konkretisiert werden.

---

## 2. Wettbewerbsbild

| Kategorie | Stärken | RAG-MCP im Vergleich |
|---|---|---|
| **Enterprise-RAG** (OpenSearch, Vespa, managed RAG) | Skalierung, Connectors, Auth, Betrieb, teils Synthesis | RAG-MCP gewinnt bei Lokalität, Zitat-Treue, IBM-PDF-Qualität, Betriebsaufwand; verliert bei Skalierung, Multi-User, Connectors, Synthesis |
| **Lokale Chat-RAG-Tools** (AnythingLLM, private GPT, RAGFlow) | Chat-UX, Datei-Upload, einfache Einrichtung | RAG-MCP gewinnt bei Belegqualität, MCP, Messbarkeit, IBM-Spezialfällen; verliert bei Sofortnutzen, Chat, UI-Komfort |
| **MCP-Server für Suche** (Websuche, Doku-Server) | Einfachheit, Reichweite | RAG-MCP gewinnt bei Korpus-Tiefe, Zitaten, Offline; verliert bei Aktualität, Breite, Null-Konfiguration |
| **IBM-eigene Suche/Knowledge Center** | offizieller Inhalt, Aktualität | RAG-MCP gewinnt bei lokaler Kontrolle, Zitaten, Cross-Produkt, Agenten; verliert bei Inhaltspflege, Vollständigkeit |

**PROD-02 (OBSERVED):** Der OpenCode-Harness dieser Sitzung nutzt RAG-MCP als
`kb.intern` mit identischem Korpus. Das ist ein realer Referenzkunde und der beste
Beweis für Agenten-Tauglichkeit – zugleich der beste Testmarkt: Der Agent stellt genau
die Fragen, für die das Produkt gebaut ist.

### 2.1 Wo die Architektur konkurrenzfähig ist

| Eigenschaft | Warum sie trägt | Beleg |
|---|---|---|
| Belegtreue | vollständiger Chunk, Zeilen, Seiten, Quellzeilen, Deep-Links | `01` RET-13, `02` §4 |
| IBM-PDF-Qualität | Layout, Kataloge, Codes, Tabellen, Multi-Heading | `01` RET-11/12/17, `05` §2 |
| Lokaler Betrieb | ein JVM, keine Cloud, keine externe Vector-DB | `04` |
| Messbarkeit | Goldsets, Negativset, Fingerprint, Gates | `01` §4 |
| Agenten-Native | MCP als primäre Schnittstelle, nicht als Wrapper | `02` |
| Tabellen-/Identifier-Suche | Branch + Identifier-Boost, gemessen | `01` RET-07/17 |

### 2.2 Wo echte funktionale Lücken sind

| Lücke | Warum sie für die Zielgruppe zählt | Nicht nur „nice to have“ |
|---|---|---|
| Mehrprodukt-/Vergleichsfragen | IBM-/Spring-Nutzer arbeiten selten in einem Produkt | falsche Absage oder falsches Produkt |
| Ungefilterter Default | Agenten setzen selten Filter | −24 pp Recall |
| Answerability-Semantik | Vertrauen ist das Produkt | positive Fehlaussage |
| Optionale Synthese | der Name „RAG“ weckt Erwartung | ohne Belegprüfung riskant |
| Token-/Kontextkosten | Agenten zahlen Kontext | 3,3k + 3,3k pro Suche |
| Skalierung/Concurrency | „kleines Team“ ist die Zielgruppe | p95 0,9 s bei 8 Clients |

Diese Lücken sind **keine Feature-Wunschliste**, sondern die Stellen, an denen das
heutige Produkt seine eigene Zielgruppe nicht vollständig bedient.

---

## 3. Funktionale Lücken (priorisiert)

| # | Lücke | Zielgruppe | Wirkung | Aufwand |
|---|---|---|---|---|
| 1 | **Keine Antwort-Synthesis** | Endnutzer, Agenten | hoch | L (optional) |
| 2 | **Mehrprodukt-/Vergleichsfragen** | IBM/Spring-Nutzer | sehr hoch | M |
| 3 | **Ungefilterter Default** | Agenten | sehr hoch | S–M |
| 4 | **Answerability-Vertrauen** | alle | sehr hoch | M–L |
| 5 | **Kontext-/Token-Effizienz des MCP** | Agenten | hoch | S–M |
| 6 | **Deutsch ungescoped** | DE-Nutzer | hoch | S |
| 7 | **Keine Query-Vorschläge/Historie** | Endnutzer | mittel | S–M |
| 8 | **Keine Dokumentsuche im Reader** | Endnutzer | mittel | M |
| 9 | **Keine Konflikt-/Versionserkennung** | IBM-Nutzer | hoch | M |
| 10 | **Kein Feedback pro Treffer** | Betreiber | mittel | M |
| 11 | **Kein Zitat-Export** | Wissensarbeiter | mittel | S |
| 12 | **Getrennte Job-Historie** | Betreiber | niedrig–mittel | M |
| 13 | **Kein öffentlicher Korpuskatalog** | Neueinsteiger | mittel | S–M |

Die Reihenfolge ist bewusst nicht „Features sammeln“, sondern **Vertrauen vor Komfort**:
Wer dem `answerable`-Signal nicht traut, braucht keine Vorschläge.

---

## 4. Was bewusst nicht gebaut werden sollte

| Idee | Begründung |
|---|---|
| Multi-Tenant, per-User-Auth, Cluster | Bricht die Einfachheit; kein Zielkunde mit diesem Bedarf. |
| Externe Vector-DB / OpenSearch | Zusatzbetrieb ohne gemessenen Nutzen; Lucene reicht für 100k Chunks. |
| Verpflichtendes Cloud-LLM | Widerspricht Local-First und Datenschutz; optional ja, mandatory nein. |
| Chat-First-UI als Default | Ein Chat ohne Belegprüfung ist das Problem, nicht die Lösung. |
| OCR-Pipeline | Großer Aufwand, andere Zielgruppe; Scans ohne Textlayer bleiben außen vor. |
| Vollständiger Web-Crawler | Roboter-/Rechte-/Qualitätsrisiko; Sitemap-Quellen reichen. |
| Automatische Antwort ohne Zitat | Vertrauensverlust; jede Aussage muss belegt sein. |
| Auto-Tuning ohne Holdout | Die Sets sind klein; Optimizer ist ein Vorschlag, keine Wahrheit. |
| UI-Frameworkwechsel/Redesign | Die visuelle Sprache ist konsistent; kein Nutzerproblem. |
| „Alles überall“-Connectors | Fokus auf technische Doku; Qualität vor Breite. |

---

## 5. Differenzierung und Burggraben

Der Burggraben ist **nicht** das Embedding-Modell und **nicht** Lucene. Er ist die
Kombination aus:

1. **Belegtreue:** vollständiger Chunk, Zeilen, Seiten, Quellzeilen, Deep-Links,
   `next_chunk_id`, `line_range_alignment`.
2. **IBM-PDF-Qualität:** Layout-Extraktion, Katalog-Einträge, Codes, Tabellen,
   Multi-Heading-Split, Boilerplate-Filter – jahrelange Detailarbeit, die ein
   generisches RAG-Tool nicht hat.
3. **Messbarkeit:** Goldsets, Negativset, Fingerprint, Gates, Optimizer.
4. **Agenten-Native:** MCP als primäre Schnittstelle, nicht als nachträglicher
   Wrapper.
5. **Lokalität:** keine Datenabflüsse, kein Betriebsdienst.

Diese fünf Punkte sind schwer zu kopieren, weil sie **Daten- und Prozesswissen** sind,
kein Feature. Die Strategie sollte sie verteidigen, nicht verwässern.

---

## 6. Strategische Optionen

### Option A – „Trusted Evidence Layer“ (empfohlen)

Positionierung: **die verlässlichste lokale Evidenzschicht für Agenten und
Technikteams.** Kein Chat, aber optionale Synthese. Investitionen:

- Vertrauen (Answerability, Support, Plattform-/Mehrprodukt-Disambiguierung),
- Agenten-Vertrag (Token, Fehler, Sektionen, effektives Produkt),
- Korpusqualität (Duplikate, db2-zos, Boilerplate),
- optionale Synthese als Provider-Modus.

**Warum:** Es passt zu den vorhandenen Stärken, zur Zielgruppe und zur
OpenCode-Nutzung. Es ist die geringste strategische Verwässerung.

### Option B – „Local Knowledge Workstation“

Positionierung: Alles-in-einem-Arbeitsplatz mit Chat, Suche, Dokumenten, Admin.
Investitionen: Chat-UI, Feedback, Vorschläge, Export, Job-Historie, Katalog.

**Warum nicht zuerst:** Es konkurriert direkt mit ausgereiften Chat-RAG-Tools und
verliert dort bei UX/Komfort; der Evidenz-Vorteil wird unsichtbar.

### Option C – „Enterprise Search Light“

Positionierung: teamweite Suche mit Auth, Connectors, Skalierung.
**Warum nicht:** Widerspricht der Architektur und den Ressourcen; dafür gibt es
bessere Produkte.

**Empfehlung:** A als Kern, B nur als optionale Präsentationsschicht (Antwort +
Vorschläge), C nicht.

---

## 7. Zielbild in einem Satz

> „RAG-MCP liefert jedem Agenten und jedem Techniker in unter einer Sekunde die
> **belegte, vollständige Passage**, die eine Frage beantwortet – lokal, nachvollziehbar
> und ohne LLM-Zwang; optional formuliert es daraus eine zitierte Antwort.“

---

## 8. Strategische Empfehlungen

| ID | Empfehlung | Begründung |
|---|---|---|
| PROD-R1 | Positionierung schärfen: „Evidence/Retrieval-MCP“, nicht „Chat-RAG“ | Erwartungsmanagement; README/Website |
| PROD-R2 | Optionale Synthese als klarer Modus 3, nicht als Default | löst die RAG-Erwartung ohne Vertrauensbruch |
| PROD-R3 | Ungefilterten Default und Mehrprodukt-Fragen als Top-Investition | größter Qualitätshebel für Agenten |
| PROD-R4 | Answerability in Coverage + Support trennen | Vertrauen ist das Produkt |
| PROD-R5 | Korpusqualität (Duplikate, db2-zos, Boilerplate) vor neuen Connectors | Tiefe vor Breite |
| PROD-R6 | MCP-Token-Budget als Produktmetrik führen | Agenten zahlen Kontext, nicht nur Latenz |
| PROD-R7 | OpenCode/kb.intern als Referenzdeployment dokumentieren | ehrlicher Proof, Dogfooding |
| PROD-R8 | Mindest-RAM und Nutzergrenze konkret dokumentieren | Erwartungsmanagement |
| PROD-R9 | Keine Enterprise-Features ohne Zielkunden | Fokus bewahren |
| PROD-R10 | Feedback/Export erst nach Vertrauensarbeit | Reihenfolge |

Die drei größten qualitativen Sprünge bleiben: **Vertrauen**, **Agenten-Vertrag**,
**optionale Synthese** (siehe `00` und `08`).

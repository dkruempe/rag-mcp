---
status: active
updated: 2026-11-02
supersedes: []
---

# Potenzialanalyse: `kb` — lokale RAG-Wissensbibliothek

**Stand:** 2026-11-02  
**Basis:** Commit `2825b23` (`docs(search): document the passage-rerank delivery decision`)  
**Arbeitsbaum:** `/home/dominik/.local/share/opencode/worktree/31681c/potential-analyse`  
**Auftrag:** Projekt analysieren, Potenziale ableiten, nach größtem Effekt ordnen, dokumentieren.

> **Ergebnis in einem Satz:** Das Projekt ist technisch weit über dem üblichen
> Prototyp-Stand — 1.165 grüne Tests, gemessene Suchqualität, saubere Architektur. Die
> größten unausgeschöpften Potenziale liegen nicht mehr im Retrieval selbst, sondern in
> **Antwortvertrauen, Datenintegrität und Reproduzierbarkeit der Messungen**. Der stärkste
> bereits gemessene Qualitätshebel (Passage-Rerank) ist fertig, aber noch nicht
> ausgeliefert.

**Die fünf Entscheidungen, die den größten Unterschied machen:**

1. **Answerability-Gate härten** — 14,3 % falsche „answerable“-Urteile sind der teuerste
   Fehler des Systems (P1).
2. **`deep`-Modus ausliefern** — der fertige Passage-Rerank verdoppelt den Top-1-Support
   und kostet nur die Clients, die ihn wählen (P2).
3. **Backup vollständig machen** — ohne `raw/` ist ein Restore kein Restore (P3).
4. **Ingestion automatisieren** — eine still veraltete Bibliothek ist gefährlicher als
   eine, die gelegentlich ausfällt (P4).
5. **Messungen fingerprinten und Doku generieren** — sonst optimieren mehrere Agenten
   gegen unterschiedliche Korpora und veraltete Zahlen (P6/P7).

Neu hinzu kommen **P16 (IBM-PDF-Struktur: Inline-Formatierung, Metadaten, Grafiken)**
und **P17 (persistente Status-/Metrik-Snapshots für Dashboard, JUnit, HomeAssistant)**.

---

## 1. Vorgehen und Evidenzbasis

### 1.1 Methode

1. **Struktur lesen:** `README.md`, `AGENTS.md`, `docs/ARCHITECTURE.md`,
   `docs/SEARCH.md`, `docs/OPERATIONS.md`, `docs/DEVELOPMENT.md`, `PLAN.md`,
   `docs/plans/OPTIMIZATION-LOOP.md`, die Entscheidungs- und Review-Dokumente.
2. **Code prüfen:** Paketstruktur, zentrale Klassen, Konfiguration, Schema, CI,
   Docker, Skripte.
3. **Behauptungen verifizieren:** jede Aussage in diesem Dokument hat eine Quelle
   (Datei:Zeile, Messwert oder ausgeführter Befehl). Schätzungen sind als solche
   markiert.
4. **Baseline ausführen:** vollständige Testsuite in diesem Arbeitsbaum.
5. **Priorisieren:** Wirkung × Risikoreduktion × Hebelwirkung, geteilt durch Aufwand
   und Risiko (Heuristik, keine Scheingenauigkeit).

### 1.2 Ausgeführte Verifikation

```text
mvn -B -ntp test
→ Tests run: 1165, Failures: 0, Errors: 0, Skipped: 16
→ BUILD SUCCESS, Total time: 01:11 min
→ exit=0
```

Damit ist der im `README.md:75` behauptete Stand (1.165 Tests, 0 Fehler) für diesen
Commit reproduziert. Die neue Doku-Regel hat den früheren Testzahl-Widerspruch bereits
behoben: `docs/README.md:105` verweist für den aktuellen Stand auf
`target/surefire-reports` und das README.

### 1.3 Grenzen dieser Analyse

- **Kein Live-Korpus:** `data/` ist gitignored und im Arbeitsbaum nicht vorhanden.
  Suchqualität wird aus den dokumentierten Messungen bewertet, nicht neu gemessen.
- **ONNX-Modelle fehlen:** Modellabhängige Tests werden übersprungen (16 Skips). Die
  Latenz- und Qualitätswerte stammen aus den dokumentierten Läufen.
- **Kein Docker-Lauf:** Die Umgebung hat keinen `docker.sock`-Zugriff; Docker- und
  Compose-Aussagen sind Konfigurationsanalyse.
- **Kein Produktionszugriff:** Betriebsrisiken werden aus Code und Runbooks abgeleitet.
- Der Hauptarbeitsbaum `/home/dominik/rag-mcp` enthält uncommittete
  Doku-Umstrukturierungen (`docs/archive/…`). Diese Analyse bewertet den **committeten
  Stand** `2825b23`; die Umstrukturierung ist ein Schritt in die richtige Richtung und
  wird in P7 positiv berücksichtigt.

**Threats to validity:**

- **Construct validity:** Die Support-Metrik (0,596) beruht teils auf Modell-/Persona-
  Labels; der LLM-Pass überschätzt (κ 0,535). Die FPR-Seite ist mit 300 verifizierten
  Negativen belastbarer als die TPR-Seite.
- **External validity:** Alle Qualitätswerte stammen aus einem Dev-Korpus mit 178
  Dokumenten; Produktionskorpora können andere Produktmischungen haben.
- **Internal validity:** Ohne Live-Lauf sind Latenz- und Cache-Aussagen aus Code und
  dokumentierten Messungen abgeleitet, nicht neu gemessen.
- **Conclusion validity:** Die Rangfolge ist eine begründete Heuristik; die Wirkung
  einzelner Maßnahmen (z. B. Scheduler) ist plausibel, aber nicht experimentell belegt.

---

## 2. Projektbild in Zahlen

| Dimension | Wert | Quelle |
|---|---:|---|
| Main-Java-Dateien | 241 | `find src/main/java` |
| Main-LOC | 42.516 | `wc -l` |
| Testklassen | 137 | `find src/test/java` |
| Test-LOC | 29.478 | `wc -l` |
| Tests (main `8997292`) | 1.216, 0 Fehler, 6 Skips | `mvn -B -ntp test` |
| Testlaufzeit | 71 s | ebd. |
| Dokumentation | 43 Markdown-Dateien, ca. 15.000 Zeilen | `docs/**/*.md`, `README.md`, `AGENTS.md` |
| Shell-Skripte | 15 | `scripts/` |
| Konfigurations-Knöpfe | 76 Umgebungs-/Platzhalter-Variablen | `application.yml` |
| Datenbank | Derby 10.17.1.0 (Default), H2 2.3.232 (optional) | `pom.xml` |
| Schema | v5 (`chunk.presentation`, `source_line_*`, `document_asset`) | `DatabaseBootstrap.java:33` |
| Darstellung | Spring: Präsentation + Quelltext-Viewer + Assets; IBM: Blockstruktur, Inline-Stile/Grafiken offen | `docs/archive/plans/2026-11-02-*.md` |
| Suche | Lucene 10.5.2, BM25 + HNSW, e5-base 768 dim | `pom.xml`, `docs/SEARCH.md` |
| MCP | 6 Lese-Tools + 2 optionale Ingest-Tools | `README.md:220-231` |
| Dokumentierter Korpus | 205 Dokumente / 35.837 Chunks (Dev-Index 2026-11-01) | `docs/SEARCH.md:512` |
| Top-1-Support (adjudiziert) | 0,596 (59/99) | `docs/plans/OPTIMIZATION-LOOP.md:17` |
| Answerability FPR/TPR | 14,3 % / 91,2 % (300 Sonden) | `docs/plans/2026-11-01-search-quality.md:435` |

Die vollständige Qualitäts-Baseline (IBM 162, Chunking, Spring, Spring Batch) steht in
`docs/SEARCH.md:532` und wird hier nicht dupliziert.

**Einordnung:** Das ist kein Prototyp. Es ist ein betriebsfähiges Single-Host-System mit
ungewöhnlich hoher Messdisziplin. Die Potenziale liegen entsprechend nicht in
„Grundlagen nachholen“, sondern in der **letzten Meile** und in der **Skalierung der
Arbeitsweise** (mehrere Agenten, mehr Betrieb, mehr Korpus).

**Was bereits gut ist und nicht überoptimiert werden sollte:**

- **Klare Store-Trennung:** Derby/H2 als System of Record, Lucene als jederzeit
  rebuildbarer Index. Dieses Modell trägt alle vorgeschlagenen Änderungen.
- **Ehrliche Messkultur:** Flags bleiben aus, bis eine Messung sie rechtfertigt;
  verworfene Experimente werden dokumentiert (`docs/plans/OPTIMIZATION-LOOP.md`).
- **Defensive Suche:** Ohne Modell fällt `hybrid` sichtbar auf `keyword` zurück; keine
  stillen Fehler.
- **Sicherheitsgrundlage:** CSRF, escapte Inhalte, keine Inline-Scripts, Admin opt-in,
  MCP-Ingest doppelt geschaltet.
- **Strukturerhalt:** Spring-AsciiDoc und IBM-PDF-Blöcke werden als `chunk.presentation`
  vorgerendert (Code, Tabellen, Listen, Prosa); Spring hat zusätzlich Quelltext-Viewer
  und Bild-Assets.
- **Testbarkeit:** 1.216 Tests in ~75 s, In-Memory-DB, keine Netzabhängigkeit — eine
  seltene Kombination.

---

## 3. Wirkungsmodell und Bewertungsraster

### 3.1 Dimensionen

| Dimension | Frage | Warum sie zählt |
|---|---|---|
| **Antwortvertrauen** | Kann ein LLM dem Treffer und dem `answerable`-Urteil trauen? | Kernversprechen des Produkts: prüfbare Belege statt Modellbehauptung. |
| **Datenintegrität** | Überlebt der Korpus einen Restore? | IBM-PDFs sind teilweise nicht reproduzierbar beschaffbar; Verlust ist irreversibel. |
| **Verfügbarkeit** | Bleibt der eine Prozess stabil? | Ein Prozess pro `KB_HOME`; ein nativer Crash ist ein Totalausfall. |
| **Entwicklungsgeschwindigkeit** | Können mehrere Agenten parallel ändern, ohne sich zu blockieren? | Der Auftrag nennt explizit mehrere Agenten; Merge-Kosten sind real. |
| **Betriebskosten** | Wächst der Speicher unbegrenzt? Bleibt der Dienst beobachtbar? | Lokaler Betrieb heißt: niemand räumt hinterher. |

### 3.2 Heuristik

- **Wirkung 1–5:** erwarteter Beitrag zum Produkt- oder Betriebsziel.
- **Aufwand S/M/L:** grobe Umsetzungsschätzung (S ≤ 1 Tag, M ≤ 1 Woche, L > 1 Woche).
- **Risiko:** technisches/regulatorisches Risiko der Umsetzung.
- **Evidenz:** A = gemessen, B = Code/Konfiguration, C = Ableitung.
- **Hebel:** Wirkung pro Aufwand; „hoch“ bedeutet: kleiner Eingriff, großer oder
  vielfacher Nutzen.

Die Reihenfolge ist **nach Wirkung**, nicht nach Aufwand. Quick Wins stehen separat in
Abschnitt 6.

---

## 4. Rangliste der Potenziale

| Rang | Potenzial | Dimension | Wirkung | Aufwand | Risiko | Evidenz | Hebel |
|---:|---|---|---:|---|---|---|---|
| **P1** | Answerability-Gate: FPR 14,3 % → ≤ 5–10 % bei TPR ≥ 90 % | Antwortvertrauen | 5 | M–L | mittel | A | hoch |
| **P2** | `deep`-Modus für Passage-Rerank ausliefern | Antwortvertrauen | 5 | M | niedrig–mittel | A | sehr hoch |
| **P3** | Backup/Restore vollständig: Raw-Blobs + Restore-Prüfung | Datenintegrität | 5 | M | niedrig | B | hoch |
| **P4** | Ingestion-Automatik + Freshness-SLO | Verfügbarkeit/Produkt | 4 | S–M | mittel | B | sehr hoch |
| **P5** | ONNX-/Prozess-Härtung gegen SIGSEGV | Verfügbarkeit | 4 | S–M | niedrig | A/B | hoch |
| **P6** | Messintegrität: Corpus-Fingerprint + Baseline-Pinning | Entwicklungsgeschwindigkeit | 4 | S | niedrig | A/B | sehr hoch |
| **P7** | Dokumentations-Wahrheit: generierter Status + Doc-Lint | Entwicklungsgeschwindigkeit | 4 | S–M | niedrig | A | sehr hoch |
| **P8** | CI-Qualitätsgate: Fixture-Eval, Coverage, SCA/SBOM, Wrapper | Entwicklungsgeschwindigkeit | 4 | M | niedrig | B | hoch |
| **P9** | Retention/GC für Raw-Blobs und `query_log` | Betriebskosten | 3 | S | niedrig | B | hoch |
| **P10** | Observability: Prometheus, SLOs, Alarme | Betriebskosten | 3 | S | niedrig | B | hoch |
| **P11** | PDF-Viewer: Page-Cache statt Voll-Parse pro Seite | Produkt/UX | 3 | M | niedrig–mittel | B | mittel |
| **P12** | Merge-Hotspots entschärfen (`KbProperties`, `KbToolCatalog`) | Entwicklungsgeschwindigkeit | 3 | L | mittel | B | mittel |
| **P13** | Korpus-Hygiene: Navigation/Appendix/Prosa-Artefakte | Antwortvertrauen | 3 | M | mittel | A/B | mittel |
| **P14** | Admin-Security: Rate-Limit, CSP, Audit-Ansicht | Sicherheit | 3 | S–M | niedrig | B | hoch |
| **P15** | Release/Packaging: Version, Tags, Changelog, `jpackage` | Produkt | 2 | M | niedrig | B | niedrig–mittel |

### 4.1 Neue Arbeitsstränge (P16/P17)

Die IDs sind stabil; die Reihenfolge in der Tabelle oben bleibt die Priorität. Die beiden
neuen Stränge sind bewusst getrennt, weil sie andere Dateien und Risiken berühren.

| ID | Potenzial | Dimension | Wirkung | Aufwand | Risiko | Evidenz | Hebel |
|---:|---|---|---:|---|---|---|---|
| **P16** | IBM-PDF: Inline-Formatierung, Metadaten und Grafiken erhalten | Antwortvertrauen/Produkt | 5 | L (phasenweise) | mittel | A/B | mittel |
| **P17** | Persistente Status-/Metrik-Snapshots (JUnit/HomeAssistant-fähig) | Betrieb/Erweiterbarkeit | 4 | M | niedrig–mittel | B | hoch |

**Interpretation der Spitze:** P1–P3 sind die drei Stellen, an denen ein Fehler nicht
nur „schlechter rankt“, sondern **falsch antwortet** oder **Daten verliert**. P4–P8 sind
Verstärker: Sie machen die vorhandene Qualität nutzbar, haltbar und schneller
weiterentwickelbar.

---

## 5. Die größten Potenziale im Detail

### P1 — Answerability-Gate: von 14,3 % auf ≤ 5–10 % FPR

**Befund**

- Der Gate `mixed` erreicht auf 300 Sonden **FPR 14,3 % / TPR 91,2 %**; das Ziel
  „≤ 10 % bei TPR ≥ 90 %“ ist verfehlt
  (`docs/plans/2026-11-01-search-quality.md:435`, `:474`).
- Der strengere Maßstab des historischen MCP-Audits (2026-10-29), „≤ 5 % FPR bei
  TPR ≥ 90 %“, ist ebenfalls nicht erreicht; der beste Betriebspunkt lag bei 4,7 % FPR,
  aber nur 80 % TPR (`docs/archive/reports/2026-10-29-mcp-audit.md:300-339`).
- Die verbleibenden False Positives waren laut Audit **lexikalische Near-Misses**: Die
  Wörter der Frage kommen im fremden Produkt vor, die Entität fehlt. Prosa-FPs bleiben,
  weil die Coverage ungewichtet ist (`docs/archive/reports/2026-10-29-mcp-audit.md:368`).
- Der Gate nutzt bereits erklärbare Regeln (Coverage, Identifier, Produkt-Mismatch,
  `identifier_absent`, `offset_exhausted`); ein absoluter Score-Schwellwert ist bewusst
  verworfen (`src/main/java/org/example/kb/search/Answerability.java:14-75`).

**Warum das die höchste Wirkung hat**

`kb_search` liefert `answerable`/`confidence` an das LLM. Ein falsches `answerable=true`
ist der teuerste Fehler des Systems: Der Client bekommt plausible Belege, die aber aus
dem falschen Produkt oder Abschnitt stammen, und formuliert daraus eine falsche Antwort
mit scheinbar sauberer Zitation. Bei einem Korpus aus IBM-Handbüchern ist die
Wortüberlappung zwischen Db2, CICS und COBOL groß — genau deshalb reicht Coverage allein
nicht.

**Lösungsansatz**

1. **Labels trennen und härten:** Der FPR-Teil ist mit 300 verifizierten Negativen gut
   abgesichert (`docs/archive/reports/2026-10-29-mcp-audit.md:263`). Die TPR-/Support-Seite ist
   teilweise Modell-/Persona-bewertet; der LLM-Pass überschätzt (κ 0,535,
   `docs/plans/OPTIMIZATION-LOOP.md:42`). Ein doppelt annotiertes Positiv-Set (mind. 100) mit
   Cohens κ macht den Trade-off belastbar.
2. **Features ergänzen, nicht Schwellen senken:**
   - Produkt-Prior (vorhanden) + **Dokument-Autorität** (Reference > Guide > Redbook)
     als Feature, nicht als reiner Ranking-Boost.
   - **Heading-Overlap** zwischen Frage und `heading_path` (bereits berechnet, aber
     nicht im Gate genutzt).
   - **Top-1/Top-2-Margin** und **BM25-/Vektor-Einigkeit** als Konfidenz-Feature.
   - **Identifier-Zwang** auch für kommandoartige Fragen (`EXEC CICS …`).
3. **Kalibrierung statt Handschwelle:** `kb.eval.split` (tune/validate) ist vorhanden;
   ein logistisches Modell auf den Features, trainiert nur auf dem Tune-Split, mit
   berichtetem FPR/TPR auf dem Validate-Split.
4. **Fallback-Verhalten:** Wenn das Modell fehlt oder unsicher ist, muss der Gate
   konservativ `answerable=false` liefern; die Treffer bleiben sichtbar.

**Aufwand/Risiko:** M–L. Das Risiko ist ein TPR-Verlust: Strengere Gates verlieren
bereits heute echte deutsche/COBOL-Fragen (`src/main/resources/application.yml:88`).
Deshalb: Tune/Validate, keine Default-Umstellung ohne Messung.

**Messgröße / Definition of Done**

- FPR ≤ 10 % bei TPR ≥ 90 % auf dem eingefrorenen 300-Sonden-Set.
- Zusätzlich ausgewiesen: FPR ≤ 5 % bei TPR ≥ 90 % als Stretch-Ziel.
- `query_log`-Sample: Anteil `answerable=true` mit späterem Nutzer-Feedback (falls
  vorhanden) bzw. manueller Stichprobe.
- Keine Regression der fünf Standard-Eval-Sets.

**Abhängigkeiten:** P6 (Messintegrität) und P7 (Label-Dokumentation), damit die Zahlen
vergleichbar bleiben.

---

### P2 — `deep`-Modus für Passage-Rerank ausliefern

> **Status 2026-11-02:** umgesetzt (MCP/UI, Fallback, Tests); Support@1/p95 auf dem
> Live-Korpus noch nicht neu gemessen.

**Befund**

- Die Passage-Rerank-Kaskade hebt **Top-1-Support von 0,202 auf 0,505** bei
  p50/p95 **279/357 ms** (`docs/plans/OPTIMIZATION-LOOP.md:28`, `:30`).
- Der volle Rerank erreicht **0,596**, kostet aber **4,4 s p95** und ist damit kein
  Default (`docs/plans/OPTIMIZATION-LOOP.md:35`).
- Conditional Trigger wurden gemessen und **verworfen**: Score-Margin und
  BM25-/Vektor-Uneinigkeit sparen genau die Queries, bei denen der Rerank hilft
  (`docs/plans/OPTIMIZATION-LOOP.md:47-48`, `docs/decisions/2026-11-02-passage-rerank.md:20-36`).
- Die Empfehlung liegt fertig vor: **Option C, `mode=deep` als Opt-in**, Default
  unverändert (`docs/decisions/2026-11-02-passage-rerank.md:37-57`).
- `deep` ist im Code **nicht implementiert** (kein `deep` in `SearchRequest`/MCP-Schema;
  `SearchRequest.MAX_TOP_K=20`, `MAX_OFFSET=180`,
  `src/main/java/org/example/kb/domain/SearchRequest.java:18-22`).

**Warum das die zweithöchste Wirkung hat**

Es ist der **größte bereits gemessene Qualitätshebel** des Projekts: mehr als eine
Verdopplung des Top-1-Supports. Weil er opt-in ist, entsteht keine Latenzregression für
bestehende Clients. Der Nutzer (bzw. das LLM) kann bei schwierigen Fragen bewusst
Tiefe kaufen — ein sauberes Produktversprechen statt eines globalen Kompromisses.

**Lösungsansatz**

1. `SearchRequest`/MCP-Schema um `mode=deep` erweitern (additiv, keine Breaking Change).
2. `deep` löst intern auf `hybrid` + `PassageReranker` auf; Produkt-Scope optional.
3. Antwortfelder: `requested_mode=deep`, `mode=hybrid`, `passage_reranked=true`,
   `score_kind=passage_rerank` (oder Score-Felder bewusst weglassen — die Entscheidung
   nennt genau diese Offenheit, `docs/decisions/2026-11-02-passage-rerank.md:59-67`).
4. Fallback ohne Modell: `deep` → `hybrid`, sichtbar im Feld `mode`.
5. UI: Modus-Auswahl „schnell / tief“; MCP: Tool-Beschreibung mit Latenzhinweis.
6. Tests: `deep` ohne Modell fällt zurück; `deep` mit Modell rerankt; `hybrid` bleibt
   ranggleich; MCP-Schema-Validierung.

**Aufwand/Risiko:** M. Risiko niedrig–mittel: Modellpräsenz, Latenz, veränderte
Score-Semantik. Kein Default-Wechsel, daher kein Bestandsrisiko.

**Messgröße / Definition of Done**

- Support@1 ≥ 0,50 im `deep`-Modus auf dem 99-Label-Set.
- p95 ≤ 400 ms (Zielkorridor; 357 ms gemessen).
- `hybrid`/`keyword`/`vector` unverändert (0 Rang-Diffs in den Standard-Sets).
- Kein MCP-Schema-Bruch für bestehende Clients.

**Abhängigkeiten:** P6 (Fingerprint, damit der 0,505-Wert auf dem richtigen Korpus
steht), P1 (Gate muss auch für `deep` gelten).

---

### P3 — Backup/Restore vollständig machen

**Befund**

- `SnapshotService.export` packt **nur die Datenbank** (`derby/kb` bzw. `h2/kb.zip`)
  plus `manifest.json`; `raw/` ist nicht enthalten
  (`src/main/java/org/example/kb/ops/SnapshotService.java:58-103`).
- `AGENTS.md` warnt selbst: Nach einem Restore ohne `raw/` liefern die PDF-Endpunkte
  **404**, bis die Blobs kopiert oder die Dokumente neu eingelesen werden
  (`AGENTS.md`, „Sources and ingestion“; `README.md:318-320` beschreibt nur den
  DB-Backup ohne Lucene).
- Raw-Blobs sind content-addressed und werden **nie gelöscht**
  (`src/main/java/org/example/kb/ingest/fetch/FileBlobStore.java:26-45`); ein Restore
  kann alte Versionen also nicht rekonstruieren, wenn die Quelle nicht mehr erreichbar
  ist.
- IBM-Handbücher sind urheberrechtlich geschützt, und IBM drosselt Live-Downloads; ein
  erneuter Download ist nicht garantiert (`README.md:335-343`).

**Warum das die höchste Risikowirkung hat**

Ein „Backup“, das die Originale nicht enthält, ist kein Restore, sondern ein
Datenbank-Snapshot. Der Schaden tritt selten ein, dann aber irreversibel: Zitate und
PDF-Links funktionieren nicht mehr, und der Korpus ist möglicherweise nicht
reproduzierbar. Für ein Nachschlagewerk ist das der kritischste Betriebsfehler.

**Lösungsansatz**

1. **Variante A (klein):** Export um ein `raw-manifest.json` mit
   `documentId → rawPath → sha256 → size` erweitern und `scripts/kb-verify-restore.sh`
   um eine PDF-Stichprobe ergänzen (Status + `HEAD /document/{id}/pdf`).
2. **Variante B (vollständig):** `--kb.export.include-raw=true` streamt `raw/` ins ZIP
   (oder in ein separates Volume/Verzeichnis), mit Größen- und Zeitbudget. Standard
   bleibt DB-only, um Backups klein zu halten; die Doku nennt klar, wann A und wann B
   nötig ist.
3. **Restore-Drill automatisieren:** `doctor`/`status` nach Restore prüfen nicht nur
   Derby/Lucene, sondern auch, ob eine Stichprobe von `raw_path` auflösbar ist.
4. **RPO/RTO dokumentieren:** Wie viel Korpusänderung darf verloren gehen? Wie lange
   dauert ein Restore inkl. Rebuild?

**Aufwand/Risiko:** M. Risiko: Backup-Größe (raw kann mehrere GB umfassen) und
Exportdauer. Durch Opt-in, Streaming und Kompression beherrschbar.

**Messgröße / Definition of Done**

- Restore-Drill: 100 % der Stichprobe (z. B. 20 Dokumente) liefert PDF-Status 200.
- Manifest enthält für jedes Dokument `rawPath`/`sha256`; fehlende Blobs werden
  gemeldet, nicht ignoriert.
- Dokumentierte Backup-Strategie: DB-only vs. DB+raw, mit Größen- und Zeitangabe.

**Abhängigkeiten:** P9 (Raw-GC darf keine noch referenzierten Blobs löschen).

---

### P4 — Ingestion-Automatik und Freshness-SLO

> **Status 2026-11-02:** umgesetzt (opt-in Cron, Freshness in Health/Status, Abbruch nach
> Max-Laufzeit); Source-Allowlist und Alarmierung bleiben offen.

**Befund**

- Es gibt **keinen Scheduler im Prozess**; Ingestion läuft über `batch` oder das
  guarded `kb_ingest` im `serve`-JVM (`README.md:348`; kein `@Scheduled`/`cron` in
  `src/main`).
- Laufzeit-Ingestion ist vorhanden und wird über zwei Flags geschützt
  (`kb.admin.enabled` **und** `kb.admin.ingest-enabled`,
  `src/main/resources/application.yml:232-240`), inklusive `AdminJobService` und
  Fortschritt (`kb_ingest_status`).
- Betrieb: Compose startet nur `serve`; ein zweiter `batch`-Container gegen denselben
  Index ist verboten (`docker-compose.yml:1-12`).

**Warum das hohe Wirkung hat**

Eine Wissensbibliothek, die still veraltet, ist gefährlicher als eine, die gelegentlich
ausfällt: Das LLM zitiert eine alte Version mit scheinbar gültigem Beleg. Die manuelle
Erinnerung „jetzt mal wieder `batch` laufen lassen“ ist ein Prozessrisiko, das mit der
Zahl der Quellen wächst. Die technische Grundlage (Laufzeit-Ingest im selben JVM) ist
bereits vorhanden — es fehlt die zeitliche Steuerung und die Sichtbarkeit der Frische.

**Lösungsansatz**

1. **Opt-in-Scheduler** im `serve`-Prozess (Vorschlag): `kb.ingest.schedule.cron`
   (leer = aus), `zone`, `sources`/`products`-Allowlist, `full-rescan=false` als Default.
2. **Guardrails:** Ein-Job-Lock wiederverwenden; bei laufendem Job überspringen;
   maximale Laufzeit; Embedding-Threads 2/Batch 8 erzwingen (ONNX-Sicherheit); kein
   `full-rescan` per Cron.
3. **Freshness sichtbar machen:** `kb_health`/`/status` melden
   `last_successful_ingest`, `age_hours`, `next_run`, `last_error`; Dashboard-Karte.
4. **Admin-UI:** „Jetzt aktualisieren“-Button (existiert implizit über `kb_ingest`),
   plus Zeitplan-Anzeige.
5. **Benachrichtigung:** Bei wiederholtem Fehlschlag DEGRADED + Log/Webhook (optional).

**Aufwand/Risiko:** S–M. Risiko: Ein langer Ingest im `serve`-JVM konkurriert mit
Suchanfragen um CPU/ONNX und kann den p95 treffen. Deshalb: Zeitfenster, Drosselung,
Sichtbarkeit, Default aus. Ein separater Worker-Prozess wäre die saubere
Skalierungsvariante, würde die Ein-Prozess-Architektur aber aufweichen und ist für den
aktuellen Umfang nicht nötig.

**Messgröße / Definition of Done**

- Freshness-Lag p95 (Zeit seit letztem erfolgreichen Ingest) < definiertem SLO
  (z. B. 24 h für tägliche Quellen).
- Erfolgsquote der geplanten Läufe ≥ 99 %; jeder Fehlschlag ist in `kb_health` sichtbar.
- Such-p95 während eines geplanten Ingests bleibt unter dem vereinbarten Gate
  (z. B. ≤ 2× Baseline).

**Abhängigkeiten:** P5 (ONNX-Stabilität), P10 (Metriken/Alarme).

---

### P5 — ONNX- und Prozess-Härtung gegen SIGSEGV

**Befund**

- `threads=4`/`batch-size=16` führten zu einem **nativen SIGSEGV in
  `libonnxruntime.so`**; die sicheren Werte sind 2/8 (`AGENTS.md:76`, `README.md`).
- Die Defaults sind inzwischen 2/8
  (`src/main/resources/application.yml:152`), aber beide Werte sind über
  Umgebungsvariablen/CLI frei änderbar. Ein Operator kann den Prozess mit einer
  „Optimierung“ zum Absturz bringen.
- Es gibt **einen Prozess pro `KB_HOME`**; ein Crash beendet Suche, UI und MCP
  gleichzeitig (`README.md:87-90`, `docs/ARCHITECTURE.md:226-243`).
- Compose hat `restart: unless-stopped` (`docker-compose.yml`), aber ein Neustart löst
  nicht die Ursache und kann bei wiederholtem Crash eine Schleife erzeugen.

**Warum das hohe Wirkung hat**

Ein nativer Crash ist aus Java nicht abfangbar. Die einzige Verteidigung sind
**Wertebegrenzung, Selbsttest und Isolation**. Bei einem lokalen Dienst, den mehrere
Clients gleichzeitig nutzen, ist ein Absturz während einer Ingestion besonders
schädlich: Der Index kann in einem Zwischenzustand sein, und der Rebuild dauert.

**Lösungsansatz**

1. **Harte Obergrenzen im Code:** `threads` auf ≤ 2 und `batch-size` auf ≤ 8 clampen
   (oder Start verweigern mit klarer Meldung), unabhängig von der Konfiguration.
2. **Startup-Selbsttest:** Ein fester Satz wird embedded; bei Ladefehler oder Exception
   fällt der Dienst auf `keyword` zurück und meldet DEGRADED (kein harter Startabbruch).
   Ein nativer SIGSEGV lässt sich so nicht abfangen — dafür sind die Guardrails und die
   Isolation da.
3. **JVM-Flags:** `-XX:ErrorFile=$KB_HOME/logs/hs_err_pid%p.log`,
   `-XX:+HeapDumpOnOutOfMemoryError`, `-XX:HeapDumpPath=…`; im Dockerfile/Entrypoint
   dokumentieren.
4. **Supervisor-Policy:** Compose `restart: on-failure:5` statt `unless-stopped` plus
   Healthcheck, damit eine Crash-Schleife sichtbar wird.
5. **Mittelfristig:** Embedding in einen separaten Worker-Prozess auslagern (Isolation,
   eigener Speicher, kontrollierter Neustart) — größerer Eingriff, nur wenn die
   Guardrails nicht reichen.

**Aufwand/Risiko:** S für 1–4, M für 5. Risiko niedrig.

**Messgröße / Definition of Done**

- 72 h Dauerbetrieb ohne `hs_err_pid*.log` bei Standard- und Grenzwert-Konfiguration.
- Startup-Selbsttest vorhanden; `kb_health` meldet `embedding: fallback` bei Ausfall.
- Crash-Schleife wird nach 5 Versuchen gestoppt und ist im Health-Status sichtbar.

**Abhängigkeiten:** Keine; kann sofort umgesetzt werden.

---

### P6 — Messintegrität: Corpus-Fingerprint und Baseline-Pinning

**Befund**

- `EvalReport` enthält `generatedAt`, `evalFile`, `topK`, `mode`, Metriken und
  Ergebnisse — aber **keinen Korpus-Fingerprint**: keine Dokument-/Chunk-Zahl, keine
  Index-Generation, keinen Watermark, keinen Commit, kein Modell
  (`src/main/java/org/example/kb/eval/EvalReport.java:10-31`).
- `scripts/eval-gate.sh` ordnet Reports über den **Basename** der Eval-Datei zu; bei
  gleichem Dateinamen aber anderem Korpus vergleicht es also Äpfel mit Birnen.
- Genau dieser Effekt ist dokumentiert: Spring fiel von 0,902 auf 0,795, **weil 29 neue
  Spring-Dokumente im Dev-Korpus lagen**, nicht wegen einer Code-Änderung
  (`docs/plans/2026-11-01-search-quality.md:425-437`).
- Die Dokumentation enthält dadurch mehrere, scheinbar widersprüchliche Metriktabellen
  (IBM 0,994/0,870 vs. 0,988/0,858 vs. 0,981/0,865), die jeweils auf anderen
  Korpusständen beruhen (`docs/SEARCH.md:532-577`, `README.md:203-221`).
- `docs/SEARCH.md` nennt 205 Dokumente / 35.837 Chunks (Dev-Index 2026-11-01), 35.371
  Chunks für die Runde-4-Baseline und 34.791 für den 2026-10-28-Snapshot. Diese Zahlen
  sind Korpusstände, keine Code-Regression.

**Warum das hohe Hebelwirkung hat**

Das Projekt trifft Entscheidungen ausschließlich über Messungen („kein Default-Wechsel
ohne Messung“, `docs/plans/OPTIMIZATION-LOOP.md:9`). Wenn die Messung nicht eindeutig sagt,
**welcher Korpus** gemessen wurde, sind Regressionen nicht von Korpuswachstum zu
unterscheiden. Das führt zu falschen Schlüssen, verschwendeten Experimenten und
Vertrauensverlust in die eigene Baseline — besonders bei mehreren Agenten, die
gleichzeitig an Qualität arbeiten. Der Fix ist klein und wirkt auf **jede** künftige
Messung.

**Lösungsansatz**

1. `EvalReport` erweitern:
   ```text
   corpus: { documents, chunks, sections, indexGeneration, watermark }
   commit, appVersion, schemaVersion
   embeddingModel, rerankModel
   ```
   Die Werte sind über `StatsService`, die `index_state`-Tabelle und
   `DocumentRepository` verfügbar.
2. `eval-gate.sh`: Fingerprint vergleichen. Bei Abweichung **nicht** still vergleichen,
   sondern `exit 2` mit klarer Meldung („Baseline gehört zu anderem Korpus“) oder
   bewusstes `--allow-corpus-drift`.
3. **Baseline pro Korpus-Hash** ablegen (`data/eval/baseline/<fingerprint>/…`), nicht
   global.
4. `eval-summary.md` aus den Reports generieren (eine Tabelle, ein Stand, ein Link).
5. In `docs/SEARCH.md` nur noch die **aktuelle** Tabelle führen; alte Tabellen als
   historisch markieren (die Umstrukturierung im Hauptarbeitsbaum geht bereits in diese
   Richtung).

**Aufwand/Risiko:** S. Risiko niedrig. Keine Verhaltensänderung der Suche.

**Messgröße / Definition of Done**

- 100 % der neuen Eval-Reports enthalten den Fingerprint.
- `eval-gate.sh` verweigert den Vergleich bei abweichendem Fingerprint.
- Jede Zahl in `docs/SEARCH.md` ist einem Fingerprint/Commit zuordenbar.
- Kein „unerklärter Delta“-Fall mehr in Review-Dokumenten.

**Abhängigkeiten:** Keine; sollte **vor** P1/P2 laufen.

---

### P7 — Dokumentations-Wahrheit: generierter Status und Doc-Lint

**Befund**

> **Status 2026-11-02:** Die fünf Widersprüche unten sind behoben. Die Tabelle
> dokumentiert den Vorher-Stand; die Referenzdocs sind jetzt untereinander konsistent.
> Die Doku-Reform hat Front Matter, Lifecycle-Regeln und `scripts/check-docs.sh`
> bereits eingeführt. Offen bleibt die generierte Statusdatei und der automatische
> Abgleich von Zahlenclaims.

Die Dokumentation ist umfangreich (41 Dateien ohne diese Analyse, ca. 14.100 Zeilen),
aber war nicht widerspruchsfrei. Beispiele mit direkter Auswirkung auf Agenten und Menschen:

| Widerspruch | Behoben durch |
|---|---|
| Schema-Version | `README.md:41,55`, `docs/README.md:92` und `docs/USAGE.md:72` nennen jetzt **v4**; `docs/ARCHITECTURE.md:164` bleibt die technische Referenz. |
| Cross-Encoder-Default | `README.md:50,291-292,338`, `docs/README.md:95`, `docs/SEARCH.md:438-440,825,831-833` und `docs/USAGE.md:457,505` beschreiben jetzt „nur `spring-batch`“. |
| Compose-DB | `docs/README.md:102`, `docs/USAGE.md:85-90` und `docs/DEVELOPMENT.md:65` nennen jetzt **Derby** als Default. |
| Registry-Variablen | `docs/DEVELOPMENT.md:71-72` und `docs/DOCKER.md:409-432` folgen jetzt dem Workflow (`REG_USER`/`REG_PASS`). |
| Korpusgröße | `AGENTS.md:162-168` trennt jetzt Baseline (35 371), aktuellen Dev-Index (35 837) und den 2026-10-28-Snapshot (34 791). |

`AGENTS.md` sagt selbst: „Do not blindly trust prose metrics or old roadmap/status
sections“ und listet bekannte veraltete Stellen. Das ist ehrlich, aber es verlagert die
Prüfpflicht auf jeden Agenten — und genau das skaliert bei mehreren Agenten nicht.

**Warum das hohe Hebelwirkung hat**

Ein Agent, der `docs/README.md` liest, findet keine eigene Testzahl mehr und muss
`README.md` bzw. `target/surefire-reports` prüfen. Ein Agent, der `README.md` liest, glaubt, der
Cross-Encoder sei aus, und „optimiert“ ihn erneut. Ein Agent, der `docs/README.md` zum
Docker-Setup liest, erwartet H2 und debuggt Derby. Das sind keine kosmetischen Fehler:
Sie kosten Zeit, erzeugen falsche PRs und untergraben die Messdisziplin. Bei einem
einzelnen Entwickler ist das ärgerlich; bei mehreren Agenten ist es ein
Multiplikator für Fehlarbeit.

**Lösungsansatz**

1. **Generierte Statusdatei** `docs/STATUS.md` (oder ein Block in `README.md`), erzeugt
   aus:
   - `mvn test` (Surefire-Summary),
   - `git rev-parse --short HEAD`,
   - `application.yml` (Defaults),
   - dem letzten Eval-Report inkl. Fingerprint (P6),
   - `schema_version` aus der DB.
   Ein Skript `scripts/update-status.sh` schreibt sie; CI prüft, ob sie zum Code passt.
2. **Doc-Lint in CI:** relative Links, Code-Fences, Konfigurationsschlüssel
   (`kb.*` muss in `application.yml` existieren), Zahlenclaims (Testanzahl,
   Schema-Version) gegen die generierte Statusdatei.
3. **Eine Quelle pro Fakt:** `README.md` wird Einstieg + Link; Details bleiben in
   `docs/`. Historische Pläne/Reviews wandern nach `docs/archive/` (im Hauptarbeitsbaum
   bereits begonnen) und tragen einen Status-Header „historisch, nicht aktuell“.
4. **ADR-Index:** `docs/decisions/README.md` mit Datum, Status
   (accepted/superseded), Kontext, Entscheidung, Konsequenz. Die vorhandenen
   `DECISION-*.md` sind schon fast ADRs; es fehlt der Index und der Status.
5. **PR-Vorlage:** „Welche Doku-Aussage ändert sich? Welcher Test/Eval belegt es?“
   Damit Doku-Änderungen nicht nachgelagert, sondern Teil des Diffs sind.

**Aufwand/Risiko:** S–M. Risiko niedrig. Der größte Aufwand ist die einmalige
Konsolidierung, nicht die Technik.

**Messgröße / Definition of Done**

- Doc-Lint grün; keine der oben gelisteten Widersprüche mehr vorhanden.
- `docs/STATUS.md` wird bei jedem Release automatisch aktualisiert.
- Jede Metrik in der Doku nennt Commit/Fingerprint.
- Ein neuer Agent findet in ≤ 10 Minuten den aktuellen Stand (Testzahl, Schema,
  Defaults, letzte Eval).

**Abhängigkeiten:** P6 (Fingerprint), P8 (CI führt den Lint aus).

---

### P8 — CI-Qualitätsgate: Fixture-Eval, Coverage, SCA/SBOM, Wrapper

**Befund**

- Der Gitea-Workflow macht `mvn -B -ntp test`, dann `package -DskipTests`, dann
  Docker-Build/Push (`.gitea/workflows/build-and-push.yml:56-60`).
- **Kein Maven Wrapper** (`mvnw`/`mvnw.cmd` fehlen); Maven wird im CI per `apt-get`
  installiert, mit Fallback-Logik (`.gitea/workflows/build-and-push.yml:18-40`).
  Das ist nicht reproduzierbar und hängt vom Runner-Image ab.
- **Keine Coverage** (kein JaCoCo), **keine statische Analyse** (kein SpotBugs/
  Checkstyle/ErrorProne), **keine Dependency-Schwachstellenprüfung**, **keine SBOM**
  (kein CycloneDX/OWASP) — `pom.xml` enthält nur Spring Boot und Compiler-Plugins.
- **Kein Eval in CI:** `scripts/release-check.sh` überspringt den Eval ohne
  `KB_RELEASE_EVAL=1` und braucht einen lokalen Korpus; auf dem Runner gibt es keinen
  Index (`docs/plans/2026-11-01-search-quality.md:414`).
- Registry-Ziel ist eine **hartcodierte interne IP** (`10.0.0.2:5000`,
  `.gitea/workflows/build-and-push.yml:15`); die Doku nennt andere Variablen.

**Warum das hohe Hebelwirkung hat**

Die Testsuite ist stark, aber sie schützt nur, was sie kennt. Ohne Coverage sieht
niemand, welche Pakete ungetestet sind. Ohne SCA/SBOM weiß niemand, ob eine
Lucene-/PDFBox-/ONNX-Version eine bekannte Lücke hat. Ohne Fixture-Eval kann keine
Ranking-Änderung automatisch geprüft werden — genau deshalb sind Qualitätsregressionen
heute manuell und korpusabhängig. Der Maven-Wrapper ist der billigste Schritt zu
„läuft auf jedem Rechner gleich“.

**Lösungsansatz**

1. **Maven Wrapper** einchecken; CI nutzt `./mvnw -B -ntp verify`.
2. **JaCoCo** zunächst nur als Report (kein Gate), Ziel: Baseline sichtbar machen;
   danach Gate auf geänderte Pakete.
3. **SpotBugs** (oder ErrorProne) mit kleinem, kuratiertem Regelwerk; Start mit
   `-Dspotbugs.failOnError=false`, dann schrittweise verschärfen.
4. **CycloneDX** (`mvn cyclonedx:makeAggregateBom`) und **OWASP Dependency-Check**
   (oder Dependabot/Renovate); SBOM als CI-Artefakt.
5. **Fixture-Eval:** kleines, deterministisches Korpus-Fixture (10–20 Dokumente,
   keyword-only, kein ONNX) + 20 Gold-Fragen; `mvn -Dtest=FixtureEvalTest test` oder
   ein CLI-Lauf im CI. Damit laufen Ranking-Smoke-Tests ohne den großen Korpus.
6. **Docker:** Basisimages per Digest pinnen, `docker build` in PRs, Registry-IP
   konfigurierbar machen (`vars.REGISTRY`), Tags aus Git-Tags ableiten (sobald
   Releases existieren, siehe P15).

**Aufwand/Risiko:** M. Risiko niedrig–mittel (Build-Zeit, Plugin-Rauschen). Der
Fixture-Eval ist der anspruchsvollste Teil, weil er deterministisch sein muss.

**Messgröße / Definition of Done**

- CI läuft mit `./mvnw verify` in < 10 Minuten.
- Coverage-Baseline veröffentlicht; kein Absinken um > 2 pp ohne Begründung.
- 0 High/Critical CVEs in direkten Dependencies (oder dokumentierte Ausnahme).
- Fixture-Eval grün bei jeder PR; Ranking-Delta sichtbar.
- Docker-Build in PRs; Push nur auf `main`/Tags.

**Abhängigkeiten:** P6 (Fixture-Eval braucht Fingerprint), P7 (Statusdatei).

---

### P9 — Retention und GC für Raw-Blobs und `query_log`

> **Status 2026-11-02:** umgesetzt (Dry-Run-Default, Raw-GC, Query-Log-Retention,
> `doctor`-Report); persistierter GC-Verlauf bleibt P17.

**Befund**

- `FileBlobStore.store` schreibt content-addressed, **ohne Delete/GC**
  (`src/main/java/org/example/kb/ingest/fetch/FileBlobStore.java:26-45`). Bei jedem
  Re-Ingest mit geänderten Bytes bleibt die alte Version liegen.
- `query_log` ist append-only; es gibt **keine Retention** im Code
  (`src/main/java/org/example/kb/store/jdbc/JdbcQueryLogRepository.java:20-44`).
  Gespeichert werden `query_text` (bis 2.000 Zeichen) und `expanded_query` — also
  potenziell interne Begriffe, Kundennamen oder Fehlermeldungen.
- Logs sind bereits rotiert (100 MB/Datei, 7 Tage, 700 MB gesamt,
  `src/main/resources/logback-spring.xml:17-22`); für `raw/` und `query_log` fehlt
  das Äquivalent.

**Warum das mittlere–hohe Wirkung hat**

Ein lokaler Dienst läuft jahrelang. Content-addressed Blobs wachsen monoton; jede
Parser-/Chunker-Änderung erzeugt neue Hashes, ohne die alten zu löschen. `query_log`
wächst mit jeder Suche und ist gleichzeitig ein Datenschutzthema. Beides ist billig zu
beheben, solange es klein ist, und teuer, wenn die Platte voll ist.

**Lösungsansatz**

1. `--kb.mode=doctor --prune-raw` (oder ein eigener Modus) berechnet die Menge der in
   `document.raw_path` referenzierten Blobs, vergleicht sie mit `raw/` und löscht
   Unreferenzierte — **nur mit `--dry-run`-Default** und expliziter Freigabe.
2. `query_log`-Retention: `kb.query-log.retention-days` (Default z. B. 180, `0` = aus);
   vor dem Löschen aggregierte Statistik (Counts, p50/p95, answerable-Rate) in eine
   kleine `query_stats_daily`-Tabelle schreiben, damit `kb_stats` weiter funktioniert.
3. Datenschutz: `query_text` optional hashen/truncaten; dokumentieren, was geloggt wird.
4. Betrieb: `doctor` meldet `raw_bytes`, `orphan_bytes`, `query_log_rows`,
   `oldest_query_age`.

**Aufwand/Risiko:** S. Risiko niedrig, wenn Dry-Run und Referenzprüfung vorhanden sind.
**Nicht** löschen, was von einem `DELETED`-Dokument noch für ein Restore gebraucht
werden könnte — deshalb Referenz über alle Dokumente, nicht nur aktive.

**Messgröße / Definition of Done**

- `orphan_bytes` nach GC = 0 (oder dokumentierte Ausnahme).
- `query_log_rows` bleibt unter dem konfigurierten Fenster.
- `doctor` zeigt beide Werte und den letzten GC-Lauf.

**Abhängigkeiten:** P3 (Restore-/Aufbewahrungsstrategie).

---

### P10 — Observability: Prometheus, SLOs, Alarme

**Befund**

- `KbMetrics` existiert und misst Suchlatenz, Treffer, Ingest-Dauer und
  Index-Catch-up (`src/main/java/org/example/kb/ops/KbMetrics.java:1-70`).
- Actuator exponiert `health,info,metrics` (`src/main/resources/application.yml:333`),
  aber es gibt **keinen Prometheus-Registry** in `pom.xml`; damit ist kein
  Standard-Scrape möglich.
- Es gibt kein Dashboard, keine SLO-Definition und keine Alarme. `kb_health` liefert
  eine gute Momentaufnahme, aber keine Zeitreihe.
- `query_log` und `kb_stats` liefern Offline-Kennzahlen (zero-hit, answerable, p50/p95
  pro Produkt) — sie werden aber nicht automatisch ausgewertet.

**Warum das mittlere–hohe Wirkung hat**

Das System hat genau einen Prozess. Ohne Zeitreihen sieht niemand, dass der p95
schleichend steigt, der Index driftet oder die Ingestion seit drei Tagen scheitert.
Die Daten sind bereits da; es fehlt der Export und die Schwellwertdefinition.

**Lösungsansatz**

1. `micrometer-registry-prometheus` hinzufügen; `/actuator/prometheus` freigeben.
2. SLOs definieren:
   - Such-p95 (getrennt nach Modus/Produkt) ≤ 150 ms (IBM/Spring), ≤ 300 ms (deep).
   - Fehlerrate < 0,1 %.
   - Ingest-Erfolgsquote ≥ 99 %; Freshness-Lag < 24 h.
   - Index-Drift (`kb_health`) = 0.
3. Grafana-Dashboard (JSON im Repo) mit den vorhandenen Metriken + `query_log`-Stats.
4. Alarme: `kb_health` DEGRADED, `hs_err_pid*` vorhanden, Disk > 80 %, Ingest-Fehler,
   p95 > SLO für 15 min.
5. Optional: strukturierte JSON-Logs für maschinelle Auswertung.

**Aufwand/Risiko:** S. Risiko niedrig.

**Messgröße / Definition of Done**

- Prometheus scrapet `kb`; Dashboard zeigt die vier SLOs.
- Alarm bei DEGRADED und p95-Verletzung getestet (künstlich ausgelöst).
- MTTD (Mean Time To Detect) < 5 min für einen simulierten Index-Drift.

**Abhängigkeiten:** Keine.

---

### P11 — PDF-Viewer: Page-Cache statt Voll-Parse pro Seite

**Befund**

- `PdfPageService` öffnet für jede **nicht gecachte** Seite das vollständige PDF mit
  `Loader.loadPDF(...)` (`src/main/java/org/example/kb/web/pdf/PdfPageService.java:104`,
  `:173`).
- Der Cache ist klein und flüchtig: 32 Seiten, 16 Bilder, 256 Seitenzahlen
  (`src/main/java/org/example/kb/web/pdf/PdfPageService.java:44-50`). Bei einem
  1.414-Seiten-Dokument (Doc 113, `AGENTS.md`) thrash't der Cache beim Scrollen.
- Der Code kommentiert selbst: „The full document is opened per request with PDFBox“
  (`src/main/java/org/example/kb/web/pdf/PdfPageService.java:33-40`).

**Warum das mittlere Wirkung hat**

Die UI ist der einzige Weg, einen Beleg visuell zu prüfen. Wenn der Seitenwechsel
sekundenlang dauert oder die CPU sättigt, leidet die Kernaufgabe „Zitat nachschlagen“.
Das ist kein Ranking-, sondern ein Erlebnisproblem — aber ein sehr sichtbares.

**Lösungsansatz**

1. **Persistenter Page-Cache:** Extrahierte Einzelseiten-PDFs/PNGs unter
   `$KB_HOME/pagecache/<contentHash>/<page>` ablegen, mit Größenlimit und LRU-Metadaten.
   Bei erneutem Zugriff kein PDF-Parse.
2. **Alternativ: Dokument-Pool:** Eine kleine, synchronisierte Map
   `contentHash → PDDocument` mit begrenzter Größe; PDFBox ist nicht thread-safe, also
   Zugriff serialisieren. Das spart den XRef-Parse, kostet Speicher.
3. **Pre-Rendering optional:** Beim Ingest die ersten N Seiten (oder alle Seiten eines
   als „wichtig“ markierten Dokuments) vorrendern — nur mit explizitem Opt-in, weil
   Speicher/CPU.
4. **Messung:** TTFB pro Seite, Cache-Hit-Rate, CPU während Scroll.

**Aufwand/Risiko:** M. Risiko: Cache-Invalidierung bei Content-Änderung (Hash im Pfad
löst das), Speicherplatz. Niedrig–mittel.

**Messgröße / Definition of Done**

- TTFB p95 für eine neue Seite < 300 ms (heute: voller Parse, Größenordnung
  dokumentieren).
- Cache-Hit-Rate > 80 % beim Scrollen durch 50 Seiten.
- Kein Speicherleck über 1.000 Seitenwechsel.

**Abhängigkeiten:** Keine.

---

### P12 — Merge-Hotspots entschärfen

**Befund**

- Die größten Dateien sind zentral und werden von fast jeder Änderung berührt:
  `KbToolCatalog.java` 1.905 Zeilen, `PdfLayoutExtractor.java` 1.823,
  `KbProperties.java` 1.766, `LuceneSearchIndex.java` 1.269,
  `StructureAwareChunker.java` 870, `SearchService.java` 501.
- `application.yml` hat 346 Zeilen und 76 Konfigurations-Platzhalter.
- Der Suchqualitäts-Plan nennt erwartete Merge-Konflikte genau in
  `KbProperties.java`, `application.yml`, `SearchService.java`,
  `ZeroHitDiagnosis.java` (`docs/plans/2026-11-01-search-quality.md:439-446`).

**Warum das mittlere Wirkung hat**

Bei einem einzelnen Entwickler sind große Dateien vor allem ein Lesbarkeitsproblem.
Bei mehreren Agenten sind sie ein **Serialisierungspunkt**: Jeder Agent, der eine
Eigenschaft oder ein MCP-Tool ändert, fasst dieselbe Datei an. Das erzeugt Konflikte,
Review-Last und „verlorene“ Änderungen. Die Arbeit ist nicht dringend, aber sie
vervielfacht den Nutzen aller anderen Änderungen.

**Lösungsansatz**

1. `KbProperties` in domänenspezifische `@ConfigurationProperties`-Klassen splitten
   (`SearchProperties`, `IngestProperties`, `EmbeddingProperties`, `RerankProperties`,
   `McpProperties`, `AdminProperties`, `EvalProperties`), gemeinsame Basis separat.
   Bindung kompatibel halten (`kb.*` bleibt).
2. `KbToolCatalog` in einen Handler pro Tool + gemeinsame Formatierungs-Helfer
   aufteilen; Tests pro Tool.
3. `application.yml` in Profil-Dateien oder klar kommentierte Blöcke; eine generierte
   Konfigurationsreferenz aus den Metadaten.
4. **Regel für Agenten:** Ein Hotspot pro PR; Änderungen an `KbProperties` und
   `application.yml` in derselben PR, aber getrennt von Suchlogik.

**Aufwand/Risiko:** L. Risiko mittel (Refactor ohne Verhaltensänderung, Bindung,
Tests). Nur mit voller Testsuite und in kleinen Schritten.

**Messgröße / Definition of Done**

- Keine Datei > 800 Zeilen in `config/` und `mcp/`.
- Merge-Konflikte pro Woche sinken (subjektiv, aber messbar über Git).
- Konfigurationsreferenz automatisch generiert.

**Abhängigkeiten:** P7/P8 (Tests und Doku müssen den Refactor absichern).

---

### P13 — Korpus-Hygiene: Navigation, Appendix, Prosa-Artefakte

**Befund**

- Navigationsseiten und der generierte Spring-Boot-Appendix verzerren das Ranking;
  deswegen existieren `navigation-penalty` und `appendix-penalty` (Default 0,5,
  `src/main/resources/application.yml:55`).
- Der Korpus-Lint hat **74 Prosa-Artefakte** gefunden; der Fix braucht einen Rescan und
  ist nicht umgesetzt (`docs/plans/2026-11-01-search-quality.md:517-518`).
- Der Spring-MRR-Einbruch von 0,902 auf 0,795 wurde durch 29 neue Dokumente verursacht,
  nicht durch Code (`docs/plans/2026-11-01-search-quality.md:501`).
- Boilerplate-Filter und Multi-Heading-Split sind bereits aktiv und haben viel gebracht
  (`docs/ARCHITECTURE.md:74-121`).

**Warum das mittlere Wirkung hat**

Jedes Navigationselement, das als Chunk im Index liegt, kann eine Antwort „gewinnen“,
obwohl es keine Antwort enthält. Penalties sind ein Pflaster; die saubere Lösung ist,
solche Seiten gar nicht erst zu indexieren. Das ist ein Qualitätshebel, der ohne
Ranking-Tuning wirkt — aber er braucht einen Full-Rescan und ist riskant, weil er
echte Inhalte treffen kann.

**Lösungsansatz**

1. Ingest-Filter für erkennbare Navigationsseiten (Antora `index.adoc`, „Previous/Next“,
   reine Linklisten) und generierte Appendizes — **produktspezifisch**, opt-in.
2. `doctor`-Lint erweitern: Link-Dichte, fehlende Prosa, wiederholte Boilerplate;
   Report mit Beispielen.
3. A/B auf dem vollständigen Eval-Set; erst dann Default ändern.
4. Rescan-Plan: `--kb.full-rescan=true`, Embedding-Threads 2/Batch 8, Doctor danach.

**Aufwand/Risiko:** M. Risiko mittel (False Removals). Nur mit A/B und Rollback
(`rebuild-index` reicht nicht, weil der Filter beim Parsen greift).

**Messgröße / Definition of Done**

- Anteil Navigations-Chunks im Index < 1 %.
- Prosa-Artefakte < 10 (heute 74).
- Kein Rückgang von Recall/MRR in den fünf Standard-Sets.

**Abhängigkeiten:** P6 (Fingerprint), P8 (Fixture-Eval).

---

### P14 — Admin-Security: Rate-Limit, CSP, Audit-Ansicht

**Befund**

- Der Backlog nennt offen: **Login-/Job-Start-Rate-Limit**, Audit-Ansicht,
  OIDC/Reverse-Proxy (`docs/plans/README.md:38`; Herkunft:
  `docs/archive/plans/2026-10-26-admin-ui.md:10`).
- CSRF ist aktiv, Frame-Options `SAMEORIGIN`, Session 60 min
  (`src/main/java/org/example/kb/admin/AdminSecurityConfiguration.java:31-70`).
- Es gibt **keine Content-Security-Policy**; nur `X-Content-Type-Options: nosniff` bei
  PDF-Endpunkten.
- MCP-Token ist standardmäßig leer; im Container bindet der Dienst auf `0.0.0.0`,
  veröffentlicht aber nur Loopback (`docker-compose.yml`). Ein Fehlsetup (Port
  veröffentlicht, Token leer) öffnet Suche und ggf. Ingest.

**Warum das mittlere Wirkung hat**

Das System ist lokal, aber nicht notwendigerweise single-user. Admin-Rechte erlauben
Ingest, Rebuild, Backup und Quellenänderung. Ein fehlendes Rate-Limit ist bei
Loopback-Betrieb verkraftbar, bei Reverse-Proxy/OIDC aber ein echtes Risiko. CSP ist
billig und passt zur „keine Inline-Scripts“-Architektur.

**Lösungsansatz**

1. Login-Rate-Limit (z. B. 5 Fehlversuche/Minute, Lockout 15 min) und Job-Start-Limit.
2. CSP-Header (`default-src 'self'; img-src 'self' data:; style-src 'self';
   script-src 'self'`) — die App hat keine Inline-Scripts/CDNs.
3. Audit-Ansicht für Admin-Jobs und sicherheitsrelevante Aktionen (Login, Quelle
   ändern, Import, Rebuild).
4. Startup-Warnung/Refuse, wenn `kb.mcp.host` nicht Loopback ist und `KB_MCP_TOKEN`
   leer.
5. Doku: Reverse-Proxy-/OIDC-Variante beschreiben.

**Aufwand/Risiko:** S–M. Risiko niedrig.

**Messgröße / Definition of Done**

- Security-Header-Scan zeigt CSP, `X-Content-Type-Options`, `Referrer-Policy`.
- Rate-Limit-Test: 6. Fehlversuch wird blockiert.
- Audit-Log enthält die fünf kritischen Aktionen.
- Kein Start mit `0.0.0.0` + leerem Token ohne Warnung.

**Abhängigkeiten:** Keine.

---

### P15 — Release/Packaging: Version, Tags, Changelog, `jpackage`

**Befund**

- Version ist `0.1.0-SNAPSHOT` (`pom.xml`); es gibt **keine Git-Tags**
  (`git tag` leer).
- Kein Changelog, keine Release Notes, kein `jpackage`-Paket; das `README.md` nennt
  `jpackage` als offen (`README.md:358`).
- Docker-Tags: `sha-<short>` und `latest`, optional Git-Tag
  (`.gitea/workflows/build-and-push.yml`). Das ist ein guter Anfang, aber ohne
  Semver-Tag ist „latest“ die einzige stabile Referenz.

**Warum das niedrige–mittlere Wirkung hat**

Für den lokalen Betrieb ist ein Jar ausreichend. Für Weitergabe, Rollback und
Support ist ein versionierter Release mit Changelog und reproduzierbarem Image aber
wichtig. Es ist kein Qualitätshebel, sondern Betriebshygiene.

**Lösungsansatz**

1. Semver einführen; `main`-Merge → `x.y.z`-Tag → Image-Tag + Release Notes.
2. Changelog aus Conventional Commits generieren (die Commit-Historie ist bereits
   sauber).
3. `jpackage` optional für macOS/Windows/Linux; nicht prioritär.
4. Image-Digest im Release dokumentieren.

**Aufwand/Risiko:** M. Risiko niedrig.

**Messgröße / Definition of Done**

- Jeder Release hat Tag, Changelog, Image-Digest und SBOM.
- Rollback auf den vorherigen Tag ist in < 5 Minuten möglich.

---

### P16 — IBM-PDF: Formatierung, Metadaten und Grafiken erhalten

> **Status 2026-11-03:** P16.1/P16.2 umgesetzt (Inline-Spans, Metadatenkopf); P16.3
> umgesetzt (PDF-Rastergrafiken als `document_asset`, lazy im Reader). Nachbesserung:
> gemischte Prosa-/Code-Chunks verloren ihre Spans, weil plain-Segmente keinen
> Span-Beitrag lieferten; behoben, COBOL-Code mit zwei Leerzeichen wird jetzt als
> `<pre>` gerendert. Kleingesetzte Syntaxdiagramme sind ein eigener `syntax-block`
> (Stand 2026-11-03: 836 Code- und 236 Syntax-Blöcke). P16.4 (Layout-Treue) bleibt offen.

**Befund**

- Spring ist strukturell weit: `AsciiDocParser` → `chunk.presentation` → Suche/Reader;
  Quelltext-Viewer und `document_asset` für Bilder sind vorhanden
  (`docs/archive/plans/2026-11-02-usability-ascii-structure.md`).
- IBM-PDFs haben seit `8997292` **Blockstruktur** in `chunk.presentation`
  (`Code`, `Table`, `List`, `Prose`) über `PdfChunkPresentationRenderer` und
  `ChunkBodyRenderer` (`docs/archive/plans/2026-11-02-ibm-pdf-structure.md`).
- Aber die **Inline-Formatierung** fehlt: `PdfLine` kennt nur `bold`/`monospaced`, kein
  italic (`src/main/java/org/example/kb/ingest/parse/PdfLine.java:20-33`); `PdfBlock`
  verwirft Stilinformation vollständig (`PdfBlock.java:17`); `PdfChunkPresentationRenderer`
  rendert nur `chunk.text()`/`kind()` (`src/main/java/org/example/kb/ingest/present/PdfChunkPresentationRenderer.java:15-22`);
  `ChunkBodyRenderer` rendert Blockstruktur, aber keine Inline-Auszeichnung
  (`src/main/java/org/example/kb/present/ChunkBodyRenderer.java:1-120`).
- **Grafiken** bleiben laut Abgrenzung ausschließlich im Seiten-Viewer
  (`/document/{id}/pdf/view?page=N`), nicht im Treffer oder Reader.
- **Metadaten** (Heading-Level, Caption, Produkt/Version, Seitenmarker) erscheinen im
  Reader nur als `heading_path` bzw. Zitatzeile, nicht im Präsentationsfragment.

**Ziel**

1. **Inline-Formatierung:** bold/italic/monospace aus PDF-Fonts als
   `<strong>`/`<em>`/`<code>`; Überschriften mit Level; Captions; Seitengrenzen.
2. **Metadaten:** `heading_path`, Produkt/Version, Seitenbereich und Quellen-Metadaten
   im Chunk-Kopf; Zitattexte bleiben unverändert.
3. **Grafiken:** PDF-Bilder (XObjects) beim Ingest extrahieren, im BlobStore ablegen und
   im Reader/Suchtreffer lazy anzeigen; der Seiten-Viewer bleibt Original-Fallback.
4. **Performance/Qualität:** Chunk-Text, Hash, Embeddings und Lucene bleiben unverändert;
   keine Eval-Regression; begrenzter Ingest-Overhead; Reader liest nur vorgerendertes
   HTML plus Asset-URLs.

**Architektur (phasenweise)**

- **P16.1 Inline-Spans:** `PdfLine` um `italic` erweitern; `PdfBlock`/`NormBlock` um
  optionale `Span`-Liste (Text, bold, italic, mono) ergänzen; `text()` bleibt die
  Wahrheit für Chunking/Retrieval. `PdfLayoutExtractor` füllt Spans aus den
  `TextPosition`-Fonts; `ChunkDraft` trägt sie nur für die Präsentation.
- **P16.2 Metadaten/Captions:** `PdfChunkPresentationRenderer` rendert Chunk-Kopf
  (Heading-Pfad, Seiten, Produkt/Version) und Caption-Blöcke; `ChunkBodyRenderer`
  rendert die Spans.
- **P16.3 Grafiken:** `PdfImageExtractor` (PDFBox `PDResources`/`PDImageXObject`)
  extrahiert Rasterbilder pro Seite, begrenzt Größe/Anzahl und schreibt sie in den
  BlobStore; neue Tabelle `document_graphic` (`doc_id`, `page`, `ordinal`, `blob_path`,
  `mime`, `width`, `height`) oder Erweiterung von `document_asset`; Endpoint
  `/document/{id}/graphic/{page}/{ordinal}`; Reader zeigt `<figure loading="lazy">`
  für den Seitenbereich, Suchtreffer optional ein Thumbnail.
- **P16.4 Layout-Treue (optional):** BBox/Spalten/Tabellenpositionen, erst nachdem
  P16.1–P16.3 stabil sind.

**Aufwand/Risiko:** P16.1 M, P16.2 S, P16.3 M, P16.4 L. Risiko mittel: Parser- und
Chunker-Änderungen berühren die Qualität. Deshalb Text/Hash unverändert lassen und das
Eval-Gate verpflichtend machen.

**Messgröße / Definition of Done**

- PDF-Reader zeigt bold/italic/Heading/Caption/Seitenmarker; Grafiken sind im Reader
  sichtbar.
- `mvn test` grün; die fünf Standard-Eval-Sets bleiben unverändert (0 Rang-Diffs).
- Ingest-Dauer +≤ 20 % auf dem Referenzkorpus; Reader-p95 +≤ 50 ms; Bilder lazy.
- Full-Rescan erforderlich; alte Zeilen ohne Präsentation fallen auf den bisherigen
  Pfad zurück.

**Abhängigkeiten:** P6 (Eval-Fingerprint), P11 (Page-Cache für große Dokumente).

---

### P17 — Persistente Status-/Metrik-Snapshots

> **Status 2026-11-02:** umgesetzt (Schema v6, `metric_snapshot`, persistierter
> Status-Pfad, Stale-Badge, Retention).

**Befund**

- `StatusSnapshotService` cached nur **im Speicher** (10 s TTL) und rechnet bei Ablauf
  `RuntimeStatusService.status(false)` plus `StatsService.stats(status)` neu
  (`src/main/java/org/example/kb/web/StatusSnapshotService.java:24-31`, `:70-92`).
- Dashboard und Statusseite lesen diesen Cache; jede Kaltabfrage aggregiert
  Derby-Tabellen.
- Es gibt keine persistierte Aggregat-Tabelle; künftige Quellen (JUnit, HomeAssistant)
  würden jeweils eigene Live-Abfragen ergänzen.
- `metric_snapshot`/`status_snapshot` fehlt in Schema v5.

**Ziel**

- Eine Tabelle `metric_snapshot` (Schema v6) mit `captured_at`, `scope`, `source`,
  `metric`, `value`, `text_value`, `unit` und `attributes` (JSON). Ein Snapshot-Lauf
  schreibt alle Kennzahlen in einer Transaktion; UI/API liest den letzten Snapshot mit
  einer Query.
- Erweiterbare Quellen: `kb` (Runtime/Stats), `junit` (Testläufe), `homeassistant`
  (Entity-States), später `ingest`, `index`.
- Refresh: nach Ingest/Rebuild, per Scheduler (P4), on-demand; TTL/Stale-Flag; Fallback
  auf Live-Berechnung, wenn kein Snapshot existiert.
- Retention: z. B. 30 Tage, Downsampling/Tagesaggregat; keine unbegrenzte Historie.

**Architektur**

- Tabelle + Repository + `SnapshotWriter`/`SnapshotReader`; `StatusSnapshotService`
  liest bevorzugt persistent, sonst live und schreibt beim Refresh.
- `scope`/`source` als Diskriminator; `attributes` als JSON (Derby CLOB) für
  quelle-spezifische Felder; keine Schemaänderung pro neuer Quelle.
- UI zeigt `captured_at` und ein `stale`-Badge; die Dashboard-Kacheln bleiben
  unverändert.
- JUnit-/HomeAssistant-Adapter schreiben nur in `metric_snapshot`; die UI muss sie
  nicht kennen.

**Aufwand/Risiko:** M. Risiko niedrig–mittel: Schema v6, Migration, Stale-Konsistenz,
JSON-Größe. Kein Eingriff in Suche oder Ingest.

**Messgröße / Definition of Done**

- Dashboard/Status p95 < 50 ms bei warmem Snapshot; keine Derby-Aggregation im Request.
- Migration v5→v6 idempotent; alter Zustand fällt auf Live zurück.
- Zwei Quellen (`kb`, `junit` oder `homeassistant`) schreiben/lesen im selben Modell.
- Retention begrenzt die Tabelle; `captured_at`/`stale` sichtbar.

**Abhängigkeiten:** P4 (Scheduler), P10 (Metriken).

---

## 6. Quick Wins (≤ 1 Tag)

| Quick Win | Wirkung | Aufwand | Wo |
|---|---|---|---|
| Corpus-Fingerprint in `EvalReport` + Gate-Check | verhindert falsche Qualitätsentscheidungen | S | P6 |
| Fünf Doku-Widersprüche korrigieren (Schema, Rerank, Compose, Registry, Korpusgröße) | erledigt 2026-11-02 | S | P7 |
| ONNX `threads`/`batch-size` hart clampen | verhindert SIGSEGV durch Fehlkonfiguration | S | P5 |
| `doctor --prune-raw --dry-run` + `raw_bytes`/`orphan_bytes` | macht Speicherwachstum sichtbar | S | P9 |
| Prometheus-Registry + `/actuator/prometheus` | Observability ohne Architekturänderung | S | P10 |
| Login-Rate-Limit (5/min, 15 min Lockout) | schließt bekanntes Admin-Risiko | S | P14 |
| CSP-Header ergänzen | billige Härtung, passt zur Architektur | S | P14 |
| Maven Wrapper einchecken | reproduzierbarer Build | S | P8 |
| Startup-Warnung bei `0.0.0.0` + leerem MCP-Token | verhindert offenes MCP | S | P14 |
| `raw-manifest.json` im Export + PDF-Stichprobe im Restore-Skript | Restore wird prüfbar | S | P3 |
| `docs/STATUS.md` Generator (erste Version) | eine Wahrheit für Agenten | S | P7 |

---

## 7. Roadmap

### 0–30 Tage: Vertrauen und Messbarkeit

**Ziel:** Keine falschen Entscheidungen mehr, keine offensichtlichen Betriebsrisiken.

1. **P6** Corpus-Fingerprint + Baseline-Pinning.
2. **P7** Doku-Widersprüche fixen, `docs/STATUS.md` einführen, Doc-Lint starten.
3. **P9** Retention/GC (Dry-Run + Report).
4. **P17** `metric_snapshot` (Schema v6) + Writer/Reader; Dashboard liest den letzten Snapshot.
5. **P10** Prometheus + SLO-Dashboard-Grundgerüst.
6. **P14** Rate-Limit + CSP + Startup-Warnung.
7. **P5** ONNX-Guardrails + Startup-Selbsttest.
8. **P3** Manifest + Restore-Stichprobe (Variante A).

**Gate:** `mvn test` grün; Doc-Lint grün; ein Restore-Drill mit PDF-Stichprobe
erfolgreich; Prometheus scrapet; Dashboard liest einen persistierten Snapshot.

### 30–90 Tage: Antwortqualität ausliefern

**Ziel:** Die vorhandenen Qualitätshebel werden für Nutzer wirksam.

1. **P2** `deep`-Modus implementieren, testen, dokumentieren, im UI/MCP anbieten.
2. **P16.1/P16.2** PDF-Inline-Spans + Metadaten/Captions; Reader zeigt Formatierung.
3. **P1** Answerability-Features + Kalibrierung; Ziel FPR ≤ 10 % bei TPR ≥ 90 %.
4. **P4** Scheduler + Freshness-SLO (Default aus, Opt-in).
5. **P8** CI: Wrapper, JaCoCo, SBOM, Fixture-Eval.
6. **P3** Variante B (Raw im Export) falls die Stichprobe zeigt, dass Quellen nicht
   reproduzierbar sind.

**Gate:** `deep` Support@1 ≥ 0,50; Answerability-Ziel erreicht oder dokumentiert
verfehlt; CI < 10 min; Freshness sichtbar.

### 90–180 Tage: Skalierung der Arbeitsweise

**Ziel:** Mehr Agenten, mehr Korpus, mehr Betrieb ohne linearen Aufwand.

1. **P16.3/P16.4** PDF-Grafiken + Layout-Treue.
2. **P12** `KbProperties`/`KbToolCatalog` splitten (in kleinen, getesteten Schritten).
3. **P13** Korpus-Hygiene + Rescan.
4. **P11** Page-Cache.
5. **P15** Release-Prozess.
6. Optional: Embedding-Worker als Isolation (P5, Variante 5).

**Gate:** Keine Datei > 800 Zeilen in den Hotspot-Paketen; Merge-Konflikte messbar
reduziert; Page-TTFB < 300 ms; erster versionierter Release.

---

## 8. Bewusst nicht empfohlen

| Nicht empfohlen | Begründung |
|---|---|
| **Globaler Cross-Encoder als Default** | Für IBM gemessen negativ (MRR 0,858 → 0,843) und ~4× Latenz; nur `spring-batch` profitiert (`src/main/resources/application.yml:154-157`). |
| **Externe Vektor-DB / Microservices** | Widerspricht den Nicht-Zielen (lokal, ein Prozess, keine Cloud) und löst kein aktuelles Problem (`docs/ARCHITECTURE.md:264-270`). |
| **Derby→H2-Migration** | Kein Qualitätsgewinn, hohes Risiko, H2 ist optional und ohne Credentials/Restore-Drill. Erst wenn H2 produktiv werden soll. |
| **LLM-Antwortsynthese im Server** | Bewusste Architekturentscheidung: Der Server liefert Belege, das LLM formuliert. Würde Haftung und Halluzination in den Server verlagern. |
| **Auto-Correct als Default** | 4/10 Falschkorrekturen auf Off-Corpus-Fragen; bleibt opt-in (`docs/plans/OPTIMIZATION-LOOP.md:44`). |
| **Budget 500 / bge-m3** | Gemessen ohne Gewinn bzw. 2,5–4× langsamer; nicht erneut testen, ohne neue Hardware. |
| **Vollständige Doku-Neuordnung in einem Schritt** | Die vorhandene Umstrukturierung (`docs/archive/…`) ist der richtige Weg; ein Big-Bang-Rewrite erzeugt mehr Drift. |
| **Multi-Tenant / Benutzerverwaltung** | Explizites Nicht-Ziel; würde Auth, Isolation und Betriebskomplexität vervielfachen. |

---

## 9. Governance für mehrere Agenten

Der Auftrag nennt mehrere Agenten. Das ist kein Nebenaspekt, sondern der Grund, warum
P6/P7/P8 hoch gerankt sind (und P12 langfristig den gleichen Zweck erfüllt). Konkrete
Regeln:

1. **Ein Worktree pro Aufgabe.** Dieser Analyse-Worktree ist ein Beispiel; keine
   direkten Änderungen im Hauptarbeitsbaum, solange andere Agenten dort arbeiten.
2. **Hotspot-Disziplin:** `KbProperties.java`, `application.yml`, `SearchService.java`,
   `KbToolCatalog.java`, `PdfLayoutExtractor.java`, `ChunkBodyRenderer.java`,
   `StatusSnapshotService.java` und `schema.sql` sind serialisierte Ressourcen. Ein
   Agent pro Hotspot und PR;
   Änderungen ankündigen, bevor rebased wird.
3. **Evidenz-Pflicht:** Jede PR nennt Befehl, Ergebnis und — bei Suchänderungen —
   den Eval-Fingerprint. „Fühlt sich besser an“ ist kein Kriterium.
4. **Default-Schutz:** Neue Qualitätshebel starten als Flag (`false`), werden gemessen
   und erst dann Default. Das ist bereits gelebte Praxis (`passage-rerank`,
   `auto-correct`, `doc-authority`).
5. **Ein Fakt, eine Quelle:** Testzahlen, Schema-Version und Defaults kommen aus
   `docs/STATUS.md` (generiert), nicht aus Prosa.
6. **Definition of Done** für jede Änderung:
   - Test grün (gezielt + voll),
   - Eval-Gate grün oder begründete Abweichung,
   - Doku aktualisiert (mind. `docs/STATUS.md`/ADRs),
   - keine neuen TODOs, keine stillen Fallbacks,
   - Rollback-Pfad genannt (Flag, Rebuild, Restore).
7. **Maven/ONNX serialisieren:** `flock /tmp/opencode/kb-mvn.lock` und
   Embedding-Threads 2/Batch 8, wie in `docs/plans/OPTIMIZATION-LOOP.md:59-65` beschrieben.
8. **Keine destruktiven Aufräumarbeiten** ohne Freigabe (Worktrees, `data/`,
   `git clean`).

---

## 10. Offene Fragen an den Auftraggeber

Diese Fragen ändern die Priorisierung, nicht die Analyse:

1. **Primärnutzer:** Ein einzelner Entwickler oder ein Team? Bei Teambetrieb steigen
   P10 (Observability), P14 (Security) und P4 (Freshness) im Rang.
2. **Latenzbudget:** Sind 357 ms p95 für `deep` akzeptabel, oder muss `deep` unter
   300 ms bleiben? Das entscheidet, ob die Kaskade reicht oder ein kleineres Modell
   nötig ist.
3. **Reproduzierbarkeit der Quellen:** Sind die IBM-PDFs erneut beschaffbar? Wenn nein,
   ist P3 (Raw-Backup) sofort kritisch, nicht „mittelfristig“.
4. **Deutsch als Produktziel:** Wenn deutsche Freitext-Fragen first-class werden
   sollen, braucht es einen eigenen Arbeitsstrang (Übersetzungs-Cache, Gold-Set,
   Latenz). Heute ist Deutsch ein dokumentierter Kompromiss (MRR 0,68 vs. 0,86).
5. **H2-Status:** Experiment oder produktiver Backend? Wenn produktiv: Credentials,
   Restore-Drill und Migration klären; sonst als experimentell markieren und nicht
   weiter ausbauen.
6. **Label-Budget:** Wer adjudiziert die Answerability-/Support-Labels menschlich?
   Ohne dieses Budget bleibt P1 bei Modell-/Persona-Labels und damit bei begrenzter
   Aussagekraft (`docs/plans/OPTIMIZATION-LOOP.md:42`).
7. **JUnit/HomeAssistant-Datenmodell:** Welche Metriken sollen aus Testläufen und
   Home-Assistant-Entities einlaufen (Status, Dauer, Fehlversuche, Sensoren)? P17 trägt
   sie als `source`/`scope`/`metric`, aber die fachliche Auswahl ist offen.
8. **PDF-Grafiken:** Inline an der Chunk-Position (BBox) oder als Seiten-Galerie unter
   dem Chunk? P16.3 startet mit der Galerie, weil sie ohne Layout-Mapping robust ist.

---

## 11. Evidenzverzeichnis (Auswahl)

| Aussage | Quelle |
|---|---|
| 1.165 Tests, 0 Fehler, 16 Skips | `mvn -B -ntp test`, dieser Lauf; `README.md:75` |
| Testzahl-Widerspruch behoben | `docs/README.md:105` |
| Schema v4 (behoben) | `README.md:41,55`; `docs/README.md:92`; `docs/USAGE.md:72`; `docs/ARCHITECTURE.md:164` |
| Cross-Encoder nur `spring-batch` (behoben) | `README.md:50,291-292,338`; `src/main/resources/application.yml:158`; `docs/SEARCH.md:438-440` |
| Compose Derby-Default (behoben) | `docs/README.md:102`; `docs/USAGE.md:85-90`; `docker-compose.yml:21` |
| Registry-Workflow (behoben) | `docs/DEVELOPMENT.md:71-72`; `docs/DOCKER.md:409-432`; `.gitea/workflows/build-and-push.yml:112-116` |
| Answerability FPR 14,3 %/TPR 91,2 % | `docs/plans/2026-11-01-search-quality.md:435`, `:474` |
| Strengeres 5 %/90 %-Ziel verfehlt | `docs/archive/reports/2026-10-29-mcp-audit.md:300-339` |
| Passage-Rerank 0,202 → 0,505, 279/357 ms | `docs/plans/OPTIMIZATION-LOOP.md:28`, `:30` |
| Voller Rerank 0,596 bei 4,4 s | `docs/plans/OPTIMIZATION-LOOP.md:35` |
| `deep`-Empfehlung | `docs/decisions/2026-11-02-passage-rerank.md:37-57` |
| Kein `deep` im Code | `src/main/java/org/example/kb/domain/SearchRequest.java:18-22` |
| Export ohne `raw/` | `src/main/java/org/example/kb/ops/SnapshotService.java:58-103` |
| PDF 404 nach Restore | `AGENTS.md`, „Sources and ingestion“ |
| Kein Raw-GC | `src/main/java/org/example/kb/ingest/fetch/FileBlobStore.java:26-45` |
| `query_log` ohne Retention | `src/main/java/org/example/kb/store/jdbc/JdbcQueryLogRepository.java:20-44` |
| IBM-PDF-Blockstruktur vorhanden | `docs/archive/plans/2026-11-02-ibm-pdf-structure.md`; `chunk.presentation` |
| PDF-Inline-Stile fehlen | `src/main/java/org/example/kb/ingest/parse/PdfLine.java:20-33`; `PdfBlock.java:17` |
| PDF-Grafiken nur im Seiten-Viewer | `docs/archive/plans/2026-11-02-ibm-pdf-structure.md`, „Abgrenzung“ |
| Status-Cache nur im Speicher (10 s) | `src/main/java/org/example/kb/web/StatusSnapshotService.java:24-31` |
| Schema v5, keine Snapshot-Tabelle | `DatabaseBootstrap.java:33`; `schema.sql` |
| Kein Scheduler | `README.md:348`; kein `@Scheduled`/`cron` in `src/main` |
| SIGSEGV bei 4/16 | `AGENTS.md:76` |
| Ein Prozess pro Home | `README.md:87-90`, `docs/ARCHITECTURE.md:226-243` |
| EvalReport ohne Fingerprint | `src/main/java/org/example/kb/eval/EvalReport.java:10-31` |
| Gate matcht per Basename | `scripts/eval-gate.sh` |
| Korpus-Drift erklärt Spring-Abfall | `docs/plans/2026-11-01-search-quality.md:425-433`, `:495` |
| 205 Dokumente / 35.837 Chunks (Dev-Index 2026-11-01) | `docs/SEARCH.md:512` |
| PDF-Parse pro Seite | `src/main/java/org/example/kb/web/pdf/PdfPageService.java:104`, `:173` |
| Cache-Größen 32/16/256 | ebd. `:44-50` |
| Keine Coverage/SCA/SBOM | `pom.xml`, `.gitea/workflows/build-and-push.yml` |
| Kein Maven Wrapper | `mvnw`/`mvnw.cmd` fehlen |
| Admin-Rate-Limit offen | `docs/plans/README.md:38` (Herkunft: `docs/archive/plans/2026-10-26-admin-ui.md:10`) |
| Keine CSP | `src/main/java/org/example/kb/admin/AdminSecurityConfiguration.java:31-70` (nur Frame-Options) |
| Metriken vorhanden, kein Prometheus | `src/main/java/org/example/kb/ops/KbMetrics.java`; `pom.xml` |
| Merge-Hotspots | `wc -l`; `docs/plans/2026-11-01-search-quality.md:439-446` |
| 74 Prosa-Artefakte | `docs/plans/2026-11-01-search-quality.md:517-518` |
| Version 0.1.0-SNAPSHOT, keine Tags | `pom.xml`; `git tag` leer |

---

## 12. Umsetzungswellen (Worktrees)

Die Umsetzung läuft in getrennten Worktrees; niemand arbeitet direkt im Hauptbaum.
Jede Welle wird erst nach Review und vollem Testlauf zusammengeführt.

| Welle | Worktree | Paket | Kern | Status |
|---|---|---|---|---|
| 1 | `p6-eval-fingerprint` | P6 | Corpus-Fingerprint in `EvalReport`, Gate-Vergleich | umgesetzt, Test 1222 |
| 1 | `p5-onnx-guard` | P5 | harte ONNX-Grenzen, Startup-Selbsttest | umgesetzt, Test 1232 |
| 1 | `p14-admin-security` | P14 | Login-Rate-Limit, CSP, Startup-Warnung | umgesetzt, Test 1236 |
| 1 | `p17-metric-snapshot` | P17 | Schema v6, `metric_snapshot`, Writer/Reader | umgesetzt, Test 1230 |
| 1 | `p16-pdf-inline` | P16.1/P16.2 | PDF-Inline-Spans, Metadaten/Captions | umgesetzt, Test 1227 |
| 2 | `p2-deep-mode` | P2 | `mode=deep`, MCP/UI, Fallback | umgesetzt, Test 1226 |
| 2 | `p4-ingest-scheduler` | P4 | Opt-in-Cron, Freshness in Health | umgesetzt, Test 1227 |
| 2 | `p9-retention` | P9 | Raw-GC, `query_log`-Retention | umgesetzt, Test 1230 |
| 2 | `p16-pdf-graphics` | P16.3 | PDF-Bilder extrahieren und lazy anzeigen | umgesetzt, Test 1235 |
| 3 | `p3-backup-raw`, `p8-ci`, `p11-page-cache`, `p12-split`, `p13-corpus`, `p15-release` | P3/P8/P11/P12/P13/P15 | nach Messung und Freigabe |

**Welle 1 integriert:** Alle fünf Patches wurden im Worktree `wave1-integration` zusammengeführt;
der gemeinsame Lauf ergab **1283 Tests, 0 Fehler, 16 Skips** (ein flaky
`AdminJobServiceTest`-Timing trat einmal auf, isoliert anschließend grün).
Schema ist jetzt v6, `application.yml` nutzt die sicheren ONNX-Defaults 8/2.

**Welle 2 integriert:** P2 (`deep`), P4 (Scheduler) und P9 (Retention) sind ebenfalls
im Integrations-Worktree. **P16.3** (PDF-Grafiken) wurde anschließend integriert; der
gemeinsame Lauf ergab **1302 Tests, 0 Fehler, 16 Skips**. `mvn package` baut
`target/kb.jar`. Offen bleiben P16.4 (Layout-Treue) und die Wellen-3-Pakete.

**Full-Rescan 2026-11-03:** 205 aktive Dokumente, 205 geändert, 0 fehlgeschlagen,
35 837 Chunks; 35 635 Chunks mit `presentation`, 2 068 mit `<strong>`, 1 182 mit `<em>`,
778 PDF-Assets in `document_asset`. Einzelne IBM-PDFs enthalten LZW-Bilder ohne
sauberes EOD-Ende; PDFBox meldet dafür `Premature EOF`, dekodiert aber weiter. Ein
Scan über 24 IBM-PDFs fand 186 LZW-Bilder, alle 186 mit erfolgreichem `getImage()`,
0 harte Dekodierfehler. Die erwartete Warnung ist seit `logback-spring.xml` auf `ERROR`
gedämpft; übersprungen wird dadurch kein Bild.

**Regeln für jede Welle:** eigener Worktree, keine Commits ohne Freigabe, `mvn` über
`flock /tmp/opencode/kb-mvn.lock`, ONNX-Threads 2/Batch 8, `scripts/check-docs.sh` bei
Doku-Änderungen, Evidenz im Abschlussbericht.

---

## 13. Fazit

`kb` ist ein ungewöhnlich reifes Projekt: klare Architektur, echte Messungen, saubere
Trennung von System of Record und abgeleitetem Index, und eine Testsuite, die den Namen
verdient. Die nächste Stufe ist keine neue Technologie, sondern **Konsequenz**:

- **Vertrauen:** Das `answerable`-Urteil muss so belastbar werden wie die Zitate.
- **Vollständigkeit:** Ein Backup ohne Originale ist kein Backup.
- **Aktualität:** Eine Wissensbibliothek muss von selbst frisch bleiben.
- **Reproduzierbarkeit:** Jede Qualitätszahl braucht einen Korpus-Fingerprint.
- **Wahrheit:** Dokumentation muss aus dem Code generiert oder gegen ihn geprüft werden.

Wenn diese fünf Punkte stehen, ist das System nicht nur technisch gut, sondern auch
**betreibbar und beweisbar gut** — die Voraussetzung dafür, dass mehrere Agenten und
Menschen parallel daran arbeiten können, ohne die Qualität zu verwässern.

---

*Analyse erstellt im separaten Worktree `potential-analyse` auf Basis von Commit
`2825b23`. Alle Schätzungen sind als Aufwand/Heuristik markiert; alle Messwerte stammen
aus dem Repository oder dem dokumentierten Testlauf.*

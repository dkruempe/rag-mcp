# 07 – Implementierungs-Roadmap

**Prinzipien**

1. **Vertrauen vor Komfort.** Erst `answerable`/Default-Pfad/Backup, dann Features.
2. **Kein Big Bang.** Jede Welle ist unabhängig lieferbar, messbar und rückrollbar.
3. **Kein verpflichtendes LLM.** Synthese ist eine optionale Schicht.
4. **Jede Änderung wird gegen ein Holdout gemessen**, nicht gegen das Tuning-Set.
5. **Ein Prozess, eine Quelle der Wahrheit.** Keine neue Infrastruktur ohne Nachweis.

Aufwände: **S** ≤ 2 Tage, **M** 3–10 Tage, **L** 2–6 Wochen (1 Senior-Engineer).
Die Wellen sind so geschnitten, dass W0 und W1 parallel von zwei Personen begonnen
werden können; W2 hängt an W1, W3 an W2.

---

## 1. Wellenübersicht

| Welle | Thema | Dauer | Abhängigkeit | Ergebnis |
|---|---|---|---|---|
| **W0** | Trust & Contract | 2 Wochen | – | MCP korrekt, Backup aktuell, Messung gültig |
| **W1** | Retrieval-Vertrauen | 3 Wochen | W0 | unscoped ≥ 0,90/0,75; Plattform/Mehrprodukt/Deutsch |
| **W2** | Enhanced Retrieval | 4–5 Wochen | W1 | Planer, Multi-Query, Cluster, Konflikte |
| **W3** | Optionale Synthese | 5–6 Wochen | W2 | Provider, Verifier, `kb_answer` opt-in |
| **W4** | Betrieb & Skalierung | laufend | W0 | Limits, Retention, Doctor, PDF |

Gesamt bis einschließlich W3: **~14–16 Wochen** für eine Person; mit zwei Personen
(W0/W1 parallel, W2/W3 versetzt) **~9–11 Wochen**.

---

## 2. W0 – Trust & Contract (2 Wochen)

### W0-1 MCP-Vertrag konsolidieren (M, hohe Wirkung)

**Problem:** `answerability_status` fehlt; Fehlerhülle `{code}` vs. `{error}`;
lokalisierte Schemafehler; `section_ordinal`-Lücken; `effective_product` fehlt;
`platform_ambiguous` falsch bei Auto-Scope; `kb_list_sources` ohne Produkt.

**Änderung:**
- `searchStructured()`: `answerability_status`, `effective_product`,
  `effective_version`, `platform_ambiguous` aus dem effektiven Scope.
- Eine Fehlerhülle `{error, code, message, details}`; alle Codes abdecken.
- `lang`-Validierung selbst übernehmen (`unsupported_language`), nicht dem SDK
  überlassen.
- `kb_get_document(doc_id)` liefert `sections: [{ordinal, heading_path, chunks,
  empty}]`; `unknown_section` nennt die existierenden Ordinale.
- `SourceSummary`/`kb_list_sources`: Produktverteilung oder korrigierte Beschreibung.

**Akzeptanz:** Jeder Suchresponse enthält `answerability_status`; kein Fehlerfall
ohne strukturierte Hülle; Doc 102 Sektion 0 ist entweder lesbar oder die Liste nennt
das nächste existierende Ordinal; `effective_product` ist bei Auto-Scope gesetzt.

**Verifikation:** neue Contract-Tests (`KbToolCatalogContractTest`), `mcp-probe.py`,
Sonden für alle Fehlerfälle, `scripts/mcp-contract.sh`.

### W0-2 Antwortformat und Token-Budget (M, hohe Wirkung)

**Problem:** Text + Structured Content; 13k Zeichen bei `top_k=8`; `kb_stats` 13k;
Tool-Schemas 13k.

**Änderung:** `format=structured|text|both` (Default `structured`);
`profile=brief|full` (Default `brief` für Agenten, `full` opt-in);
`include_highlights=false` Default; `diagnostics=false` Default; `kb_stats detail=brief`;
Tool-Beschreibungen kürzen, Langtext als MCP-Resource.

**Akzeptanz:** `kb_search top_k=8` ≤ 6.500 Zeichen im Default; `tools/list` ≤ 6.000
Zeichen; kein Informationsverlust für `chunk_id`, `citation`, `lines`, `pages`,
`heading_path`, `snippet`.

**Verifikation:** Wire-Messung vor/nach (gleiche Queries), Contract-Tests,
OpenCode-Session-Test.

### W0-3 Evaluationsvalidität (M, sehr hohe Wirkung)

**Problem:** Negativset aus IBM/Spring-Zeit; 5+ FPs sind korrekte Antworten; keine
FPR/TPR je Produkt; kein Support-Wert.

**Änderung:** Negativset neu labeln (off-corpus, near-miss, mehrdeutig, falsches
Produkt, deutsch), je Produkt ≥ 20 Probes; `-Dkb.verify.probes=true` im CI;
Support@1/@5-Rubric definieren und auf 100 Fragen doppelt annotieren (κ berichten).

**Akzeptanz:** 300 gültige Probes, 0 in-corpus-Fehllabels; FPR/TPR mit Wilson-CI je
Produkt; Support@5 als Reportfeld.

**Verifikation:** `eval --kb.eval.negatives=…`, `scripts/answerability-gate.sh`,
Review der Labels.

### W0-4 Backup und Disaster Recovery (S–M, P0)

**Problem:** Nur Legacy-Bundles, `verify-backup` scheitert, letzter Stand 28 Tage alt.

**Änderung:** Vollbackup erzeugen + verifizieren; täglichen/wöchentlichen Job
dokumentieren; Backup-Alter > 7 Tage als `doctor`-Warnung; Restore-Drill in
temporärem Home.

**Akzeptanz:** `verify-backup` grün; `restore` + `rebuild-index` + `status` READY;
Backup außerhalb `data/`.

**Verifikation:** `scripts/kb-backup.sh`, `scripts/kb-verify-restore.sh`,
`doctor`.

### W0-5 Health und Shutdown (S–M, hohe Wirkung)

**Problem:** `/actuator/health` 2,9–4,9 s unter Last, Docker-Timeout 5 s;
Shutdown ~4 min unter Fan-out.

**Änderung:** `/live` (billig), `/ready` (voll); Docker/Compose auf `/live`;
`server.shutdown=graceful` + Shutdown-Timeout; `docker stop --time=30`; im Doctor
dokumentieren.

**Akzeptanz:** `/live` p95 < 100 ms unter 8-Client-Last; Health-Timeout im Container
stabil; Shutdown < 20 s bei normaler Last.

**Verifikation:** `health-under-load.py`, `docker stop`-Test, Log-Audit.

### W0-6 Dokumentationswahrheit (S)

**Änderung:** Answerability-Default (`strict`), Retention-Status (nicht implementiert),
Korpuszahlen/Fingerprint, Tool-Anzahl (6), Negativset-Anzahl (300), `lang=de`-Verhalten,
`kb_list_sources`-Beschreibung. `check-docs.sh` bleibt grün.

**Akzeptanz:** Keine der sieben Abweichungen aus `README.md` §7 bleibt offen.

---

## 3. W1 – Retrieval-Vertrauen (3 Wochen)

### W1-1 Ungefilterter Pfad und Auto-Scope (M, sehr hohe Wirkung)

**Problem:** IBM unscoped 0,728/0,546; Auto-Scope nur bei einem genannten Produkt.

**Änderung:** Produkt-/Plattform-Erkennung aus Text, Titel, Heading und
Korpusstatistik; `product_ambiguous` + Kandidaten; dokumentierte Default-Plattform
für generisches „Db2“; optionaler Produkt-Prior im unscoped Pfad (nur nach Messung).

**Akzeptanz:** IBM 162 unscoped ≥ 0,90/0,75; Mixed 20 unscoped nicht schlechter;
Cross-Product-Teilabdeckung ≥ 0,7.

**Verifikation:** `eval --ignore-product`, `questions-cross-product.yaml`,
Vorher/Nachher-Report mit identischem Fingerprint.

### W1-2 Db2-Plattform und z/OS-Korpus (M)

**Problem:** `db2` mischt; `db2-zos` hat 1 Dokument.

**Änderung:** Plattform-Split im Ranking/Response; `platform_ambiguous` immer bei
gemischtem Scope; Entscheidung: z/OS-Admin/Commands ingestieren **oder** Produkt als
„Codes only“ kennzeichnen.

**Akzeptanz:** „start subsystem“ mit `db2` liefert `db2start` oder eine klare
Plattformfrage; keine stillen z/OS-Codes-Top-1 für LUW-Fragen.

### W1-3 Deutsch (S–M, hohe Wirkung)

**Problem:** `gesperrt→locked` vs. Evidenz „lock“; unscoped HA-Kollision.

**Änderung:** Aliase korrigieren (`gesperrt→lock`, `Sperre→lock`), deutsche
Produkt-/Themenbegriffe, Scope-Hinweis, `expansion_terms` im Response.

**Akzeptanz:** „Tabelle ist gesperrt“ unscoped `answerable=true` mit LOCK TABLE oder
klarer Produktambiguität; de-freeform ≥ 0,95/0,70.

### W1-4 Mehrprodukt und Vergleiche (M)

**Änderung:** Regelbasierte Zerlegung in Teilfragen, getrennte Scopes, Zusammenführung
mit `sub_questions`/`comparison`; `answerable` nur negativ, wenn kein Teil belegt.

**Akzeptanz:** „Spring Batch → Db2“ liefert beide Teilbelege; „z/OS vs. LUW Locking“
liefert beide Lock-Seiten + Konfliktmarker.

### W1-5 Boilerplate und Duplikate (S–M)

**Änderung:** „About this information“, „Glossary“, „Notices“ produktscoped;
HA-Duplikatquelle deaktivieren; `duplicate-report` erneut; echte Duplikate nach
Review entfernen (mit Backup).

**Akzeptanz:** Vergleichsfrage ohne Klappentext-Top-5; Duplikatgruppen < 50;
Dokumentzahl konsistent.

### W1-6 Holdout und Gates (M)

**Änderung:** Pro Produkt ≥ 15 eingefrorene Holdout-Fragen; Tuning/Validate strikt
trennen; `eval-gate.sh` mit Support@5 und FPR/TPR-CI.

**Akzeptanz:** Kein Produkt wird ohne Holdout freigegeben; Regressionsgate blockiert
Verschlechterung.

---

## 4. W2 – Enhanced Retrieval (4–5 Wochen)

### W2-1 Query-Planer (M)

Regelbasierter Plan: Sprache, Produkte, Plattformen, Intents, Entitäten,
Teilfragen, Ambiguitäten. Kein LLM. **Akzeptanz:** Plan ist im Response sichtbar
(`plan`), abschaltbar (`planner=false`), keine Latenz > +20 ms.

### W2-2 Multi-Query und Evidenz-Cluster (M–L)

2–4 Varianten, RRF-Merge, Cluster nach `doc/section/product/version`, `support`-Wert,
`also_in`. **Akzeptanz:** Cross-Product ≥ 0,7; Antwortgröße steigt ≤ 30 % bei
`brief`; Cluster sind stabil (Property-Test).

### W2-3 Dedupe und Konflikte (M)

Content-Hash/Near-Dup, Quellen zusammenführen; Konflikt Stufe 1 (Metadaten) und
Stufe 2 (Werte). **Akzeptanz:** keine doppelten Cluster; Konfliktmarker bei
LUW/z/OS-Lock-Frage; kein automatisches „richtig/falsch“.

### W2-4 Follow-ups und Vorschläge (S–M)

Lücken aus fehlenden Entitäten/Produkten; Titel-/Heading-Vorschläge; lokale Historie
opt-in. **Akzeptanz:** Vorschläge sind zitierbar/quellenbasiert; keine Server-
Persistenz ohne Operator-Entscheidung.

### W2-5 Sektionsnavigation (S)

`kb_get_document`-Sektionsliste (W0-1) plus „mehr aus diesem Dokument/Abschnitt“.
**Akzeptanz:** Agent kann ein Dokument ohne Trial-and-Error enumerieren.

---

## 5. W3 – Optionale Antwort-Synthesis (5–6 Wochen)

### W3-1 Provider-Interface und lokaler Provider (M)

`AnswerProvider` (`none` Default), Ollama/llama.cpp-Adapter, Timeout, keine
Secrets im Log. **Akzeptanz:** Ohne Provider identisches Verhalten; mit Provider
`kb_answer` nur opt-in.

### W3-2 Verifier (M–L)

Jede Aussage: Citation vorhanden, Citation auflösbar, Entität/Zahl im Chunk,
optional NLI. **Akzeptanz:** 0 Aussagen ohne Citation; `unsupported`-Rate auf
Negativset ≥ 95 %; keine erfundenen Identifier in 50 manuell geprüften Antworten.

### W3-3 MCP-Tool und UI (M)

`kb_answer` (nur bei Provider), Streaming optional, Antwort + Evidenz + Verifikation.
**Akzeptanz:** Antwort ist ohne Evidenz nicht sichtbar; Abbruch fällt auf Evidenz
zurück; Latenz p95 ≤ 8 s lokal.

### W3-4 Evaluierung und Sicherheit (M)

Faithfulness/Support, Citation-Precision, Refusal-Rate, Prompt-Injection-Tests,
Kosten/Latenz. **Akzeptanz:** dokumentierter Report; kein Default ohne ≥ 90 %
Citation-Precision und ≤ 5 % unbelegte Aussagen.

---

## 6. W4 – Betrieb und Skalierung (laufend)

| ID | Maßnahme | Aufwand | Akzeptanz |
|---|---|---|---|
| W4-1 | Concurrency-Limit, 429, Query-Log async | M | p95 8 Clients ≤ 1 s; kein Rückstau > 100 |
| W4-2 | Retention implementieren oder Doku korrigieren | M | `query_log`/`raw` kontrolliert |
| W4-3 | Doctor-Textlint opt-in/Stichprobe | S | Doctor ≤ 60 s Default |
| W4-4 | PDF-Outline/Seitenzahl persistieren, Segment-Merge | M | erste Seite < 500 ms; ≤ 3 Segmente |
| W4-5 | Job-Historie als read-only Aggregat | M | eine Liste, keine Schemaänderung |
| W4-6 | Backup-Alter/Health im Dashboard | S | Warnung > 7 Tage |

---

## 7. Risikoregister

| Risiko | Welle | Wirkung | Gegenmaßnahme |
|---|---|---|---|
| Token-Reduktion entfernt nötige Evidenz | W0-2 | Agenten zitieren falsch | `full`-Profil, Contract-Tests, A/B mit Agenten |
| Negativset-Neulabelung ist subjektiv | W0-3 | falsche FPR | Doppelannotation, κ, unabhängige Stichprobe |
| Support-Metrik ist teuer/uneinheitlich | W0-3/W1 | keine Freigabe | deterministischer Rubric, 100 Fragen, manuell |
| Auto-Scope rät falsch | W1-1 | falsches Produkt | nur bei eindeutigem Signal; `ambiguous` statt raten |
| Mehrprodukt-Zerlegung erzeugt Rauschen | W1-4 | schlechtere Antwort | nur bei zwei klaren Produkten; sonst Absage |
| LLM halluziniert trotz Verifier | W3 | Vertrauensverlust | Citation-Pflicht, Entitätsprüfung, opt-in, Evaluation |
| Rescan dauert/läuft schief | W1-5 | Ausfall | Wartungshome, Backup, kein Timeout, Rollback |
| Contract-Änderung bricht Clients | W0-1 | Agentenfehler | additive Felder, Aliase, Versionierung |
| Backupfenster zu klein | W0-4 | Datenverlust | Online-Backup (DB konsistent, Raw immutable) |

---

## 8. Definition of Done (pro Welle)

1. Tests: neue/geänderte Unit- und Integrationstests; `mvn -B -ntp test` grün.
2. Statik: `mvn -B -ntp -DskipTests verify` (PMD) grün.
3. Frontend (falls berührt): Typecheck, Lint, Vitest, Build, relevante E2E.
4. MCP: `scripts/mcp-contract.sh` grün; neue Contract-Tests.
5. Doku: `check-docs.sh`, `check-anchors.sh`, `check-test-count.sh` grün; keine
   der Abweichungen aus `README.md` §7 neu.
6. Messung: Eval mit Corpus-Fingerprint, Vorher/Nachher, Gates; keine
   Verschlechterung ohne dokumentierte Begründung.
7. Betrieb: Backup/Verify/Doctor für die Welle, wenn mutierende Pfade betroffen sind.
8. Bericht: `audit/next-stage/` oder ein neuer datierter Report mit Evidenz.

**Nicht als „done“ akzeptiert:** „Tests grün“ ohne Nutzerfall; „schneller“ ohne
p95/p99; „bessere Antwort“ ohne Holdout; „MCP ok“ ohne echten Handshake.

---

## 9. Nächster Auftrag (konkret)

**W0 als ein Auftrag, 2 Wochen, ein Implementierer + Reviewer:**

1. W0-1 (MCP-Vertrag) und W0-2 (Token) – Code + Tests.
2. W0-3 (Negativset/Support) – Labels + Report.
3. W0-4 (Backup) – Betrieb.
4. W0-5 (Health/Shutdown) – Betrieb.
5. W0-6 (Docs) – im selben Commit.

**Abnahme:** die fünf Akzeptanzkriterien aus `00` §7. Danach W1-1/W1-3 als Quick
Wins, W1-2/W1-4 als Kern.

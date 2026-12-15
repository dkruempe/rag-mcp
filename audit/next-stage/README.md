# RAG-MCP – Next-Stage-Analyse

**Gegenstand:** RAG-MCP (`kb`), lokale Wissensbasis für technische Dokumentation
**Stand:** 2026-12-13, Branch `feat/gui-ux-overhaul`, HEAD `2b92c9c`
**Korpus:** 6.243 Dokumente, 97.313 Chunks, 63.798 Sektionen, 22 Quellen,
Fingerprint `97313:6243:24178:a20a203e…ff464a`
**Arbeitsweise:** Quellcode, Tests, Build- und Laufzeitverhalten gelesen; alle Messungen
gegen eine **Kopie** des Produktivkorpus (`/home/dominik/kb-audit-home`) oder gegen
isolierte Demo-Homes. `./data` wurde nur lesend geprüft (`status`, `doctor`,
`verify-backup`); `doctor` führt den dokumentierten Embedding-Cache-Prune aus,
`orphaned_embeddings` war 0, es wurde keine Löschung beobachtet. Kein Ingest, kein
Rebuild, kein Restore, kein Query-Log-Schreiben gegen `./data`. Keine Commits, keine
Pushes, kein Rescan.

---

## 1. Warum diese Runde

Das vorherige Audit hat die Oberfläche, die Responsive-Shell und die
Answerability-Darstellung saniert und dafür 8,4/10 vergeben. Diese Runde bewertet
**nicht die UI erneut**, sondern die drei Bereiche, die für den tatsächlichen Nutzen
entscheidend sind:

1. **Retrieval-Qualität** – nicht nur auf dem kuratierten IBM-Set, sondern auf dem
   Pfad, den ein Agent tatsächlich aufruft (ohne Produktfilter, mit mehreren Produkten,
   auf Deutsch, mit widersprüchlicher Dokumentation).
2. **MCP- und Agent-Experience** – Handshake, Tool-Vertrag, Fehlerverhalten,
   Kontextverbrauch, Pagination, Deep-Links, Wiederholbarkeit.
3. **Datenqualität, Betrieb und Ressourcen** – Duplikate, Altbestand, Backup,
   Rescan, Latenz, Speicher, Skalierung.

Die 8,4/10 wird **nicht** übernommen. Sie war der ungewichtete Mittelwert zehn
UI-naher Dimensionen; diese Runde gewichtet Retrieval und MCP mit je 20 % und stützt
sich auf neue Messungen. Ergebnis: **7,7/10** (Bandbreite 7,4–7,9 je nach Nutzung),
siehe [08_final_assessment.md](08_final_assessment.md).

---

## 2. Dokumentenindex

| Datei | Inhalt |
|---|---|
| [00_executive_summary.md](00_executive_summary.md) | Gesamtbild, größte Risiken, drei Hebel, nächster Auftrag |
| [01_retrieval_analysis.md](01_retrieval_analysis.md) | Pipeline, Messungen, Fehlbilder, Evaluierungskonzept |
| [02_mcp_agent_readiness.md](02_mcp_agent_readiness.md) | Handshake, Tool-Vertrag, Token, Fehler, sieben Agenten-Szenarien |
| [03_intelligent_retrieval.md](03_intelligent_retrieval.md) | Deterministische vs. LLM-Funktionen, Drei-Betriebsarten-Architektur |
| [04_performance_scalability.md](04_performance_scalability.md) | Latenz, Speicher, Health, Benchmark-Konzept, Grenzen |
| [05_data_quality_operations.md](05_data_quality_operations.md) | Duplikate, Altbestand, Backup, Rescan-Strategie, Job-Historie |
| [06_product_strategy.md](06_product_strategy.md) | Positionierung, Lücken, bewusste Non-Goals |
| [07_implementation_roadmap.md](07_implementation_roadmap.md) | Priorisierte Wellen, Aufwand, Risiken, Akzeptanzkriterien |
| [08_final_assessment.md](08_final_assessment.md) | Dimensionsnoten, Gewichtung, offene Risiken, Antworten auf die sechs Fragen |
| [shots/](shots/) | Drei UI-Belege dieser Runde (375 px, positiver/negativer Answerability-Fall) |

---

## 3. Evidenzkategorien

Jede Feststellung trägt genau eine Kategorie:

| Kategorie | Bedeutung |
|---|---|
| **VERIFIED** | Durch Code, Testlauf oder reproduzierbaren Befehl in dieser Sitzung belegt; Zahl oder Zitat ist nachvollziehbar. |
| **OBSERVED** | Im Laufzeitverhalten beobachtet (z. B. UI-Zustand, Logzeile), aber nicht durch einen automatisierten Test abgesichert. |
| **HYPOTHESIS** | Technisch plausibel und aus Code/Architektur abgeleitet, aber nicht gemessen. |
| **NOT_TESTED** | Bewusst nicht untersucht; Grund ist genannt. |

Wo Dokumentation und Messung abweichen, steht die Abweichung ausdrücklich im Text.
Eine hohe Testzahl ist **kein** Qualitätsnachweis; die Tests werden darauf geprüft, ob
sie die Nutzeranforderungen abdecken.

Empfehlungen (`*-R*`) und Roadmap-Einträge (`W*`) sind **keine Feststellungen**; sie
erben den Status des zugrunde liegenden Befunds. Priorisierungen und Aufwände sind
Bewertungen (HYPOTHESIS), keine Messungen.

---

## 4. Umgebung und Reproduktion

| Punkt | Wert |
|---|---|
| Host | 4 vCPU, 31 GiB RAM, Linux, Java 21.0.12 (Zulu), Maven 3.10.0, Node 24.24 |
| Jar | `target/kb.jar`, frisch aus HEAD gebaut (`mvn -B -ntp -DskipTests package`) |
| Produktivkorpus | `./data`, nur gelesen (`status`, `doctor`, `verify-backup`) |
| Messkorpus | Kopie `derby/`, `lucene/`, `models/` nach `/home/dominik/kb-audit-home`; dort `serve` auf `127.0.0.1:18181`, `load-test`, `eval` |
| Isolation | Demo-Home für `scripts/mcp-contract.sh`; keine Schreiboperation gegen `./data` |

Wichtigste reproduzierbare Befehle:

```bash
mvn -B -ntp test                                   # 1904 Tests, 0 Fehler, 12 skipped
mvn -B -ntp -DskipTests verify                     # PMD 7.17, BUILD SUCCESS
scripts/mcp-contract.sh                            # 6 Tools + Hints, PASS
KB_HOME=./data java -jar target/kb.jar --kb.mode=status
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
java -jar target/kb.jar --kb.mode=verify-backup --kb.restore-from=data/backup/<bundle>
```

Retrieval-Messungen auf der Kopie:

```bash
KB_HOME=/home/dominik/kb-audit-home java -jar target/kb.jar --kb.mode=eval \
  --kb.eval.file=src/test/resources/eval/questions-ibm.yaml --kb.eval.mode=hybrid --kb.eval.top-k=10
# zusätzlich: --kb.eval.ignore-product=true (unscoped)
KB_HOME=/home/dominik/kb-audit-home java -jar target/kb.jar --kb.mode=load-test \
  --kb.load.clients=8 --kb.load.queries=40 \
  --kb.load.query-file=/tmp/opencode/load-queries.txt --kb.load.mode=hybrid
```

MCP-Sonden: `scripts/mcp-probe.py` (Handshake/Tools), die beiden Sonden
`/tmp/opencode/mcp-scenarios.py` und `/tmp/opencode/mcp-probe2.py` (Szenarien,
Payload-Größen, Fehlerfälle), `health-under-load.py` (Health unter Last). Die Skripte
sind nicht Teil des Repositories; ihre Rohausgaben liegen in `/tmp/opencode/`.

---

## 5. Beweisübersicht (Auszug)

| # | Befund | Kategorie | Beleg |
|---|---|---|---|
| 1 | Java-Suite: 1.904 Tests, 0 Fehler, 12 skipped; PMD grün | VERIFIED | `mvn test`, `mvn -DskipTests verify` |
| 2 | Frontend: Typecheck, Lint, 10 Vitest, Build, 11 E2E (axe + responsive) grün | VERIFIED | `npm run …`, `npx playwright test` |
| 3 | MCP-Handshake liefert 6 Tools mit allen vier Hints | VERIFIED | `scripts/mcp-contract.sh` |
| 4 | IBM 162 mit Produktfilter: Recall@10 0,969, MRR@10 0,852, p95 148 ms | VERIFIED | `data/eval/eval-report.md`, Kopie |
| 5 | IBM 162 **ohne** Produktfilter: 0,728 / 0,546 (−24,1 pp Recall, −30,6 pp MRR) | VERIFIED | `eval --kb.eval.ignore-product=true` |
| 6 | Deutsch (de-freeform, 35 Fragen, gescoped): 0,971 / 0,707 | VERIFIED | `eval-de-freeform.log` |
| 7 | „Tabelle ist gesperrt“ unscoped: `answerable=false`, Top-Treffer Home-Assistant-„Lock locked“; mit `product=db2`: `answerable=true`, LOCK TABLE | VERIFIED | MCP-Sonde, Code |
| 8 | „Spring Batch schreibt in Db2-Tabelle“: `answerable=false` (`entity_absent`) | VERIFIED | MCP-Sonde |
| 9 | Negativset: 14 FPs; mindestens 5 davon sind heute **korrekte Antworten** im Korpus (PostgreSQL, Docker, Gradle, Kubernetes, TypeScript) | VERIFIED | `answerability.json` + Produktabfragen |
| 10 | Tool-Definitionen: 13.145 Zeichen ≈ 3.286 Tokens; eine Suche mit `top_k=8` ≈ 13.091 Zeichen ≈ 3.270 Tokens | VERIFIED | `tools/list`, MCP-Wire-Messung |
| 11 | Antwort enthält Text **und** Structured Content (Redundanz); `include_highlights=false` spart nur 11,3 % | VERIFIED | Wire-Messung |
| 12 | `answerability_status` fehlt im MCP-Response; Fehlerhülle mal `{code}`, mal `{error}` | VERIFIED | MCP-Rohantwort, Code |
| 13 | `kb_get_document(section_ordinal=0..5)` für Doc 102: `unknown_section`, obwohl „valid range 0..373“ | VERIFIED | MCP-Sonde |
| 14 | Auto-Scope setzt `product=db2`, aber `filters.product=null`; `platform_ambiguous=false` trotz gemischter Plattformen | VERIFIED | MCP-Response |
| 15 | 8 Clients, 40 kalte Fragen: p50 465 ms, p95 911 ms, 13,6 qps; 1 Client: 74/143 ms | VERIFIED | `load-test.md` |
| 16 | `/actuator/health` unter 8-Client-Last: 2,9–4,9 s; Docker-Timeout 5 s | VERIFIED | `health-under-load.py`, Dockerfile |
| 17 | RSS 2,6–3,1 GB; anonyme 2,25 GB bei `-Xmx2g` (Heap 0,86 GB used) | VERIFIED | `smaps_rollup`, `GC.heap_info` |
| 18 | `doctor`-Textlint: 63 Duplikate in 50.000 Chunks, 163 s Laufzeit | VERIFIED | `doctor-audit.log` |
| 19 | 164 Duplikatgruppen / 360 Dokumente / 84 Paare mit identischem First-Chunk | VERIFIED | `data/eval/duplicate-report.md` |
| 20 | Nur zwei Altbackups ohne Manifest; `verify-backup` scheitert; letzter Ingest 2026-12-08 | VERIFIED | `verify-backup-audit.log`, Manifest fehlt |
| 21 | `db2-zos` enthält **ein** Dokument (Codes); `db2-luw` neun | VERIFIED | `kb_list_documents` |
| 22 | OpenCode nutzt dieselbe Software als `kb.intern` mit identischem Korpus-Fingerprint | OBSERVED | `kb_health` des Harness-Servers |
| 23 | 375 px ohne Overflow, 0 Konsolenfehler, axe 0 Violations auf 6 Routen | VERIFIED | Playwright-Specs, Screenshots |
| 24 | Positiver Answerability-Banner bei falschem Top-Treffer („can answer this“, 60 %) | OBSERVED | Screenshot `shots/audit-german-unscoped.png` |

---

## 6. Bewusst nicht untersucht

| Bereich | Grund |
|---|---|
| Vollständiger Rescan des Produktivkorpus | Ausdrücklich verboten; stattdessen Strategie und Kostenmodell in `05`. |
| Ingest/Reindex/Backup gegen `./data` | Produktivdaten; nur Lesezugriff. Mutierende Drills des Vor-Audits bleiben referenziert, nicht wiederholt. |
| Echter Screenreader (NVDA/JAWS/VoiceOver), Firefox/WebKit, 200-%-Zoom | Keine Hardware/Browser-Session in dieser Runde; axe + Chromium + Tastatur sind belegt. |
| ONNX-Speicherprofil mit Heap-Dump, GC-Logs über Stunden | Kein Soak-Test; Kurzprofil und `smaps_rollup` reichen für die Größenordnung, nicht für Leak-Aussagen. |
| Import-Anwenden, Sitzungs-Timeout, korrupte PDFs, große Uploads | Wie im Vor-Audit offen; für diese Fragestellung nicht zentral. |
| Angriffssicherheit (Prompt Injection, Token-Leak, OAuth) | Kein Security-Audit; Auth-Design und Defaults wurden nur gelesen. |

---

## 7. Dokumentationsabweichungen (bewusst stehen gelassen)

Diese Widersprüche wurden gefunden und **nicht** stillschweigend korrigiert; sie sind
Teil des Befunds:

1. **Answerability-Default:** `docs/CONFIGURATION.md` sagt `v1`, `application.yml`
   sagt `strict` (Default seit 2026-11-05). Code und YAML gelten.
2. **Retention:** `AGENTS.md` beschreibt `doctor`-Retention und Dry-Run-Flags als
   vorhanden; `docs/OPERATIONS.md`/`docs/USAGE.md` sagen „nicht implementiert“, und der
   Code hat keine Retention für `raw/` oder `query_log` (nur `metric_snapshot`).
3. **Korpuszahlen:** `docs/SEARCH.md` nennt 97.307 Chunks / Fingerprint `14b5…`;
   der aktive Index hat 97.313 / `a20a…`. Nicht vergleichbar.
4. **Tool-Anzahl:** `docs/ARCHITECTURE.md` nennt fünf öffentliche Tools, tatsächlich
   sind es sechs (`kb_list_documents` fehlt in der Aufzählung).
5. **Negativset:** `AGENTS.md` nennt 100 Probes, die Datei enthält 300; die
   Kopfzeile beschreibt einen IBM/Spring-Korpus, der Korpus enthält heute zwölf Produkte.
6. **`lang=de`:** `docs/SEARCH.md` beschreibt einen leeren Treffer mit Erklärung;
   das MCP-Schema akzeptiert nur `en` und liefert einen lokalisierten Schemafehler.
7. **`kb_list_sources`:** Die Tool-Beschreibung verspricht „product scope“; das
   strukturierte Ergebnis enthält kein Produktfeld.

Die Abweichungen sind in den jeweiligen Analysen mit `VERIFIED` belegt.

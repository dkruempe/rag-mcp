# 04 – Performance, Ressourcen und Skalierung

**Messumgebung:** 4 vCPU, 31 GiB RAM (8,1 GiB verfügbar während der Messung),
Linux, Java 21, `-Xms512m -Xmx3g` (bzw. `-Xmx2g` für die Speichermessung).
**Korpus:** 97.313 Chunks / 6.243 Dokumente, Lucene 497 MB, Derby 1,3 GB, Modelle 856 MB.
**Methode:** `--kb.mode=load-test` mit 40 **verschiedenen** englischen Fragen,
5 Warmup-Queries ausgeschlossen, 1/4/8 Clients; zusätzlich MCP-Fan-out,
`/actuator/health` unter Last, `smaps_rollup`, `GC.heap_info`, Startzeitmessung.
Keine Zeitbegrenzung, die den JVM während ONNX tötet.

---

## 1. Messwerte

### 1.1 Suchlatenz (kalte, verschiedene Queries)

| Clients | p50 | p95 | p99 | max | Durchsatz | Embedding-Anteil |
|---:|---:|---:|---:|---:|---:|---:|
| 1 | 74 ms | **143 ms** | 172 ms | 172 ms | 11,6 qps | 30,7 % |
| 4 | 278 ms | **528 ms** | 576 ms | 576 ms | 12,4 qps | 40,8 % |
| 8 | 465 ms | **911 ms** | 1.088 ms | 1.088 ms | **13,6 qps** | 38,4 % |

Warmup: 7,2–8,4 s (5 Queries, inkl. Modellinitialisierung). Der Durchsatz steigt von
1 auf 8 Clients nur um 17 % – die Pipeline skaliert praktisch **nicht** mit der Clientzahl.
Der Engpass ist „Rest“ (Lucene + Answerability + Query-Log), nicht das Embedding.

### 1.2 Warme Wiederholungen / Fan-out

Bei 40 identischen Queries greift der Result-Cache (64 Einträge):

| Messung | Wert |
|---|---|
| 8-Thread-Fan-out, 40 wiederholte Queries | 15.084 Suchen in unter einer Minute, 0 Fehler |
| p50 / p95 / max | **15,8 / 34,8 / 827,5 ms** |
| Health währenddessen | **2,9–4,9 s** (200) |
| Graceful Shutdown nach Client-Stopp | **mehrere Minuten** (im Test ~2–4 min) bis zum Abschluss |

Das zeigt: Wiederholte Agenten-Queries sind billig, aber es gibt **keine
Rückstau-/Ratenbegrenzung**. Der Server nimmt beliebig viele Anfragen an; der
Shutdown wartet auf aktive Requests.

### 1.3 Speicher

| Konfiguration | RSS | Anonymous | Heap used/committed | Metaspace |
|---|---:|---:|---:|---:|
| `-Xmx3g`, nach Sonden | 2,7–3,1 GB | – | 0,78 GB / 0,98 GB | 88 MB |
| `-Xmx2g`, nach Start + Health | **2,61 GB** | **2,25 GB** | 0,86 GB / 0,98 GB | 81 MB |
| Lucene mmap (privat, clean) | 190 MB + 66 MB | – | – | – |

Der Heap ist **nicht** die dominante Größe: Bei `-Xmx2g` sind 2,25 GB anonyme
Seiten belegt, davon nur ~0,98 GB Heap. Der Rest ist nach Messlage ONNX-Runtime
(Modell, Arenen), Threads, Direct Buffers und Native (HYPOTHESIS zur genauen
Aufteilung; die Summe ist gemessen). Ein 4-GB-Host ist die praktische
Untergrenze, 8 GB sind komfortabel (HYPOTHESIS aus dem Arbeitswert). Die
Installer-Defaults (`-Xmx2g`) und die Docker-Defaults (`-Xmx3g`) ändern daran
wenig; die Docs nennen **keine Mindest-RAM-Anforderung**.

### 1.4 Start, Health, Doctor

| Vorgang | Messwert |
|---|---|
| `serve` Start bis „Started“ | **12,3 s** (`-Xmx2g`), 14,9 s, 20,5 s unter Last |
| Embedding-Self-Test | 6,2 s |
| Rerank-Self-Test | 1,4 s |
| `/actuator/health` kalt | **2,7–3,0 s** |
| `/actuator/health` unter 8-Client-Last | **2,9–4,9 s** |
| `doctor` Textlint (50.000 Chunks) | **163 s** (+ 7,8 s Start) |
| Docker-Healthcheck-Timeout | **5 s** (Dockerfile:65) |

### 1.5 Index und Disk

| Artefakt | Größe |
|---|---:|
| Lucene | 497 MB (10 Segmente, Generation 548) |
| Derby | 1,3 GB |
| `raw/` (Originale) | 861 MB |
| Modelle | 856 MB |
| `repos/` (Git-Checkouts) | 4,4 GB |
| Backup (Altbestand) | 1,4 GB |

---

## 2. Befunde

### PERF-01 – Kein Multi-Core-Scaling der Suche (VERIFIED, hohe Schwere)

Der Durchsatz bleibt bei 11,6–13,6 qps, während p95 von 143 auf 911 ms steigt. Das ist
das klassische Sättigungsbild eines single-writer/single-index-Systems mit
synchronen Nebenarbeiten. Die Doku sagt „Tens of concurrent queries with strict
latency → poor fit“; das ist ehrlich, aber die konkrete Zahl (p95 ~0,9 s bei 8
Clients) fehlt und die README-Angabe „100–250 ms p95“ gilt nur für 1–2 Clients.

**Empfehlung:** Ein `load-test`-Budget in die Doku und CI aufnehmen (1/4/8 Clients,
p95 ≤ 250/500/1000 ms). Für Agenten-Fan-out entweder begrenzen (MCP-R7) oder
Client-seitig sequenzieren. Keine künstliche Parallelisierung der Lucene-Suche ohne
Messung.

### PERF-02 – Speicherbedarf ist höher als die Heap-Konfiguration vermuten lässt (VERIFIED, hohe Schwere)

2,6–3,1 GB RSS bei 2 GB Heap; 2,25 GB anonym. Die 856 MB Modelle plus ONNX-Arenen
dominieren. Auf einem 4-GB-Host bleibt wenig Luft; ein 2-GB-Container wird sterben.

**Empfehlung:** Mindest-RAM (4 GB, empfohlen 8 GB) in README/INSTALL/Docker
dokumentieren; `-XX:MaxDirectMemorySize` und ONNX-Arenen prüfen; ein
`--kb.mode=doctor`-Hinweis auf `MemAvailable`; optional ein Small-Corpus-Profil
(e5-small, weniger Chunks). Kein Modellwechsel als Default ohne Messung.

### PERF-03 – Der Health-Endpoint ist kein billiger Liveness-Check (VERIFIED, hohe Schwere)

`/actuator/health` berechnet die ANN-Self-Recall-Probe (200 Samples, 1,2–1,5 s) und
braucht unter Last 2,9–4,9 s. Der Docker-Healthcheck hat 5 s Timeout. Bei größerem
Korpus, langsamer Platte oder mehr Last wird der Container „unhealthy“; Kubernetes
würde ihn neu starten.

**Empfehlung:** Zwei Endpunkte: `/live` (Prozess, DB-Handle, 200 in < 50 ms) und
`/ready`/`/actuator/health` (volle Diagnose). Docker/Compose auf `/live` umstellen;
den ANN-Probe optional/gecacht (z. B. 5 min) oder in `doctor` verschieben.

### PERF-04 – Graceful Shutdown kann Minuten dauern (VERIFIED/OBSERVED, hohe Schwere)

Nach 15k Fan-out-Anfragen brauchte SIGTERM ~4 Minuten, bis der Shutdown-Hook fertig
war. Docker stoppt nach 10 s mit SIGKILL. Das ist besonders kritisch, wenn gerade
eine ONNX-Inferenz läuft (dokumentiertes natives SIGSEGV-Risiko).

**Empfehlung:** `server.shutdown=graceful` mit explizitem
`spring.lifecycle.timeout-per-shutdown-phase` (z. B. 20 s), Queue-Limit (MCP-R7),
`docker stop --time=30`, und ein Shutdown-Audit-Log. Kein SIGKILL während
`OrtSession.run`.

### PERF-05 – `doctor` blockiert 163 s für den Textlint (VERIFIED, mittlere Schwere)

Der Lint scannt standardmäßig bis 50.000 Chunks (von 97.313) und braucht 163 s. Er
nimmt das Instanz-Lock; `serve` kann so lange nicht laufen. Die Doku nennt ihn
„read-only“, nicht „teuer“.

**Empfehlung:** Textlint opt-in (`kb.doctor.text-lint-enabled=false` als Default) oder
auf eine Stichprobe (z. B. 5.000 Chunks) begrenzen; den vollen Lauf als
`--kb.mode=doctor --kb.doctor.text-lint-max-chunks=0` anbieten; Dauer im Report
nennen.

### PERF-06 – Keine Retention für `query_log`/`raw` (VERIFIED, mittlere Schwere)

`query_log` hat 111.738 Zeilen; die Metriken lesen die letzten 20.000. Es gibt keine
Retention im Code (nur `metric_snapshot`), obwohl `AGENTS.md` sie beschreibt. Das
Wachstum ist langsam, aber unbegrenzt; `raw/` wächst monoton.

**Empfehlung:** Entweder die dokumentierte Retention implementieren (dry-run,
Grace-Period, niemals bei leerer Dokumenttabelle löschen) oder die Doku auf „nicht
implementiert“ korrigieren. Keine stillen Löschungen.

### PERF-07 – Embedding ist 30–40 % der Latenz, aber sicher begrenzt (VERIFIED)

ONNX läuft mit 2 Threads/Batch 8; das ist die richtige Entscheidung gegen native
Crashes, kostet aber Durchsatz. Query-Cache (256) und Result-Cache (64) fangen
Wiederholungen ab; kalte, verschiedene Queries zahlen 25–190 ms Embedding.

**Empfehlung:** Beibehalten. Für Batch-Ingest ist der Engpass die CPU; `threads=2`,
`batch=8` nie erhöhen. Ein optionales `e5-small`-Profil für kleine Hosts nur mit
eigenem Benchmark.

### PERF-08 – Result-Cache ist effektiv und korrekt (VERIFIED, Stärke)

Wiederholte identische Queries: p50 15,8 ms, p95 34,8 ms; Cache-Key enthält
Query, Filter, German-Flag, Index-Generation und Ranking-Revision; Fallback-/
Deep-Ergebnisse werden nicht gecacht. Koaleszierung verhindert parallele
Doppelarbeit.

**Empfehlung:** Beibehalten; `latency_cache_hit` ist bereits sichtbar. Für Agenten
könnte ein `cache=off`-Flag für frische Messungen nützlich sein (heute nicht
vorhanden).

### PERF-09 – Indexgröße und Segmente (VERIFIED)

497 MB für 97k Chunks, 10 Segmente. Der Heading-Vektor ist float16 (halbiert); ein
Rebuild kann Segmente mergen. Startzeit 12–21 s ist für einen lokalen Dienst
akzeptabel, aber kein „instant on“.

**Empfehlung:** Segment-Merge beim Rebuild prüfen (Ziel ≤ 3 Segmente); Startzeit im
`status` ausweisen; kein AppCDS ohne Messung.

### PERF-10 – PDF-Seiten und Reader (VERIFIED/OBSERVED)

Der seitenweise Viewer cached 32 gerenderte Seiten; der erste Zugriff parst das
gesamte PDF (1180 Seiten). Die Reader-Seite für Doc 102 ist nach der Figuren-
Einklappung 14.613 px (vorher 35.571 px). Das ist eine UI-Verbesserung, aber die
erste Seite bleibt teuer.

**Empfehlung:** PDF-Parsing beim Ingest für Seitenzahl/Outline persistieren
(optional), Cache-Größe konfigurierbar, Ladezustand beibehalten. Kein Full-PDF im
Browser.

### PERF-11 – Query-Log-Schreiben liegt im Suchpfad (HYPOTHESIS, mittlere Schwere)

`SearchService.execute` schreibt den Query-Log synchron vor dem Response
(`SearchService.java:310`). Bei 8 Clients mit 13 qps sind das 13 Inserts/s; der
„Rest“-Anteil von 649 ms p95 könnte davon profitieren. Nicht isoliert gemessen.

**Empfehlung:** Async/Queue mit begrenzter Größe und Drop-Policy bei Überlast;
`log_write_ms` als Stage messen; niemals den Suchrequest an einem Log-Fehler
scheitern lassen (heute bereits so).

### PERF-12 – Skalierung mit dem Korpus ist linear, ohne Sharding (HYPOTHESIS)

97k Chunks / 497 MB / 2,6 GB RSS. Eine Verzehnfachung würde Index, Derby und
Heap/ONNX nicht linear, aber deutlich wachsen; HNSW und BM25 bleiben single-node.
Die Architektur ist bewusst nicht verteilt.

**Empfehlung:** Keine Sharding-Investition. Stattdessen Korpus-Hygiene (Duplikate,
Boilerplate) und Produkt-Scoping; das senkt die effektive Größe stärker als jede
Hardware.

### PERF-13 – Fokus-Reads laden alle Chunks des Dokuments (VERIFIED, mittlere Schwere)

`DocumentService.read()` lädt vor jeder Leseoperation
`chunks.findByDocId(docId)` – also **alle** Chunk-Texte des Dokuments –, sortiert sie
und wählt daraus den Fokus-Chunk plus Nachbarn. Für Doc 102 (2.020 Chunks) bedeutet
ein `kb_get_document(chunk_id=…)` das Laden von ~2.020 Chunk-Körpern, obwohl nur 1–5
zurückgegeben werden. Gemessen: 111 ms für einen Fokus-Read mit 5 Chunks. Das ist kein
Sicherheitsproblem, aber ein unnötiger Speicher-/DB-Aufwand, der mit der Dokumentgröße
skaliert und die 2,6-GB-RSS-Spitzen miterklärt.

**Empfehlung:** Gezielte Query für den Fokus-Chunk und die Nachbarn per
`section_ordinal`/`ordinal`-Bereich; `findByDocId` nur für Voll-Dokument-Reads.
**Akzeptanz:** Fokus-Read auf Doc 102 < 30 ms und ohne Voll-Load; gleiche
Rückgabe (Chunks, `next_chunk_id`, `truncated`).

### PERF-14 – Speicherlecks: kein Nachweis, keine Langzeitmessung (NOT_TESTED)

Die Kurzmessung zeigt einen stabilen Heap nach Warmup, aber ohne Soak-Test,
GC-Logs und Heap-Dumps lässt sich ein Leak nicht ausschließen. Der ONNX-Runtime-
Speicher ist nativ und außerhalb des Heaps; ein Leak dort wäre nur über RSS über
Stunden sichtbar.

**Empfehlung:** 4-Stunden-Soak mit 1 Suche/s, RSS/Heap alle 5 min, `jcmd GC.class_histogram`
vor/nach; kein Produktivlauf, isoliertes Home.

---

## 3. Benchmark-Konzept (reproduzierbar)

### 3.1 Such-Benchmark

```bash
# 40 verschiedene Fragen, 5 Warmup, 3 Durchläufe je Clientzahl
for c in 1 4 8; do
  for run in 1 2 3; do
    KB_HOME=$HOME_DIR java -Xms512m -Xmx3g -jar target/kb.jar \
      --kb.mode=load-test --kb.load.clients=$c --kb.load.queries=40 \
      --kb.load.query-file=bench/queries-40.txt --kb.load.mode=hybrid
    cp $HOME_DIR/eval/load-test.md bench/load-$c-$run.md
  done
done
```

Erfassen: p50/p95/p99/max, Durchsatz, Embedding-Anteil, Fehler, Corpus-Fingerprint,
Generation, Modell, Heap/RSS (`smaps_rollup`), Startzeit. Median über 3 Läufe.
Kein Vergleich über Korpora ohne `--allow-corpus-drift`.

### 3.2 Speicher-/Start-Benchmark

- Startzeit bis Health 200 (3×, kalt).
- RSS/Anonymous nach Start, nach 20 Suchen, nach 1.000 Suchen.
- `jcmd GC.heap_info`, `smaps_rollup`, optional `-Xlog:gc` (nur mit ausreichend
  Speicherplatz, kein Soak > 1 h in dieser Runde).

### 3.3 Health-/Shutdown-Benchmark

- Health-Latenz bei 0/4/8 Clients (jeweils 10 Messungen).
- SIGTERM unter 100 laufenden Anfragen; Zeit bis Prozessende; Docker-`stop --time`.
- Kein SIGKILL während ONNX.

### 3.4 Ingest-/Rebuild-Benchmark

- Kleiner DOC_DIR-Fixture (10 Dokumente) und ein IBM-Teilset; Zeit für
  discover/fetch/parse/chunk/embed/index, Chunks/s, RSS.
- Rebuild-Zeit für 97k Chunks; Segmentanzahl danach.
- **Kein** vollständiger Rescan des Produktivkorpus in dieser Runde.

### 3.5 Abnahmebudgets (Vorschlag)

| Metrik | Budget |
|---|---|
| Suche p95, 1 Client | ≤ 250 ms |
| Suche p95, 4 Clients | ≤ 500 ms |
| Suche p95, 8 Clients | ≤ 1.000 ms |
| Health p95 unter Last | ≤ 500 ms |
| RSS nach Warmup | ≤ 3,0 GB |
| Start bis ready | ≤ 20 s |
| Doctor (Default) | ≤ 60 s |
| Shutdown | ≤ 20 s |
| Rebuild 97k | ≤ 10 min (auf 4 Kernen) |

---

## 4. Grenzen dieser Messung

- Kurzzeitig, kein Soak-Test; keine GC-Langzeitanalyse, kein Heap-Dump.
- 4 Kerne, kein NUMA, keine dedizierte SSD; absolute Werte sind hostabhängig.
- Der Fan-out-Test nutzt wiederholte Queries (Cache); er misst Rückstau, nicht
  Kaltlatenz.
- Der Query-Log-Anteil wurde nicht isoliert.
- PDF-Rendering wurde nicht systematisch über alle Dokumente gemessen.
- Die 15k-Anfragen-Spitze ist ein künstlicher 8-Thread-Loop, kein realistischer
  Agent; sie zeigt die fehlende Begrenzung, nicht eine erwartete Last.

---

## 5. Priorisierte Empfehlungen

| ID | Maßnahme | Aufwand | Wirkung |
|---|---|---|---|
| PERF-R1 | `/live` (billig) + `/ready` (voll), Docker auf `/live` | S | Health-Robustheit |
| PERF-R2 | Concurrency-Limit + 429 + Shutdown-Timeout | M | Stabilität |
| PERF-R3 | Mindest-RAM dokumentieren, Speicherprofil prüfen | S | Erwartungsmanagement |
| PERF-R4 | Doctor-Textlint opt-in/Stichprobe | S | Betriebszeit |
| PERF-R5 | Retention implementieren oder Doku korrigieren | M | Wachstum |
| PERF-R6 | Query-Log async + `log_write_ms` | M | p95 |
| PERF-R7 | Load-Test in CI/Doku als Budget | S | Regressionsschutz |
| PERF-R8 | Rebuild-Segment-Merge prüfen | S | Start/Index |

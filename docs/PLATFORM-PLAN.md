# Plattform- und Qualitätsplan (H2, Docker, Gitea, Laufzeit-Ingestion)

**Stand:** 2026-10-25
**Bezug:** [H2-SPIKE.md](H2-SPIKE.md) · [PDF-QUALITY.md](PDF-QUALITY.md) · [QUALITY-REPORT.md](QUALITY-REPORT.md) · [DOCKER.md](DOCKER.md) · [PLAN.md](../PLAN.md)
**Status:** A, B, C, E umgesetzt; D als Workflow umgesetzt, Registry-Push ungetestet;
bge-m3 zurückgestellt.

> **Historischer Snapshot der Plattform-/Qualitätsrunde (Stand vor Parser-Fix/Re-Ingest).**
> Die Qualitätswerte (IBM 160 0,913/0,802) und der Teststand (334 Tests) gelten für den
> damaligen Stand, nicht für die aktuelle Baseline. **Aktuelle Baseline:**
> [PDF-QUALITY.md §10.4](PDF-QUALITY.md#104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline)
> (27 497 Chunks, IBM 0,994/0,870; Chunking 0,966/0,888; 371 Tests, lokal verifiziert).
> Der Gold-Hygiene-Bericht bleibt als Vorher-Stand erhalten:
> [QUALITY-REPORT.md](QUALITY-REPORT.md).

## Ergebnis auf einen Blick

| Punkt | Status | Ergebnis |
|---|---|---|
| A1 Gold-Hygiene | **umgesetzt** (`6986619`) | 19 Labels, 0 Fragen entfernt, IBM 160 **0,913/0,802** (strict 0,888/0,786) – Stand vor Parser-Fix |
| A2 Korpus-Bereinigung | **umgesetzt** | 0 exakte Dokument-/Cross-Dokument-Chunk-Duplikate; 3 Intra-Dokument-Paare in Doc 101 (`SNAPDB`) |
| B H2 optional | **umgesetzt** (`699f0f1`) | H2 2.3.232; `KB_DB_URL`; Derby bleibt Default; keine Datenmigration |
| C Docker | **umgesetzt** (`20eef55`) | Multi-Stage, UID 10001, `/data`, Port 8080, Healthcheck, Compose mit H2 |
| D Gitea Registry | **Workflow umgesetzt** | Test/Build immer, Login/Push nur mit `vars.REGISTRY` + Secrets; lokal nicht gebaut |
| E Laufzeit-Ingestion | **umgesetzt** | `kb_ingest` im `serve`-JVM, serialisiert, Audit-Log; Docker aktiviert |
| Tests | **grün** | 334 Tests, 0 Fehler (damaliger Stand) |

## Ziel

Drei Dinge sauber trennen:

1. **Qualität:** Gold-Hygiene und Korpus-Bereinigung (Hebel 1 + 2).
2. **Betrieb:** H2 als optionale DB, Docker, Gitea-Registry-Deployment.
3. **Laufzeit-Ingestion:** neue Inhalte im laufenden `serve`-Prozess, ohne zweiten
   Lucene-Writer.

bge-m3 bleibt zurückgestellt: 2,5–4× langsamer, p95-Risiko > 150 ms.

## A. Qualität (Hebel 1 + 2)

### A1 — Gold-Hygiene

**Status: umgesetzt** (Commit `6986619`). Ergebnis: 19 Labels korrigiert, 0 Fragen entfernt,
Fragetexte unverändert. IBM 160 **0,881/0,745 → 0,913/0,802** (strict 0,856/0,728 →
0,888/0,786); Stand vor Parser-Fix/Re-Ingest. Kategorien: identifier 0,958/0,934, en-natural 0,902/0,728,
de-paraphrase 0,867/0,795. Details: [QUALITY-REPORT.md](QUALITY-REPORT.md).

- Mehrdeutige Gold-Abschnitte akzeptieren beide autoritativen Handbücher
  (COBOL Language Reference vs. Programming Guide).
- Falsche `heading_contains` korrigieren (falsche Bedeutung von „Kommentare“,
  Preface statt Quelltext).
- Fehlende/leere Gold-Abschnitte prüfen und durch existierende Abschnitte ersetzen.
- **Keine** echten Fragen umschreiben, nur Bewertungslabels präzisieren.
- Messung: IBM 160 mit bereinigten Golds; alter und neuer Wert getrennt ausweisen.

### A2 — Korpus-Bereinigung

**Status: umgesetzt.** 112 Dokumente, 0 identische `content_hash`, 0
dokumentübergreifende `chunk_hash`-Gruppen, 3 Intra-Dokument-Paare in Dokument 101
(`SNAPDB`, wiederholte Tabellenzeilen). Near-Duplicates über Handbücher sind legitim und
wurden nicht gelöscht.

- Exakte Duplikate prüfen: `chunk_hash` über Dokumente, `document.content_hash`.
- Near-Duplicates (gleicher Abschnitt in zwei Handbüchern) **berichten**, nicht löschen.
- Boilerplate/TOC/Index sind bereits entfernt.
- Keine validen Handbücher entfernen, nur weil sie Gold mehrdeutig machen.

## B. H2 als optionale Datenbank

**Status: umgesetzt** (Commit `699f0f1`). H2 2.3.232 ist Laufzeitabhängigkeit; Derby
bleibt Default. Verifiziert: geteiltes `schema.sql`, `schema-h2.sql` für Spring Batch,
Derby-Properties nur bei Derby-URL, H2-`BACKUP TO`; portable Seeds (`VALUES (0)` statt
`SYSIBM.SYSDUMMY1`). Kein Derby→H2-Datenimport; H2 braucht ein frisches `KB_HOME` und
läuft derzeit ohne Benutzer/Passwort. `AUTO_SERVER` erlaubt DB-Mehrprozesse, aber Lucene
bleibt Single-Writer. Details: [H2-SPIKE.md](H2-SPIKE.md).

- `KB_DB_URL` / `--kb.db.url` kann auf H2 zeigen:
  `jdbc:h2:file:${kb.home}/h2/kb;AUTO_SERVER=TRUE`.
- `DatabaseBootstrap` erkennt das Produkt und nutzt `schema-h2.sql` für Spring Batch.
- `BackupService` nutzt H2 `BACKUP TO`.
- `KbRuntime` setzt Derby-Properties nur bei Derby.
- Derby bleibt Default; keine automatische Datenmigration im ersten Schnitt.
- Tests: H2-Schema + Bootstrap + Store-/Batch-Smoke; Gesamtlauf 334 Tests, 0 Fehler.

## C. Docker

**Status: umgesetzt** (Commit `20eef55`). Der lokale Build konnte mangels
`docker.sock`-Berechtigung nicht ausgeführt werden; `docker compose config` und die
Entrypoint-Syntax wurden validiert. Details: [DOCKER.md](DOCKER.md).

- `Dockerfile`: Multi-Stage (Maven-Build → JRE 21), non-root (UID 10001), `/data`-Volume,
  Port 8080, Healthcheck.
- `docker-compose.yml`: ein `serve`-Container, H2-URL als Default, Volume,
  `KB_ADMIN_ENABLED=true`, Loopback-Port.
- H2 im Container als Default (ein Volume, externer DB-Zugriff), Lucene im selben Container.
- Entrypoint prüft `KB_HOME`, startet `serve`.
- Kein zweiter App-Container auf demselben Index.

## D. Gitea Action / Registry

**Status: Workflow umgesetzt, Push ungetestet.** Ohne `vars.REGISTRY` baut der Workflow
weiter, überspringt aber Login/Push mit Warnung; es sind keine Registry- oder Secret-Werte
im Repo. Tags: `latest`, `sha-<7>`, Git-Tag. Details: [DOCKER.md](DOCKER.md#registry-deployment-mit-gitea-actions).

- `.gitea/workflows/build-and-push.yml`:
  - `mvn -B test`, `mvn -B package`,
  - `docker build`,
  - Login über `vars.REGISTRY` + `secrets.REGISTRY_USERNAME/PASSWORD`,
  - Push `latest` + Commit-SHA/Tag.
- Keine Secrets im Repo; Registry/Tags konfigurierbar.

## E. Laufzeit-Ingestion

**Status: umgesetzt** (bereits vorhanden, im Docker-Setup aktiviert). `kb_ingest` läuft im
selben JVM wie `serve`, asynchron und serialisiert; Start/Ende/Fehler stehen im Audit-Log.
Ein paralleler Lauf wird abgelehnt; `source` und `full_rescan` werden unterstützt.

- `kb_ingest` ist der Weg: gleicher JVM, asynchron, serialisiert, Audit-Log.
- Docker: `KB_ADMIN_ENABLED=true`, optional `KB_MCP_TOKEN`.
- Kein separater `batch`-Prozess gegen denselben Lucene-Index.
- Doku: neue Inhalte über MCP-Tool `kb_ingest`; die UI bleibt read-only.

## F. Reihenfolge

1. H2-Spike (erledigt) + optionale H2-Implementierung (erledigt, `699f0f1`).
2. Gold-Hygiene + Duplikat-Report (erledigt, `6986619`).
3. Dockerfile/Compose (umgesetzt, `20eef55`); lokaler Build offen (Rechte).
4. Gitea-Workflow (umgesetzt, `20eef55`); Push ohne Registry nicht ausgeführt.
5. Doku/PLAN/README, Tests, Commit (dieser Schnitt; nicht committet).

## Gates

| Gate | Ergebnis |
|---|---|
| H2: `mvn test` grün; Derby Default | **bestanden:** 334 Tests, 0 Fehler; Derby Default |
| H2: `status` READY auf H2 | Implementierung vorhanden; kein separater H2-`status`-Lauf dokumentiert |
| Gold: IBM 160 unverändert oder besser; keine Frage umgeschrieben | **bestanden:** 0,881/0,745 → 0,913/0,802; 0 Fragen entfernt |
| Docker: Image baut, Container startet, Health READY, Volume persistent | **offen:** Build lokal mangels `docker.sock`-Recht nicht ausgeführt; Compose/Entrypoint validiert |
| Gitea: Workflow `mvn test` + Image-Build; Push nur mit Registry | **Workflow vorhanden**, Push ungetestet |
| Laufzeit-Ingestion: Job startet im Container, paralleler Lauf abgelehnt | **umgesetzt/dokumentiert**; Code serialisiert, Docker aktiviert |

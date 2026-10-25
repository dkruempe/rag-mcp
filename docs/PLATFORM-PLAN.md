# Plattform- und Qualitätsplan (H2, Docker, Gitea, Laufzeit-Ingestion)

**Stand:** 2026-10-25
**Bezug:** [H2-SPIKE.md](H2-SPIKE.md) · [PDF-QUALITY.md](PDF-QUALITY.md) · [PLAN.md](../PLAN.md)

## Ziel

Drei Dinge sauber trennen:

1. **Qualität:** Gold-Hygiene und Korpus-Bereinigung (Hebel 1 + 2).
2. **Betrieb:** H2 als optionale DB, Docker, Gitea-Registry-Deployment.
3. **Laufzeit-Ingestion:** neue Inhalte im laufenden `serve`-Prozess, ohne zweiten
   Lucene-Writer.

bge-m3 bleibt zurückgestellt: 2,5–4× langsamer, p95-Risiko > 150 ms.

## A. Qualität (Hebel 1 + 2)

### A1 — Gold-Hygiene

- Mehrdeutige Gold-Abschnitte akzeptieren beide autoritativen Handbücher
  (COBOL Language Reference vs. Programming Guide).
- Falsche `heading_contains` korrigieren (falsche Bedeutung von „Kommentare“,
  Preface statt Quelltext).
- Fehlende/leere Gold-Abschnitte prüfen und durch existierende Abschnitte ersetzen.
- **Keine** echten Fragen umschreiben, nur Bewertungslabels präzisieren.
- Messung: IBM 160 mit bereinigten Golds; alter und neuer Wert getrennt ausweisen.

### A2 — Korpus-Bereinigung

- Exakte Duplikate prüfen: `chunk_hash` über Dokumente, `document.content_hash`.
- Near-Duplicates (gleicher Abschnitt in zwei Handbüchern) **berichten**, nicht löschen.
- Boilerplate/TOC/Index sind bereits entfernt.
- Keine validen Handbücher entfernen, nur weil sie Gold mehrdeutig machen.

## B. H2 als optionale Datenbank

- `KB_DB_URL` / `--kb.db.url` kann auf H2 zeigen:
  `jdbc:h2:file:${kb.home}/h2/kb;AUTO_SERVER=TRUE`.
- `DatabaseBootstrap` erkennt das Produkt und nutzt `schema-h2.sql` für Spring Batch.
- `BackupService` nutzt H2 `BACKUP TO`.
- `KbRuntime` setzt Derby-Properties nur bei Derby.
- Derby bleibt Default; keine automatische Datenmigration im ersten Schnitt.
- Tests: H2-Schema + Bootstrap + ein Store-/Batch-Smoke-Test.

## C. Docker

- `Dockerfile`: Multi-Stage (Maven-Build → JRE 21), non-root, `/data`-Volume.
- `docker-compose.yml`: Port 8080, Volume, Healthcheck, `KB_ADMIN_ENABLED=true`.
- H2 im Container als Default (ein Volume, externer DB-Zugriff), Lucene im selben Container.
- Entrypoint prüft `KB_HOME`, startet `serve`.
- Kein zweiter App-Container auf demselben Index.

## D. Gitea Action / Registry

- `.gitea/workflows/build-and-push.yml`:
  - `mvn -B test`, `mvn -B package`,
  - `docker build`,
  - Login über `vars.REGISTRY` + `secrets.REGISTRY_USERNAME/PASSWORD`,
  - Push `latest` + Commit-SHA/Tag.
- Keine Secrets im Repo; Registry/Tags konfigurierbar.

## E. Laufzeit-Ingestion

- `kb_ingest` ist der Weg: gleicher JVM, asynchron, serialisiert, Audit-Log.
- Docker: `KB_ADMIN_ENABLED=true`, optional `KB_MCP_TOKEN`.
- Kein separater `batch`-Prozess gegen denselben Lucene-Index.
- Doku: neue Inhalte über MCP-Tool `kb_ingest` oder `/search`-UI? (UI bleibt read-only;
  Ingest nur MCP/Admin.)

## F. Reihenfolge

1. H2-Spike (erledigt) + optionale H2-Implementierung.
2. Gold-Hygiene + Duplikat-Report.
3. Dockerfile/Compose, lokal bauen und `probe`.
4. Gitea-Workflow, Syntax prüfen (kein Push ohne Registry).
5. Doku/PLAN/README, Tests, Commit.

## Gates

- H2: `mvn test` grün; `status` READY auf H2; Derby weiter Default.
- Gold: IBM 160 unverändert oder besser; keine Frage umgeschrieben.
- Docker: Image baut, Container startet, `/actuator/health` READY, Volume persistent.
- Gitea: Workflow `mvn test` + Image-Build; Push nur mit konfigurierter Registry.
- Laufzeit-Ingestion: `kb_ingest` startet Job im laufenden Container, paralleler Lauf wird
  abgelehnt.

---
status: active
updated: 2026-10-26
supersedes: []
---

# Dev → Prod Sync

Ziel: den in der Entwicklung aktualisierten Korpus kontrolliert nach `kb.intern`
bringen, ohne die laufende Produktions-DB zu überschreiben oder Lucene zu kopieren.

## Warum kein Live-Copy

- **Derby hat einen Schreiber.** Ein laufender `serve`-Prozess hält DB und Lucene.
- **Lucene ist abgeleitet.** Nach einem DB-Restore wird der Index aus Derby neu gebaut.
- **Schema und Foreign Keys.** Ein roher Dateitausch ohne Versionsprüfung kann eine
  inkompatible DB hinterlassen.
- **Rollback.** Die alte DB bleibt als vollständiges Verzeichnis erhalten.

Deshalb: **portables ZIP-Bundle + Offline-Swap beim Container-Start**. Kein
Live-Import im `serve`-JVM.

## Bundle

`--kb.mode=export` erzeugt ein ZIP:

```text
manifest.json
derby/kb/...          # vollständiges Derby-Backup inkl. Embeddings
```

`manifest.json` enthält Format, Erstellzeit, App-Version, Schema-Version,
DB-Produkt, DB-Pfad, Zähler (Sources/Documents/Sections/Chunks/Embeddings)
und die Source-Namen. Lucene und `raw/` sind **nicht** enthalten.

## Export in der Entwicklung

`serve` muss gestoppt sein (Derby/Lucene-Schreiber):

```bash
# lokal
java -jar target/kb.jar --kb.home=./data --kb.mode=export \
  --kb.export-file=/backup/kb-backup-$(date -u +%Y%m%dT%H%M%SZ).zip

# Docker
docker compose stop kb
docker compose run --rm kb --kb.mode=export \
  --kb.export-file=/data/backup/kb-backup-$(date -u +%Y%m%dT%H%M%SZ).zip
docker compose up -d kb
```

Neben dem ZIP entsteht `<datei>.sha256`. Das ZIP ist ~400 MB für den aktuellen
IBM/Spring-Korpus (Embeddings inklusive).

## Import auf Prod

1. `https://kb.intern/admin/import` öffnen und anmelden.
2. ZIP hochladen. Der Upload prüft nur Manifest, Format, Schema-Version,
   DB-Produkt und Größe; er tauscht **nichts**.
3. Manifest prüfen (Documents/Chunks/Embeddings, Schema, Quelle).
4. **Apply on next restart** klicken. Der Status wird `PENDING`.
5. Container neu starten:

```bash
cd /srv/kb
docker compose restart kb
```

Der Entrypoint sieht `import/pending.json`, ruft
`--kb.mode=apply-import` auf, verschiebt die alte DB nach
`backup/pre-import-<UTC>/kb`, kopiert die neue DB nach `derby/kb`, entfernt
`db.lck` und startet danach `--kb.mode=rebuild-index`. Erst dann startet
`serve`.

6. Prüfen:

```bash
curl -fsS http://127.0.0.1:8080/actuator/health
# oder im Admin: /admin/import → Last apply result
```

## Rollback

Die vorherige DB bleibt vollständig erhalten:

```bash
cd /srv/kb
docker compose stop kb

# neue DB beiseite, alte zurück
mv data/derby/kb data/derby/kb.imported-$(date -u +%Y%m%dT%H%M%SZ)
cp -a data/backup/pre-import-<UTC>/kb data/derby/kb
rm -f data/derby/kb/db.lck

docker compose run --rm kb --kb.mode=rebuild-index
docker compose up -d kb
```

## Was ersetzt wird

Das Bundle ist ein **Full Snapshot**, kein Merge. Ersetzt werden alle
DB-Inhalte, inklusive `query_log`, `admin_job` und Spring-Batch-Metadaten.
Prod-Logs und Prod-Job-Historie gehen dabei verloren. Wenn das nicht gewünscht
ist, braucht es später einen logischen JSONL-Import mit Merge (nicht Teil
dieser Variante).

## Voraussetzungen und Grenzen

- **Derby only.** H2-Bundles werden abgelehnt. Der Export kann H2 zwar
  erzeugen, `apply-import` prüft aber `dbProduct=derby`. Die mitgelieferte
  `docker-compose.yml` nutzt deshalb **Derby als Default**. Läuft das Ziel
  dennoch auf H2, zeigt `/admin/import` eine Warnung und deaktiviert den
  Upload; `KB_DB_URL` auf Derby stellen und neu starten.
- **Schema-Version:** Bundle-Schema <= Schema des Prod-Jars. Bei einem
  Schema-Upgrade zuerst das neue Jar deployen, dann importieren.
- **Modell:** Die Embeddings sind in der DB. Für Hybrid-Suche muss das
  Embedding-Modell auf Prod unter `$KB_HOME/models` liegen; sonst fällt die
  Suche auf Keyword zurück.
- **Raw-Pfade:** Die DB enthält absolute URIs aus der Entwicklung
  (`/home/dominik/rag-mcp/data/...`). Der Prod-Compose mountet dieselben Pfade
  read-only. Für neue Quellen im Container besser `/documents/...` verwenden und
  `./documents:/documents:ro` einbinden; dann funktionieren Re-Ingestion und
  Import mit demselben Pfad.
- **Downtime:** Der Swap läuft beim Neustart; die Rebuild-Zeit für 27k Chunks
  liegt bei etwa 25 s (ohne Modell) bis zu einigen Minuten mit Embeddings.
- **Upload-Limit:** `KB_IMPORT_MAX_BYTES` (Service) und
  `KB_IMPORT_MAX_FILE_SIZE` / `KB_IMPORT_MAX_REQUEST_SIZE` (Multipart, Default
  4 GB) müssen zusammenpassen. Traefik/Proxy-Limits separat prüfen.
- **Keine Secrets im Bundle.** Das ZIP enthält Dokumente, Chunks, Embeddings
  und Logs, aber keine Admin-Passwörter oder MCP-Tokens. IBM-Texte sind
  urheberrechtlich geschützt: ZIP nur intern ablegen und nach erfolgreichem
  Import löschen.

## Admin-UI und Rechte

- `/admin/import` liegt hinter dem bestehenden Admin-Login (`ROLE_ADMIN`) und
  CSRF. Der Multipart-Filter parst `_csrf` vor dem Security-Filter.
- Der Import braucht **kein** Passwort aus `~/server-config`; die Session des
  angemeldeten Admins genügt. Das Tool liest keine Secret-Dateien.
- Die GUI startet **nicht** ihren eigenen Container und bekommt keinen
  Docker-Socket. Der Neustart bleibt eine bewusste Docker-Desktop-/Compose-
  Aktion; damit bleibt die Anwendung unprivilegiert.
- Nach erfolgreichem Apply kann das Bundle über die UI gelöscht werden
  (`APPLIED` → Delete). Ein `PENDING`-Bundle ist absichtlich nicht löschbar.

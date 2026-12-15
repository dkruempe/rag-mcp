# 05 — W4 Betriebsreife

## W4-1 Concurrency und HTTP 429 — PASS (HTTP-Ebene)

`McpConcurrencyFilter` ist als `FilterRegistrationBean` am MCP-Pfad registriert
(nicht als globaler `@Component`, damit `@WebMvcTest`-Slices sauber bleiben).
Ein Permit deckt in-flight + begrenzte Queue; `max-in-flight=8`,
`queue-capacity=32`. Überlast → HTTP **429**, `Retry-After: 1`, JSON
`too_many_requests`; es wird nie ein Request-Thread blockiert.

Tests: `McpConcurrencyFilterTest` (saturierter Permit → 429; GET/Nicht-MCP
unberührt; Freigabe nach Abschluss). Die Query-Log-Entkopplung wurde **nicht**
umgesetzt; sie ist ohne Lastprofil nicht belegt.

## W4-2 Retention und sichere Bereinigung — NOT IMPLEMENTED

Weiterhin keine `raw/`- oder `query_log`-Retention; die Dokumentation sagt das
jetzt eindeutig. Eine Implementierung braucht Dry-Run, Grace-Period,
Leer-Tabellen-Guard, Restore-Drill und ein eigenes Migrationsthema. Der
Produktivbestand wurde nicht angefasst.

## W4-3 Doctor-Textlint — PASS

`kb.doctor.text-lint-enabled` ist standardmäßig `false`; der Doctor baut keine
50.000-Chunk-Scans mehr. Ein Opt-in bleibt für Wartungsläufe. Gemessen: Doctor
READY mit „suspicious_text_chunks: skipped“.

## W4-4 PDF-Outline/Seitenzahl — NOT IMPLEMENTED

Erfordert Schema-Migration und `--kb.full-rescan=true`; beides ist ohne
Freigabe/Wartungsfenster nicht zulässig. Kein Code wurde vorgetäuscht.

## W4-5 Einheitliche Job-Historie — NOT IMPLEMENTED

Admin-Jobs und Spring-Batch-Executions bleiben getrennt. Ein read-only Aggregat
ist möglich, aber ohne UI-Anbindung und Tests nicht als geliefert markiert.

## W4-6 Backup/Health im Dashboard — PARTIAL

Der Doctor zeigt das Backup-Alter (`backup-current`/`backup-stale`/
`backup-missing`). Das Dashboard/React hat noch keine eigenen Felder dafür und
keine 7-Tage-Warnung; die API-/UI-Arbeit ist offen.

## Verifikation

`mvn -B -ntp verify` grün (1943 Tests, PMD). Die 429-Filtertests laufen ohne
Server. Ein Docker-Stop-Test wurde nicht erneut ausgeführt; der Graceful-
Shutdown ist mit 20 s konfiguriert und ein normaler SIGTERM stoppte den
Wire-Server in < 1 s.

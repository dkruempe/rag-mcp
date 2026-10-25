# H2/SQLite-Migration — Verifikation

**Stand:** 2026-10-25
**Bezug:** [PLAN.md](../PLAN.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [USAGE.md](USAGE.md)
**Status:** H2 technisch tragfähig, SQLite nicht empfohlen; Derby bleibt Default

## 1. Ziel

Prüfen, ob Derby als System of Record durch H2 oder SQLite ersetzt werden kann, um
- Ingestion während des laufenden `serve`-Betriebs,
- Docker-Betrieb und
- mehrere DB-Prozesse (z. B. CLI + Serve) zu ermöglichen.

## 2. Verifikation

Getestet mit H2 **2.3.232** (JDBC, In-Memory):

```bash
java -cp h2-2.3.232.jar org.h2.tools.RunScript \
  -url 'jdbc:h2:mem:kbtest;DB_CLOSE_DELAY=-1' -user sa \
  -script src/main/resources/db/schema.sql
# Exit 0
```

Auch das Spring-Batch-Schema läuft unverändert:

```bash
unzip -p spring-batch-core-*.jar org/springframework/batch/core/schema-h2.sql > batch-h2.sql
java -cp h2-2.3.232.jar org.h2.tools.RunScript \
  -url 'jdbc:h2:mem:kbtest;DB_CLOSE_DELAY=-1' -user sa -script batch-h2.sql
# Exit 0
```

Ergebnis: **Das Anwendungsschema und das Batch-Schema sind H2-kompatibel.** Keine
Derby-spezifischen Typen im Kern (`GENERATED ALWAYS AS IDENTITY`, `CLOB`, `BOOLEAN`,
`SEQUENCE`, `CREATE INDEX`).

## 3. Code-Blocker für eine Migration

| Stelle | Problem | Aufwand |
|---|---|---|
| `DatabaseBootstrap` | Batch-Schema fest auf `schema-derby.sql` | klein: Produktname erkennen, `schema-h2.sql` wählen |
| `BackupService` | `SYSCS_UTIL.SYSCS_BACKUP_DATABASE` | klein: H2 `BACKUP TO '<dir>'` |
| `KbRuntime` | setzt Derby-Systemproperties und `derby/`-Verzeichnis | klein: nur bei Derby-URL setzen |
| Tests | `KbIntegrationTest` nutzt Derby-Memory | mittel: H2-Testprofil |
| `KbInstanceLock` | schützt `KB_HOME`, nicht die DB | bleibt nötig (Lucene `write.lock`) |
| Health/Texte | „Derby“ in Meldungen | klein |

## 4. H2 vs. SQLite

| Kriterium | H2 | SQLite |
|---|---|---|
| Spring-Batch-Schema | **vorhanden** (`schema-h2.sql`) | fehlt, müsste gepflegt werden |
| JDBC-Treiber | offiziell, reif | xerial, reif, aber weniger SQL |
| Parallele Prozesse | `AUTO_SERVER=TRUE` möglich | WAL + Busy-Timeout, begrenzt |
| CLOB/BLOB/BOOLEAN | kompatibel | CLOB/Typen anders |
| Docker | eine Datei/Volume | eine Datei/Volume |
| Fazit | **empfohlen** | **nicht empfohlen** für diesen Stack |

## 5. Wichtige Erkenntnis: Laufzeit-Ingestion braucht kein H2

`kb_ingest` läuft bereits **im selben JVM** wie `serve` (Admin-Tool, asynchron,
serialisiert). Damit ist Ingestion während des laufenden Daemons möglich — mit Derby.
H2 ändert daran nichts, weil **Lucene weiterhin nur einen `IndexWriter`** pro Index
zulässt. Zwei getrennte App-Prozesse auf demselben `KB_HOME` bleiben auch mit H2 unsicher.

H2 hilft nur bei:
- externem DB-Zugriff (DBeaver/`ij`),
- CLI + Serve parallel, wenn der Lucene-Zugriff anders gelöst wird,
- Migration auf einen zentralen DB-Host (dann ist Lucene aber weiterhin lokal).

## 6. Entscheidung

1. **Derby bleibt Default** für die bestehende Installation.
2. **H2 wird als optionale URL** vorbereitet (`KB_DB_URL=jdbc:h2:file:...`), inklusive
   Schema-Auswahl und Backup. Kein automatischer Datenimport Derby→H2.
3. **SQLite wird verworfen**: kein Batch-Schema, schwächere Parallelität, Typ-/CLOB-Risiken.
4. **Laufzeit-Ingestion** wird über `kb_ingest` im `serve`-Prozess dokumentiert und im
   Docker-Setup aktiviert; kein zweiter Prozess.
5. Ein späterer **Derby→H2-Export** ist möglich (Schema kompatibel), aber nicht Teil dieses
   Schnitts.

## 7. Offene Punkte

- H2-Datei-Backup und Restore-Drill testen.
- H2-`AUTO_SERVER` mit zwei CLI-Prozessen testen (ohne Lucene-Schreibzugriff).
- Migrationswerkzeug Derby→H2 (Daten, Sequenzen, `schema_version`).
- Docker-Image mit H2-Default oder Derby-Default? Empfehlung: **H2 im Container**, weil
  ein Volume und externe Tools einfacher sind; Lucene bleibt im selben Container.

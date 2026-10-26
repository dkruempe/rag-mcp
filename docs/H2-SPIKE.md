# H2/SQLite-Migration — Verifikation

**Stand:** 2026-10-25
**Bezug:** [PLAN.md](../PLAN.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [USAGE.md](USAGE.md) · [OPERATIONS.md](OPERATIONS.md)
**Status:** H2 **optional implementiert** (Commit `699f0f1`), SQLite verworfen; Derby bleibt Default
**Runtime:** H2 2.3.232 als optionale Abhängigkeit

## 1. Ziel

Prüfen, ob Derby als System of Record durch H2 oder SQLite ersetzt werden kann, um
- Ingestion während des laufenden `serve`-Betriebs,
- Docker-Betrieb und
- mehrere DB-Prozesse (z. B. CLI + Serve) zu ermöglichen.

## 2. Verifikation

Der Spike wurde mit H2 **2.3.232** (JDBC, In-Memory) durchgeführt. Seit Commit `699f0f1`
ist H2 als optionale Laufzeitabhängigkeit im Build; Derby bleibt der Default. Die
Spike-Befehle:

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

## 3. Code-Blocker und Umsetzungsstand

| Stelle | Problem | Stand |
|---|---|---|
| `DatabaseBootstrap` | Batch-Schema fest auf `schema-derby.sql` | **umgesetzt:** Produktname erkennen, `schema-h2.sql` wählen; `schema.sql` geteilt |
| `BackupService` | `SYSCS_UTIL.SYSCS_BACKUP_DATABASE` | **umgesetzt:** H2 `BACKUP TO '<dir>'`, Archiv `kb.zip` |
| `KbRuntime` | setzt Derby-Systemproperties und `derby/`-Verzeichnis | **umgesetzt:** nur bei Derby-URL setzen |
| Tests | `KbIntegrationTest` nutzt Derby-Memory | **umgesetzt:** H2-Schema-/Bootstrap-/Store-/Batch-Smoke; Gesamtlauf 334 Tests (Stand des Spikes) |
| `KbInstanceLock` | schützt `KB_HOME`, nicht die DB | **bleibt nötig** (Lucene `write.lock`) |
| Seeds | `SYSIBM.SYSDUMMY1` ist Derby-spezifisch | **umgesetzt:** portables `VALUES (0)` |
| Health/Texte | „Derby“ in Meldungen | nicht separat geprüft |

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
2. **H2 ist als optionale URL implementiert** (`KB_DB_URL=jdbc:h2:file:...`), inklusive
   Schema-Auswahl, Backup und portablen Seeds. Kein automatischer Datenimport Derby→H2;
   H2 braucht ein frisches `KB_HOME`.
3. **SQLite wird verworfen**: kein Batch-Schema, schwächere Parallelität, Typ-/CLOB-Risiken.
4. **Laufzeit-Ingestion** läuft über `kb_ingest` im `serve`-Prozess und ist im Docker-Setup
   aktiviert; kein zweiter Prozess.
5. Ein späterer **Derby→H2-Export** ist möglich (Schema kompatibel), aber nicht Teil dieses
   Schnitts. **Keine Datenmigration** vorhanden.

## 7. Offene Punkte

- **H2-Zugangsdaten:** Benutzer und Passwort sind derzeit leer; der Schutz ist der Datei-/
  Volume-Zugriff. Eine explizite Auth-Konfiguration ist offen.
- **H2-Restore-Drill:** `BACKUP TO` ist implementiert; ein Restore-/Verify-Lauf für H2
  fehlt (der bestehende Drill deckt Derby ab).
- **H2-Datenmigration:** kein Derby→H2-Werkzeug (Daten, Sequenzen, `schema_version`).
- **H2-`AUTO_SERVER`:** DB-Mehrprozesse sind möglich; Lucene bleibt Single-Writer, der
  Instanz-Lock bleibt. Ein Mehrprozess-Betrieb ohne Lucene-Schreibzugriff ist nicht
  dokumentiert/getestet.
- **Docker-Image:** Derby ist Compose-Default (import-kompatibel); H2 bleibt optional
  über `KB_DB_URL`. Der lokale Image-Build ist mangels `docker.sock`-Recht offen.
  Lucene bleibt im selben Container.

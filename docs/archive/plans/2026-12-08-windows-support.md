---
status: archived
updated: 2026-12-08
supersedes: []
---

# Windows-Unterstützung für Installer und CLI

## Ziel

`rag-mcp`/`kb` soll auf Windows nativ installierbar und betreibbar sein:
Installation, Start/Stop, Status, Logs, Doctor, Backup, Update, Rollback und
Uninstall wie unter Linux/macOS — ohne Docker und ohne WSL.

Der Windows-Pfad nutzt dasselbe Release-Artefakt, dieselbe Verzeichnislogik und
dieselben Kommando-Verträge wie der Unix-Pfad. Der Unix-Pfad bleibt inhaltlich
unverändert; beide Archive erhalten nur die neuen PowerShell-Dateien dazu.

## Analyse: was blockiert Windows heute

Die Anwendung selbst ist portabel: Derby, Lucene und ONNX-Runtime bringen
Windows-Natives mit, `ConfigDiagnostics.isWorldWritable` und
`BackupBundle.restrictToOwner` fangen `UnsupportedOperationException` bereits ab.
Blockiert ist ausschließlich die Betriebsschicht:

| Datei | Unix-Annahme | Wirkung auf Windows |
|---|---|---|
| `install/install.sh` | `uname`, `tar`, `chmod`, `chown`, `ln -sfn`, `systemctl`, `launchctl`, `id` | nicht ausführbar |
| `install/rag-mcp` | `readlink`, `kill`, `nohup`, `runuser`, `tail -f`, Symlink-Auflösung | nicht ausführbar |
| `install/tests/run.sh` | `-L`/`readlink` auf `current`, `stat -c %a`, `uname -s` | nicht ausführbar |
| `scripts/package-release.sh` | nur `tar.gz`, `zip` nicht vorgesehen | Windows-Installer müsste auf `tar.exe` bauen |
| `.github/workflows/ci.yml` | `installer`, `installer-macos`, `installer-system` | kein Windows-Job |
| `docs/INSTALL.md`, `README.md`, `docs/README.md`, `docs/DEVELOPMENT.md`, `docs/TROUBLESHOOTING.md`, `docs/UPGRADING.md`, `docs/SECURITY.md` | „Windows not supported natively" bzw. Linux-Pfade | falsche Aussage nach Umsetzung |

Zusätzlich Unix-spezifisch, aber bereits als Fallback behandelt: POSIX-Dateirechte
(`0700`/`0600`) — unter Windows werden sie über ACLs abgebildet.

## Entscheidung

**Parallele PowerShell-Implementierung** (`install/install.ps1`,
`install/rag-mcp.ps1`, `install/rag-mcp.cmd`, `install/tests/run.ps1`); Bash
bleibt funktional unangetastet.

Begründung:

1. **Keine neue Runtime.** PowerShell 5.1 ist auf jedem Windows 10/11 vorhanden.
   Python und Node sind es nicht — ein Bootstrap müsste dort wieder über eine
   Shell laufen, die es nicht gibt. Ein Python-/Node-Port würde also eine
   Abhängigkeit einführen, statt eine zu entfernen.
2. **Kein Regressionsrisiko auf Linux/macOS.** Der Bash-Pfad wird weiter von
   `installer`/`installer-macos`/`installer-system` getestet; an seinem Verhalten
   ändert sich nichts.
3. **Gleiches Release-Artefakt.** Beide Installer konsumieren denselben Inhalt;
   nur das Container-Format unterscheidet sich (`tar.gz` vs. `zip`).
4. **Testbar in CI.** `windows-latest` kann den PowerShell-Pfad real ausführen —
   in PowerShell 5.1 und 7.

Verworfen: Python-Port (Runtime fehlt), Node/TypeScript-Port (Runtime fehlt,
größter Umbau), MSI/MSIX/jpackage (kein Setup nötig, kein Signatur-Zwang),
Windows-Dienst via `sc.exe`/WinSW (Admin-Rechte, zusätzliche Binärdatei).

## Zielarchitektur

### Release-Artefakte

`scripts/package-release.sh` erzeugt zusätzlich zum bestehenden Tarball:

| Asset | Inhalt | Konsument |
|---|---|---|
| `kb-<version>.tar.gz` (+`.sha256`) | erweitert, s. u. | `install.sh`, Homebrew |
| `kb-<version>.zip` (+`.sha256`) | identischer Inhalt | `install.ps1` |

Gemeinsamer Inhalt beider Archive (dieser Plan ergänzt die letzten vier):

```
kb-<version>/
  kb.jar
  bin/rag-mcp           # bash
  bin/rag-mcp.ps1       # PowerShell-CLI
  bin/rag-mcp.cmd       # cmd.exe-Shim
  share/install.sh
  share/install.ps1
  LICENSE
  NOTICE
```

Das ZIP wird nur erzeugt, wenn `zip` vorhanden ist oder `KB_PACKAGE_ZIP=1` gesetzt
ist. Der `build`-Job und der Release-Job installieren `zip` explizit und setzen
das Flag; `install/tests/run.sh` bleibt damit auch auf Hosts ohne `zip`
lauffähig. `release-facts.env` bekommt `KB_RELEASE_ZIP` und
`KB_RELEASE_ZIP_SHA256`; `KB_RELEASE_SHA256` bleibt die Tarball-Prüfsumme für die
Homebrew-Formula.

### Layout unter Windows

| Zweck | Pfad | Entspricht Unix |
|---|---|---|
| Programm (versioniert) | `%LOCALAPPDATA%\rag-mcp\versions\<v>` | `<prefix>/versions` |
| Aktive Version | `%LOCALAPPDATA%\rag-mcp\current.txt` (Inhalt `versions\<v>`) | `current`-Symlink |
| Konfiguration | `%APPDATA%\rag-mcp` | `~/.config/rag-mcp` |
| Daten (`KB_HOME`) | `%LOCALAPPDATA%\rag-mcp\data` | `<prefix>/data` |
| Logs | `%LOCALAPPDATA%\rag-mcp\logs` | `~/.local/state/rag-mcp/logs` |
| Shim + stabile CLI | `%LOCALAPPDATA%\rag-mcp\bin\{rag-mcp.cmd,rag-mcp.ps1,rag-mcp.env}` | `~/.local/bin/rag-mcp` |
| Autostart (optional) | Aufgabe `rag-mcp` im Task Scheduler | systemd-User-Unit / LaunchAgent |

`current.txt` statt Symlink/Junction: Junctions funktionieren zwar ohne
Admin-Rechte, sind aber für Backup-/Sicherungswerkzeuge und Nicht-Entwickler ein
Sonderfall. Eine Textdatei ist explizit und testbar. `-Prefix/-Config/-Data/
-Logs/-Bin` überschreiben die Defaults wie im Bash-Installer.

**Shim-Ziel (eindeutig):** `bin\rag-mcp.ps1` ist eine stabile Kopie des
Launchers. Sie liest `bin\rag-mcp.env` (Pfad zur Konfiguration) und `install.env`
(App-Root, Daten, Logs, Version) und löst das Jar über `current.txt` auf. Das
`.cmd` ruft immer das gleichnamige `.ps1` im selben Verzeichnis auf. `install`
und `update` schreiben beide Kopien nach dem Versionswechsel neu; ein laufendes
Skript darf überschrieben werden, weil PowerShell es vollständig gelesen hat,
bevor es ausgeführt wird. Der Rollback schreibt sie ebenfalls neu.

### Verträge, die beide Implementierungen teilen

- **`install.env`**: unverändertes Bash-Format `KEY='value'` (Escaping `'\''`).
  Sie wird nach `$CONFIG_DIR`, `$PREFIX` **und** als Locator
  `%…%\bin\rag-mcp.env` geschrieben, damit die CLI eine benutzerdefinierte
  Konfiguration ohne `RAG_MCP_CONFIG_DIR` findet (wie der Bash-Pfad über den
  aufgelösten Symlink). `mcp.env` wird nur zur Kompatibilität geschrieben; unter
  Windows liest sie niemand (kein systemd `EnvironmentFile`).
- **CLI**: dieselben Kommandos (`start stop restart status logs doctor backup
  update uninstall config version connect ingest init help __serve`), dieselben
  Flags (`--version`, `--purge`, `--yes`, `--full`, `--full-rescan`, `--no-start`,
  `--force`, `-f`/`--follow`) und dieselben Exit-Codes (`status`/`doctor`: 0 =
  gesund, 1 = degraded/gestoppt).
- **Release-Auflösung**: neueste stabile Release mit passendem Asset, nie ein
  Branch; `--version` pinnt; `RAG_MCP_BASE_URL` unterstützt `https://` und
  `file://`; `RAG_MCP_SHA256` ist eine zweite, optionale Prüfsumme.
- **Sicherheit**: SHA-256 ist Pflicht; `https://` oder `file://` als Release-Basis,
  kein Klartext-HTTP. Pfadprüfung vor dem Entpacken (absolute Pfade, Laufwerkspfade,
  `..` auch mit angehängten Punkten/Leerzeichen, alternative Datenströme, reservierte
  Gerätenamen, Symlink-Einträge, mit normalisierten `\` und `/`), Größen-/Eintragsgrenze,
  Containment-Prüfung nach dem Entpacken. Token nur owner-lesbar (ACL, fail-closed für
  Konfiguration/Daten/Logs auf Nicht-NTFS). Bestehende `application.yml`, Token und Daten
  werden nie überschrieben. Diesel-origin-`.sha256` ist eine Korruptionsprüfung, keine
  Signatur; für Mirrors `RAG_MCP_SHA256` pinnen (steht in `docs/SECURITY.md`).
- **JVM-Aufruf**: identische Optionen (`-Xms256m -Xmx2g`, `-XX:ErrorFile`,
  Heap-Dump, `--kb.home`, `--spring.config.additional-location`, `--kb.mode`).
- **Update**: Pre-Update-Backup, Version bleibt für Rollback liegen,
  Doctor-Check, Rollback bei Fehler — dieselbe Reihenfolge wie `cmd_update`,
  zusätzlich wird der Launcher im `bin`-Verzeichnis synchronisiert.

### Dienst-/Startmodell und Stop-Semantik

- **Default**: Hintergrundprozess über `ProcessStartInfo` (`cmd.exe /c … >> log`),
  `CreateNoWindow`, mit PID-Datei unter `<data>\run\rag-mcp.pid` und `console.log` — das
  Windows-Pendant zum Bash-Fallback ohne systemd/launchd. Keine Admin-Rechte, kein
  geerbtes stdout/stderr-Handle (ein verschachtelter Start kann den Aufrufer nicht
  blockieren).
- **Opt-in `-Service`**: `install.ps1` rendert eine Task-Scheduler-XML
  (Logon-Trigger, `LeastPrivilege`, Aktion `rag-mcp.ps1 __serve`) und registriert
  sie per `schtasks /Create /XML`. `rag-mcp start|stop|status` erkennt die Aufgabe
  über `Get-ScheduledTask` und nutzt `Start-ScheduledTask`/`Stop-ScheduledTask`.
  Der Dienst wird nie stillschweigend registriert; `uninstall` entfernt ihn.
- **Stop ist ein harter Abbruch — bewusst und dokumentiert.** Windows kann einem
  prozesslosen Hintergrundprozess kein SIGTERM zustellen; `Stop-Process` ist
  `TerminateProcess` (Shutdown-Hooks laufen nicht). Deshalb:
  1. `stop` beendet zuerst die in der PID-Datei eingetragene JVM (auch bei einer
     Aufgabe), dann die Aufgabe selbst. Damit bleiben keine `java.exe`-Kinder und
     kein `.kb.lock` zurück.
  2. `stop` wartet, bis der Prozess beendet ist; mit dem Prozess fällt der
     `.kb.lock`. Der Windows-Smoke-Test führt danach `doctor` aus, das den Lock
     erneut erwirbt.
  3. Wie im Bash-Pfad gilt: während `batch`/`rebuild-index`/`eval` nicht stoppen.
     Nach einem erzwungenen Stop während eines Index-/Embedding-Laufs
     `--kb.mode=rebuild-index` und danach `--kb.mode=doctor` ausführen.
     `docs/TROUBLESHOOTING.md` und `docs/UPGRADING.md` sagen das ausdrücklich.
  4. Ein Test belegt: `start` → `stop` → `start` ist gesund und `doctor` grün.

### Windows-spezifische Abbildungen

| Unix | Windows |
|---|---|
| `0700`/`0600` | `icacls <dir> /inheritance:r /grant:r "<user>:(OI)(CI)F" "SYSTEM:(OI)(CI)F"`, für Dateien ohne `(OI)(CI)`. Best effort, Warnung bei Fehler; SYSTEM bleibt für Backup/VSS berechtigt. |
| Symlink `current` | `current.txt` |
| `kill` + Warten | `Stop-Process` + Warten (siehe Stop-Semantik) |
| `poll` auf `/actuator/health` | `Invoke-WebRequest` mit Retry-Schleife (90 s) |
| `tar -xzf` | `Expand-Archive` nach Pfadprüfung |
| `sha256sum` | `Get-FileHash -Algorithm SHA256` |
| `curl/wget` | `Invoke-WebRequest`; `file://` über `Copy-Item` |
| `tail -f` | `Get-Content -Wait -Tail 200` |
| `java -version` (stderr) | `& java -version 2>&1` parsen |
| `--install-java` | `winget install --id EclipseAdoptium.Temurin.21.JRE`, sonst Anleitung |
| `~/.local/bin` auf PATH | Benutzer-PATH-Eintrag standardmäßig, idempotent; `-NoPath` überspringt ihn, `uninstall` entfernt ihn |

## Arbeitspakete

### W1 — `install/install.ps1`

Parameter `-Version -Prefix -Config -Data -Logs -Bin -Host -Port -Service
-NoStart -InstallJava -NoPath -DryRun`; Env-Äquivalente wie im Bash-Pfad.
Funktionen: Plattform-/Java-Prüfung, Release-Auflösung (`Invoke-RestMethod` gegen
die GitHub-API mit TLS 1.2), Download + SHA-256, Pfadprüfung + Entpacken,
Versionsverzeichnis + `current.txt`, laufende Installation vor dem Ersetzen
stoppen (`install.sh`-Verhalten), `kb.jar --kb.mode=init`, `application.yml` nach
Config verschieben (bestehende gewinnt), Token generieren, `install.env`,
`mcp.env`, `bin`-Locator, Launcher-Kopien, ACLs, optional Task registrieren,
optional PATH ergänzen, Start + Health-Check, Rollback auf die vorige Version bei
Fehler. Muss unter PowerShell 5.1 **und** 7 laufen (kein `??`, kein Ternary,
`Set-StrictMode -Version Latest`, ASCII-only Quelltext).

### W2 — `install/rag-mcp.ps1` + `install/rag-mcp.cmd`

CLI mit allen Kommandos aus dem Vertrag, inklusive `update --no-start|--force`.
`rag-mcp.cmd` ruft `powershell.exe -NoProfile -ExecutionPolicy Bypass -File
"%~dp0rag-mcp.ps1" %*` auf (Windows PowerShell 5.1; PowerShell-7-Nutzer rufen das
`.ps1` direkt oder über `pwsh`). `__serve` startet die JVM im Vordergrund (für die
Task Scheduler). `update` synchronisiert Launcher, `.cmd` und Locator im `bin`.

### W3 — `scripts/package-release.sh`

Zusätzlich `kb-<version>.zip` + `.sha256` mit identischem Inhalt; `bin/rag-mcp.ps1`,
`bin/rag-mcp.cmd` und `share/install.ps1` kommen in **beide** Archive. Tarball-
Erzeugung bleibt unverändert. ZIP nur mit `zip` oder `KB_PACKAGE_ZIP=1`; sonst
klarer Hinweis. Zusätzlich prüft der CI-Build, dass beide Archive denselben
Dateibaum enthalten (`tar -tzf` vs. `unzip -Z1`, sortiert).

### W4 — `install/tests/run.ps1`

Pester-freie Testsuite analog `run.sh` (gleiche `ok`/`FAIL`-Ausgabe, Exitcode 1
bei Fehlern, `KEEP_TEST_DIR=1`). Sie erwartet `-ReleaseDir` mit den Zips für
0.2.0 und 0.2.1 und **leitet Varianten zur Laufzeit ab**: falsche/fehlende
Prüfsumme, `..`-Eintrag, Symlink-Eintrag und eine kaputte 0.2.2 werden mit
`System.IO.Compression.ZipFile` neu gebaut und neu gehasht. Abgedeckt:

1. Frischinstallation vollständig und idempotent (Token und Nutzdaten bleiben).
2. Falsche/fehlende Prüfsumme wird abgelehnt, nichts installiert.
3. `..`-Eintrag (auch `.. ` mit Leerzeichen), Symlink-Eintrag und Klartext-HTTP-Basis
   werden abgelehnt.
4. Altes Java wird mit Hinweis abgelehnt.
5. `doctor` legt die Derby-Datenbank an; `backup` enthält DB und Raw-Blob.
6. Update wechselt Version, behält Daten, legt Pre-Update-Backup an, Wiederholung
   ist No-op; der `bin`-Launcher wird mitgezogen.
7. Fehlgeschlagenes Update rollt auf die alte Version zurück.
8. Uninstall behält Daten; `--purge` verlangt Bestätigung und löscht dann.
9. Pfade mit Leerzeichen überstehen Install/Update/Uninstall.
10. `-DryRun` ändert nichts.
11. Task-Scheduler-XML ist wohlgeformt (Logon-Trigger, `LeastPrivilege`,
    `__serve`); Registrierung und Entfernung über `schtasks` werden geprüft.
12. Der Benutzer-PATH wird idempotent ergänzt; `-NoPath` überspringt ihn, `uninstall` entfernt ihn.
13. Der `.cmd`-Shim funktioniert (`cmd /c rag-mcp.cmd config path`).

### W5 — CI

- `build`-Job: `zip` installieren, `KB_PACKAGE_ZIP=1 scripts/package-release.sh
  0.2.0` und `… 0.2.1`, Archivinhalt vergleichen, `target/release/kb-*` +
  `release-facts.env` als Artefakt `kb-release` hochladen.
- Neuer Job `installer-windows` (`needs: build`, `windows-latest`,
  `timeout-minutes: 30`, Matrix `shell: [powershell, pwsh]`): Checkout, Java 21,
  `kb-release` herunterladen, `install/tests/run.ps1 -ReleaseDir target/release`,
  danach echter Smoke-Test mit dem Standard-Hintergrundprozess:
  `install.ps1 -NoStart`, `doctor`, `start`, Health auf Port 18082,
  `ingest` (Demo-Korpus aus `init`), eine Suchanfrage über die HTTP-API,
  Reinstall bei laufendem Dienst, `stop`, danach `doctor` (belegt, dass der
  Instanz-Lock frei ist).
- Die Matrix legt fest, welcher Interpreter getestet wird: `run.ps1` nutzt den
  jeweiligen Host (`powershell.exe` bzw. `pwsh.exe`); der `.cmd`-Shim wird im
  5.1-Lauf zusätzlich geprüft.
- `installer-windows` ist **kein** Required-Check (das bleiben `docs` und
  `build`), muss aber grün sein, bevor gemerged wird.

### W6 — Release-Workflow

`release.yml` veröffentlicht `kb-<version>.zip` und `.zip.sha256` mit; der
Dry-Run-Upload nimmt sie auf. Neuer Job `release-windows` (`needs: release`,
`windows-latest`, nur bei Tag-Push): lädt das **veröffentlichte** ZIP +
`.sha256`, installiert, `doctor`, `start`, Health, `stop` — analog zum
bestehenden Bash-Smoke-Test des Tarballs.

### W7 — Dokumentation

- `docs/INSTALL.md`: Windows-Zeile in der Plattformtabelle (getestet:
  `windows-latest`, Windows Server 2022 x64; Windows 10/11 x64 unterstützt;
  arm64 ungetestet/best effort), Abschnitt „Windows" (Ein-Zeiler
  `irm … | iex`, Variante mit `-Version` über
  `& ([scriptblock]::Create((irm …))) -Version 0.2.0`, Layout, Autostart,
  ACLs, Stop-Semantik, Update/Uninstall, Einschränkungen, Anforderung
  „PowerShell 5.1+"), Asset-Tabelle um ZIP und `share/install.ps1` ergänzen,
  Testmatrix-Satz korrigieren.
- `README.md`: Installationsabschnitt um Windows ergänzen, „Windows via
  Docker/WSL" durch den nativen Weg ersetzen (Docker bleibt Alternative).
- `docs/README.md`, `docs/DEVELOPMENT.md`: Plattform-/Testmatrix und
  `install/tests/run.ps1` erwähnen.
- `docs/UPGRADING.md`: Update/Rollback unter Windows, harter Stop und
  `rebuild-index`/`doctor` danach.
- `docs/TROUBLESHOOTING.md`: Zeile „unsupported operating system" ersetzen;
  Execution-Policy-Fallback (`Set-ExecutionPolicy -Scope CurrentUser` bzw.
  `Get-Content … | powershell -NoProfile -`), fehlendes Java, Port belegt,
  blockierte Datei bei Update, harter Stop.
- `docs/SECURITY.md`: Windows-ACLs und Checksum-Prüfung ergänzen.
- `CHANGELOG.md`: Eintrag unter `Unreleased`.
- `AGENTS.md`: Build-/Testzeile für `install/tests/run.ps1` und den
  Windows-CI-Job.
- `docs/plans/README.md`: Zeile für diesen Plan.
- `scripts/check-docs.sh` und `check-anchors.sh` müssen grün bleiben.

### W8 — Verifikation und Merge

1. `bash -n` und `shellcheck --severity=error` für geänderte Bash-Dateien.
2. `bash scripts/check-docs.sh`, `bash scripts/check-anchors.sh`.
3. `bash install/tests/run.sh` (Linux, unverändert grün) inkl. neuem Zip-Output.
4. `mvn -B -ntp verify` (unverändert; keine Java-Änderung).
5. Branch pushen, PR gegen `main`, CI abwarten (inkl. `installer-windows` in
   PS 5.1 und 7), Findings beheben, dann Merge nach `main`.

## Risiken und Gegenmaßnahmen

| Risiko | Gegenmaßnahme |
|---|---|
| PowerShell 5.1 läuft lokal nicht (Linux-Entwicklungsrechner) | Syntax- und Verhaltenstest ausschließlich in CI; PR-Gate ist der Windows-Job |
| Nicht-ASCII im Skript bricht 5.1 (UTF-8 ohne BOM = ANSI) | Quelltext ASCII-only; CI-Schritt prüft auf Bytes > 0x7F |
| Execution Policy blockiert `.ps1` | Shim mit `-ExecutionPolicy Bypass`, Ein-Zeiler über `iex`; Fallback dokumentiert |
| `Expand-Archive` in 5.1 ist langsam/streng | kleine Archive, Extraktion in frisches Temp-Verzeichnis |
| Zip-Slip über `\`-Separatoren | Normalisierung beider Separatoren vor der Prüfung |
| Harter Stop während Embedding/Index | dokumentiert, `stop` prüft Lock-Freigabe, danach `rebuild-index` + `doctor`; Test deckt start/stop/start ab |
| Datei-Lock beim Update (JVM/AV) | Dienst vorher stoppen, Retry-Schleife mit kurzem Backoff |
| Langer Pfad > 260 Zeichen | Defaults bleiben kurz; Grenze in Doku nennen |
| Task Scheduler im CI-Runner nicht erlaubt | Registrierung ist ein eigener Testabschnitt; falls der Runner sie verweigert, bleibt XML-Validierung + Doku und der Punkt wandert als Backlog in `docs/plans/README.md` |
| Divergenz zwischen Bash- und PowerShell-Pfad | gemeinsamer Vertrag, gleiche Testfälle in `run.sh`/`run.ps1`, beide in CI |

## Nicht-Ziele

- Echte Windows-Dienstinstallation (`sc.exe`, WinSW, `jpackage`, MSI/MSIX).
- Windows-Unterstützung für die Dev-Skripte unter `scripts/` (Bash; Quellbau mit
  `mvn` funktioniert, Hilfsskripte bleiben Unix).
- Volle Java-Testsuite auf Windows in CI (eigener Folgeschritt).
- Änderungen an Anwendungscode, Suche, Schema oder MCP.
- Windows-arm64-Zertifizierung (ungetestet, best effort).

## Exit-Kriterien

1. `installer-windows` grün auf `windows-latest` mit PowerShell 5.1 **und** 7
   (Install, Update, Rollback, Backup, Uninstall, Start/Stop/Health, Ingest,
   Suche, Reinstall bei laufendem Dienst).
2. `scripts/package-release.sh` erzeugt ZIP + SHA-256 mit identischem Dateibaum;
   der CI-Build vergleicht beide Archive; der Release-Workflow lädt das ZIP mit
   hoch und installiert es in `release-windows` aus dem veröffentlichten Asset.
3. Bestehende Jobs (`docs`, `build`, `scripts`, `installer`, `installer-macos`,
   `installer-system`, `installer-homebrew`) unverändert grün.
4. Alle Doku-Stellen, die die Plattformmatrix nennen (`docs/INSTALL.md`,
   `README.md`, `docs/README.md`, `docs/DEVELOPMENT.md`,
   `docs/TROUBLESHOOTING.md`, `docs/UPGRADING.md`, `docs/SECURITY.md`,
   `CHANGELOG.md`), sind aktualisiert; `check-docs.sh` und `check-anchors.sh`
   grün.
5. Kein Bash-Verhalten geändert; der Diff an `package-release.sh` ist additiv
   (ZIP-Erzeugung hinter `zip`/`KB_PACKAGE_ZIP`), der Tarball enthält nur die
   zusätzlichen PowerShell-Dateien.

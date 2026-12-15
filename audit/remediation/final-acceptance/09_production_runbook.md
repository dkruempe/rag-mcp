# 09 — Produktions-Runbook (vorbereitet, nicht ausgeführt)

**Zweck:** kontrollierte Übernahme der in dieser Runde verifizierten Änderungen. Das
Runbook trennt technische Freigabe von Produktivfreigabe. Es wurde in dieser Runde
**nicht** gegen `./data` ausgeführt.

## 0. Grundregeln

- Ein Prozess pro `KB_HOME`; `serve` vor jedem Batch-, Rebuild-, Eval-, Rescan- oder
  Retention-Lauf stoppen.
- Kein harter Timeout um `batch`, `rebuild-index`, `eval` oder `retention`; ein SIGTERM
  während ONNX-Inferenz kann einen nativen SIGSEGV auslösen.
- Embeddings/Index nur mit `--kb.embedding.threads=2 --kb.embedding.batch-size=8`.
- Backups und Restore-Drills vor jeder mutierenden Änderung.
- Keine Credentials, Tokens oder Passwörter in Logs, Tickets oder Screenshots.
- `./data` niemals direkt für Tests, Rescans oder Retention-Experimente verwenden;
  isolierte Kopien verwenden.

## 1. Freigabecheck vor jedem Produktivlauf

| Prüfung | Befehl / Nachweis |
|---|---|
| Arbeitsbaum und Jar | bekannter Commit/Stand, `target/kb.jar` gebaut |
| Korpus unverändert | `kb.mode=status`, Fingerprint notiert |
| Letztes Backup frisch und verifiziert | `doctor` mit `KB_BACKUP_ROOT`, `verify-backup` OK |
| Restore-Drill aktuell | letzter Drill dokumentiert |
| Kein aktiver Job | Dashboard/`kb_health`/Admin-Jobs |
| Wartungsfenster/Kommunikation | bestätigt |

## 2. Retention: Dry-Run und Apply

### Dry-Run (immer zuerst, ohne Änderung)

```bash
KB_HOME=/pfad/zu/data \
KB_BACKUP_ROOT=/home/dominik/kb-backups \
java -jar target/kb.jar --kb.mode=retention
```

Erwartete Ausgabe (Beispielstruktur):

```text
retention: mode=dry-run
retention: query_log checked=… deletable=… not_due=… cutoff=…
retention: raw checked=… deletable=… not_due=… protected_files=… referenced_paths=… referenced_missing=… skipped=… deletable_bytes=… cutoff=…
retention: backup root=… available=true bundles=… unreadable=… ageDays=… stale=…
retention: guards active_job=false apply_blocked=false
retention: no changes made (dry run)
```

Abnahme:

- `available=true` und `problem` leer; sonst zuerst Backup/`KB_BACKUP_ROOT` korrigieren.
- `deletable` prüfen; bei 0 ist kein Apply nötig.
- `protected_files`, `referenced_missing`, `skipped` und `not_due` erklären die
  Restmenge; eine unerwartet hohe `deletable`-Zahl stoppt den Lauf.
- `apply_blocked=true` nur nach Review und mit dokumentierter Ursache.

### Apply (nur mit ausdrücklicher Freigabe)

```bash
# Backup vorher prüfen!
KB_HOME=/pfad/zu/data \
KB_BACKUP_ROOT=/home/dominik/kb-backups \
KB_RETENTION_APPLY=true \
java -jar target/kb.jar --kb.mode=retention
```

- Der Lauf schreibt eine Zeile in `$KB_HOME/logs/retention-audit.jsonl`.
- Zweiter Lauf muss `deletedQueryLogRows=0`, `deletedRawFiles=0` melden.
- Kein `force` über die CLI; eine Fraktions-/Backup-Ausnahme ist ein separater,
  dokumentierter Code-/Review-Pfad.
- **Rollback:** Query-Log-Löschung und Raw-Löschung sind irreversibel; nur das
  verifizierte Backup stellt den Stand wieder her. Deshalb Backup + Dry-Run-Abnahme
  zwingend vor Apply.

## 3. PDF-Full-Rescan (separater Wartungslauf)

Voraussetzungen: Backup, isolierte Kopie, gestoppter `serve`, Wartungsfenster,
`--kb.embedding.threads=2 --kb.embedding.batch-size=8`.

```bash
# 1) Nur auf isolierter Kopie üben
KB_HOME=/pfad/zur/kopie java -jar target/kb.jar \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8
KB_HOME=/pfad/zur/kopie java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=/pfad/zur/kopie java -jar target/kb.jar --kb.mode=doctor

# 2) Nachkontrollen (SQL auf der Kopie)
#    - page_count NULL nur bei Nicht-PDFs/unlesbaren PDFs
#    - document_outline vorhanden, Seiten 1..page_count
#    - status READY, Fingerprint notiert
#    - Eval: IBM scoped/unscoped, Spring Boot, Spring Batch
```

Produktiv erst nach dokumentierter Abnahme der Kopie; danach dieselbe Sequenz auf
`./data` im Wartungsfenster. **Kein Rescan in dieser Runde ausgeführt.**

Abbruch/Rollback: Prozess sauber beenden, Logs sichern; Restore aus Backup, danach
`--kb.mode=rebuild-index`. Ein Restore ohne `raw/` macht PDF-Endpunkte unbrauchbar.

## 4. Answer Synthesis (optional, erst nach Qualitätsmessung)

Nicht Bestandteil der aktuellen Freigabe. Wenn eine lokale Runtime freigegeben wird:

```bash
# einmalig, nur mit Freigabe
ollama pull qwen2.5:3b

# 50-Antworten-Paket
KB_ANSWER_PROVIDER=ollama KB_ANSWER_MODEL=qwen2.5:3b \
  KB_HOME=./data java -jar target/kb.jar --kb.mode=answer-eval \
  --kb.answer.review-file=eval/questions-answer-review.yaml \
  --kb.answer.review-limit=50
```

Danach unabhängige Bewertung nach `07_answer_synthesis_readiness.md`. Freigabe nur bei
Citation Precision ≥ 0,90, Unsupported ≤ 0,05, verlässlicher Abstention, ohne kritisches
Security-Finding und mit reproduzierbarem `temperature: 0`-Lauf. Bis dahin bleibt
`kb.answer.provider=none`; `kb_answer` ist nicht Teil der sechs Default-Tools.

## 5. Deployment und laufender Betrieb

1. `mvn -B -ntp verify` und `mvn -B -ntp -Pfrontend -DskipTests package` aus dem
   freigegebenen Stand; Jar-Checksum notieren.
2. Backup + Verify + Restore-Drill.
3. `serve` starten; `/live` (Liveness) und `/ready` (Store/Index-Konsistenz) prüfen;
   `/api/dashboard` und Operations-Karte gegen echte Werte prüfen.
4. MCP-Contract (`scripts/mcp-contract.sh`) und einen echten `kb_search`-Call prüfen.
5. Nach dem Start: `status`/`doctor` READY, Backup-Alter, Retention-Dry-Run-Status,
   fehlgeschlagene Jobs im Dashboard.

## 6. Monitoring und Abbruchpunkte

| Signal | Reaktion |
|---|---|
| `/ready` DOWN oder `status` != READY | Kein Rescan/Apply; Ursache prüfen, ggf. `rebuild-index` |
| Backup fehlt/älter als 7 Tage | Vor mutierender Änderung stoppen, Backup/Verify |
| Retention `deletable` > Review-Erwartung oder Fraktions-Guard | Apply stoppen |
| Aktiver Job während Retention/Rescan | Warten; nicht erzwingen |
| ONNX-Crash / `hs_err_pid*.log` | Nach `rebuild-index` und `doctor` erneut prüfen |
| MCP-Toolzahl ungleich 6 (ohne bewusste Admin-Flags) | Deployment stoppen, Contract prüfen |

## 7. Nicht freigegeben

- Produktiver Retention-Apply in dieser Runde.
- Produktiver PDF-Full-Rescan.
- `kb_answer`-Aktivierung.
- Änderungen an Systemberechtigungen oder Docker-Socket.

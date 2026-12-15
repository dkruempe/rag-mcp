# 06 — Betriebsdashboard (W4-6)

## Backend

`/api/dashboard` (öffentlich, read-only) liefert additiv:

| Feld | Inhalt |
|---|---|
| `backup` | `available`, `newest`, `ageDays`, `stale` (> 7 Tage), `bundles`, `problem` |
| `health` | `live=true` (Prozess), `ready` (RuntimeStatus READY), `status`, `nextStep` |
| `retention` | `configured`, `dryRun`, `queryLogCandidates`, `rawCandidates`, `blocked`, `reasons` |
| `failedJobs` | bis zu 5 fehlgeschlagene Jobs aus der vereinheitlichten Historie |
| `runningJobs` | bis zu 5 laufende/wartende Jobs |

Backup-Alter wird aus dem Manifest (`createdAt`) gelesen, Fallback Verzeichnis-Mtime;
`BackupStatus.STALE_AFTER_DAYS=7` ist die Warnschwelle. Die Retention-Zahlen sind die
echten Dry-Run-Planwerte, keine Mock-Daten.

## UI

`frontend/src/features/dashboard/DashboardPage.tsx` ergänzt eine Karte „Operations“ mit:

- Readiness-Kachel (Ready/Status + nächster Schritt),
- Backup-Kachel (Alter in Tagen / Missing + Bundle-Zahl),
- Retention-Kachel (Dry run / Enabled / Blocked + Guard-Gründe),
- Active-jobs-Kachel inkl. Zähler letzter Fehler,
- Warnbanner bei Backup älter als 7 Tage,
- Liste der letzten fehlgeschlagenen Jobs.

Typen: `DashboardData` in `frontend/src/types/api.ts` erweitert. Keine Änderung an
Retrieval, MCP oder Auth.

## Verifikation

- Backend: `DashboardPageControllerTest` prüft `health`, `backup`, `retention`,
  `failedJobs`, `runningJobs` im JSON; bestehende HTML-/Progress-Tests unverändert grün.
- Frontend: `npm run typecheck`, `npm run lint`, `npm test` (10 Tests), `npm run build`.
- Browser: `npx playwright test tests/e2e/smoke.spec.ts` — 3/3 pass, inklusive der neuen
  Operations-Karte (Readiness, Latest backup, Retention sichtbar), keine
  Konsolenfehler.

## Status: **PASS**

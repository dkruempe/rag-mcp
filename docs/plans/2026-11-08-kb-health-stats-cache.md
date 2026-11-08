---
status: active
updated: 2026-11-08
supersedes: []
---

# Read-Cache für `kb_stats` und `kb_health`

## Problem

`kb_stats` und `kb_health` sind teuer:

- `kb_stats` ruft `StatsService.stats()` (mehrere Derby-Zählungen) plus
  `onlineMetrics()` (20 000 `query_log`-Zeilen) plus `chunksByKind`/
  `countChunksBySource`/`answerabilityFillRate` auf.
- `kb_health` ruft `RuntimeStatusService.status()` auf; das führt u. a. den
  200-Sample-ANN-Recall-Probe aus (Budget 1,5 s) und berechnet den
  Corpus-Fingerprint.

Gemessen: `kb_stats` 0,9–1,5 s, `kb_health` 1,6–1,8 s, während ein warmer
`kb_search` bei p50 43 ms/p95 67 ms liegt. Jeder Agent-Turn, der Stats/Health
aufruft, wird dadurch sekundenlang.

## Ziel

- Erster Zugriff berechnet Stats/Health und legt sie in einen Read-Cache.
- Weitere MCP-Aufrufe lesen ausschließlich den Cache; es gibt **keinen**
  `refresh`-Parameter.
- Cache wird bei Index-/Korpus-Änderungen invalidiert und im Hintergrund
  aktualisiert (stale-while-revalidate).
- `query_log`-Online-Metriken werden per TTL (Default 30 s) aktualisiert;
  `kb_health` per TTL (Default 60 s). Alte Werte bleiben sichtbar und werden
  als `cache_stale` markiert.
- Beim `serve`-Start wird der Cache im Hintergrund vorgewärmt.
- CLI `doctor`/`status` bleiben unverändert direkt und ungecacht.

## Design

Neuer `KbReadCache` (Spring-Service):

- `CachedStats`: `KbStats`, `AnswerabilityFillRate`, `chunksBySource`,
  `chunksByKind`, `capturedAt`, `stale`, `derbyRev`, `luceneGen`.
- `CachedHealth`: `RuntimeStatus`, `capturedAt`, `stale`, `derbyRev`,
  `luceneGen`.
- `getStats()`/`getHealth()`:
  - kein Cache ⇒ synchron berechnen, ablegen.
  - Cache vorhanden und frisch ⇒ sofort zurück.
  - abgelaufen oder Generation/Rev geändert ⇒ alten Wert sofort zurückgeben
    und genau einen Hintergrund-Refresh starten.
- Ein einzelner daemonisierter Executor; `AtomicReference` + `AtomicBoolean`
  gegen parallele Refreshes.
- Fehler beim Refresh: alten Cache behalten, `stale=true`, Fehler loggen;
  kein MCP-Fehler, solange ein Cache existiert.
- Index-Schlüssel: `derbyRev`, `luceneGen`, `chunkCount` aus
  `IndexStateRepository.load()`; eine Primary-Key-Zeile pro Zugriff.
- TTLs konfigurierbar:
  - `kb.cache.stats-ttl-seconds` (30)
  - `kb.cache.health-ttl-seconds` (60)
- `@EventListener(ApplicationReadyEvent)` wärmt nur in `serve`/`stdio` im
  Hintergrund; Batch/CLI bleiben unberührt.

MCP:

- `kb_stats` liest `KbReadCache.stats()` statt der Einzelabfragen.
- `kb_health` liest `KbReadCache.health()` statt `runtimeStatus.status()`.
- Antworten erhalten `cache_age_ms`, `cache_stale`, `cached_at`; keine
  `refresh`-Option.
- `stats_refresh`-Ring misst nur noch den Cache-Refresh, nicht den
  MCP-Aufruf.

## Nicht-Ziele

- Keine Änderung an `doctor`, `status`, `preflight`, `eval`.
- Keine Änderung an der ANN-Probe selbst; sie läuft nur noch beim
  Cache-Refresh.
- Keine Schema-Migration.

## Tests

- `KbReadCacheTest`: erster Zugriff berechnet; zweiter liest Cache; TTL
  markiert stale und startet genau einen Refresh; Generation/Rev-Wechsel
  invalidiert; Fehler behält alten Wert.
- `KbToolCatalogContractTest`: zwei `kb_stats`-Aufrufe rufen
  `StatsService.stats()` genau einmal; zwei `kb_health`-Aufrufe rufen
  `RuntimeStatusService.status(true)` genau einmal; kein `refresh`-Argument.
- `scripts/check-docs.sh`; volle Suite.

## Umsetzung 2026-11-08

- `KbReadCache` implementiert; erster Zugriff berechnet, Folgetreffer lesen den
  Cache. Index-/Korpus-Änderung (`derbyRev`, `luceneGen`, `chunkCount`) oder
  TTL startet genau einen Hintergrund-Refresh; der Aufrufer bekommt sofort den
  alten Wert mit `cache_stale=true`.
- `kb_stats`/`kb_health` haben keinen `refresh`-Parameter und lesen nur den
  Cache. Antworten enthalten `cache_age_ms`, `cache_stale`, `cached_at`.
- TTLs: `kb.cache.stats-ttl-seconds` (30), `kb.cache.health-ttl-seconds` (60);
  `serve`/`stdio` wärmen den Cache beim Start.
- Gemessen auf Port 18080: `kb_stats` erster Aufruf 59 ms, Folgetreffer
  8–9 ms; `kb_health` 5–7 ms (vorher 1,5–1,8 s).
- Tests: `KbReadCacheTest`, `KbToolCatalogContractTest` (zwei Aufrufe →
  eine Berechnung, kein `refresh`); volle Suite 1 458 Tests, 0 Failures,
  23 Skips.

## Exit

- `kb_stats`/`kb_health` nach dem ersten Aufruf im Millisekundenbereich.
- Kein MCP-Parameter zum Erzwingen einer Neuberechnung.
- Index-/Korpus-Änderung wird nach dem nächsten Zugriff sichtbar; TTL
  aktualisiert Query-Metriken.
- Tests und Doku grün.

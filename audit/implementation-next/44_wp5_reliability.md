# 44 — WP5 Reliability: Bounded Coalesced Search Waits (2026-12-19)

**Ergebnis: Angenommen.** Identische parallele Suchen teilen sich weiterhin eine
Berechnung, aber ein wartender Aufrufer hängt nicht mehr unbegrenzt an einem
blockierten Leader: Nach `kb.search.coalesce-timeout-millis` berechnet er seine
Retrieval selbst.

## Ausgangsbefund

Audit 35 (Reliability and Lifecycle Verification) dokumentierte, dass
`SearchService.await` auf `CompletableFuture.join()` des Leader-Aufrufs wartete.
Ein hängender oder sehr langsamer Leader band damit alle identischen Follower
unbegrenzt.

## Änderungen

### Konfiguration

- `KbProperties.Search.coalesceTimeoutMillis`, Default `30_000`, geklemmt auf
  `0..600_000` (`0` = unbegrenzt, bisheriges Verhalten).
- `src/main/resources/application.yml`: `kb.search.coalesce-timeout-millis` /
  `KB_SEARCH_COALESCE_TIMEOUT_MILLIS`.

### `SearchService.awaitOrCompute`

- Wartet mit `leader.get(timeoutMillis, MILLISECONDS)`.
- Bei `TimeoutException`: WARN-Log, `timings.coalesced = false` (wenn Cache aktiv),
  Cache-Event `coalesce_timeout`, danach eigene Berechnung über
  `retrieveUncached` mit denselben effektiven Parametern.
- `InterruptedException`: Interrupt-Flag wiederherstellen und in
  `SearchException(BACKEND_ERROR)` übersetzen.
- `ExecutionException`/`CompletionException`: Ursache über `failure(Throwable)`
  unverändert weiterreichen (`RuntimeException`, `Error`, `IOException` als
  `SearchException`, sonst `IllegalStateException`).
- Timeout `0` behält den unbegrenzten `join()`-Pfad.

Die Koaleszenz selbst (Leader/Follower-Zähler, Cache-Eintrag, Leader-Future)
bleibt unverändert; nur die Wartezeit der Follower ist begrenzt.

## Test

`SearchServiceTest::coalescedWaiterComputesIndependentlyWhenLeaderStalls`:

- Timeout 100 ms, Leader blockiert im Mock-Index, Follower startet identisch.
- Prüft `coalescedSearches() == 1`, dass der Follower innerhalb von 5 s mit
  normalem Ergebnis zurückkehrt, dass der Index zweimal aufgerufen wurde und der
  Leader noch nicht beendet ist.
- Nach Freigabe des Leaders liefert auch dieser sein Ergebnis; weiterhin nur zwei
  Index-Aufrufe.

Suite: 2191 Tests (13 skipped), `mvn -B -ntp verify` grün inklusive PMD-Gate.

## Entscheidung

Angenommen. Endlicher Default schützt vor blockierten Requests, `0` erlaubt die
bewusste Rückkehr zum alten Verhalten, und der Fallback bleibt cache- und
metrikseitig sichtbar (`coalesce_timeout`).

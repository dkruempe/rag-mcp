---
status: archived
updated: 2026-10-26
supersedes: []
---

# Usability-Roadmap

**Stand:** 2026-10-25
**Bezug:** [PLAN.md](../../../PLAN.md), [README.md](../../../README.md)
**Status:** P0–P3, read-only Website (Q3.1–Q3.3) und Admin-UI (Phase 0–2 plus Phase-3-Kern) umgesetzt; P4-Rest (Modell-Manager, Leitplanken) und P5-Packaging (`jpackage`) offen. Details und bewusste Grenzen: [ADMIN-UI-PLAN.md](2026-10-26-admin-ui.md).

## Leitprinzip

Das größte Usability-Problem ist aktuell nicht die fehlende UI, sondern der
**unehrliche Zustand** der App. Sie meldet zu oft „OK“, obwohl nichts passiert ist,
und zu oft „UP“, obwohl der Index hinterherhängt. Eine UI über solchen stillen
Fehlern macht die Fehler nur schöner, nicht besser.

Deshalb gilt:

> **Erst Vertrauen und Selbsterklärung, dann Oberfläche.**
> Die UI ist danach die Darstellung derselben Wahrheit – nicht der Ort, an dem
> Wahrheit entsteht.

Jede Funktion soll drei Fragen beantworten können:

1. **Was ist der Zustand?** (`ready` / `degraded` / `down`, mit Gründen)
2. **Warum ist das Ergebnis so?** (Query, Filter, Modus, Index, Quelle)
3. **Was ist der nächste sinnvolle Schritt?** (konkreter Befehl oder Aktion)

## Perspektiven

Die Empfehlungen wurden aus fünf parallelen Blickwinkeln gesammelt und verdichtet:

- First-Run und täglicher Workflow
- Suchqualität und Vertrauen
- Source-Onboarding und Ingestion
- MCP-/IDE-Integration
- Betrieb, Portabilität und Barrierefreiheit

Deckungsgleich war: **Status, Diagnose, Fehlerwahrheit und Onboarding** bringen
mehr als jedes zusätzliche Feature.

---

## 1. Sieben Usability-Bugs, die zuerst weg müssen

Das sind keine „nice to haves“. Das sind Stellen, an denen die App den Nutzer
aktiv täuscht.

| # | Fund | Wirkung | Ort |
|---|---|---|---|
| 1 | `SourceRegistrar` ruft bei jedem Start `upsert()` und überschreibt `base_uri`, `license_tag`, `configJson`, `enabled` aus YAML | Jede Laufzeit-Änderung an Quellen ist nach dem nächsten Start weg | `src/main/java/org/example/kb/config/SourceRegistrar.java` |
| 2 | `DiscoverTasklet` beendet sich bei 0 Quellen/0 Kandidaten mit `FINISHED` | Job ist `COMPLETED`, Exit 0, Index leer – „grüner Kaputtlauf“ | `src/main/java/org/example/kb/ingest/batch/DiscoverTasklet.java` |
| 3 | `DocumentStatus.FAILED` wird nie gesetzt; Skips bleiben `PENDING`; Skip-Listener loggt nur `WARN`; `skipLimit(50)` killt den ganzen Lauf | Fehler unsichtbar, Endlos-Retry, gesunde Quellen sterben mit | `DocumentIngestProcessor`, `IngestJobConfiguration` |
| 4 | Unbekannter `--kb.mode` loggt `WARN` und exitet **0**; `isWebMode` behandelt Unbekanntes als Web | Tippfehler startet Web-Server oder tut still nichts | `ModeRunner`, `KbRuntime` |
| 5 | `KbHealthIndicator` meldet `UP` trotz `index_lag=true` | Health lügt; Client/Modell denkt, alles sei frisch | `src/main/java/org/example/kb/config/KbHealthIndicator.java` |
| 6 | `hybrid` fällt ohne Modell still auf `keyword` zurück | Qualitätsverlust ohne sichtbare Warnung | `SearchService` |
| 7 | `stdio` braucht **beides**: `--kb.mode=stdio` und `--kb.mcp.transport=stdio`; sonst wartet der Latch ohne MCP-Server | Client hängt, Ursache unklar | `ModeRunner`, `McpStdioConfiguration` |

**Aufwand:** zusammen ca. 3–5 Tage.
**Wirkung:** stärker als jede Admin-UI.

### Akzeptanzkriterien für diese Fixes

- [ ] Ein zweiter Start überschreibt keine in Derby geänderten Quellen mehr.
- [ ] 0 Quellen / 0 Kandidaten erzeugen mindestens `WARN` und einen sichtbaren
      Status, nie einen stillen `COMPLETED`-Erfolg.
- [ ] Übersprungene Dokumente erhalten `FAILED` mit Grund, Zeitpunkt und
      Wiederholungszähler; `retry-failed` setzt nur diese zurück.
- [ ] Unbekannter Modus: Exit-Code 2, Hilfetext, kein Web-Server.
- [ ] Health meldet `degraded`, wenn Derby-Rev und Lucene-Rev auseinanderlaufen.
- [ ] Fehlendes Embedding-Modell ist in Antwort und Log als
      `keyword (Fallback: Modell fehlt)` sichtbar.
- [ ] `stdio` validiert das Flag-Paar beim Start und bricht mit klarer Meldung ab,
      wenn der Transport nicht passt.

---

## 2. Top-10-Empfehlungen

| Prio | Empfehlung | Nutzen | Aufwand |
|---|---|---|---|
| **P0** | **Ein gemeinsames Statusmodell**: `kb status`, `kb doctor`, MCP `kb_health` – `ready/degraded/down`, Gründe, nächster Schritt | Eine Wahrheit für CLI, MCP und später UI | M |
| **P0** | **Silent-Success abschaffen**: unbekannter Modus → Exit 2 + Hilfe; 0 Kandidaten → Warnung; `FAILED` setzen; Skip-Report; `retry-failed` | Kein „grün, aber leer“ mehr | S–M |
| **P0** | **Quellen-Autorität + Schema-Versionierung**: YAML nur Bootstrap oder `managed_by`-Spalte; `schema_version` + Migrationen | Laufzeit-Edits überleben; Upgrades brechen nicht still | M |
| **P0** | **Single-Instance + Port-/Endpoint-Wächter**: Dateilock, `instance.json`, Klartext statt `XSDB6`/Stacktrace | Zweiter Start ist kein Rätsel mehr | S |
| **P1** | **`kb init` + Demo-Korpus**: ein Befehl, kein YAML, 20 Spring-Docs offline, erste Testsuche | „In 5 Minuten zu einem Treffer“ | M |
| **P1** | **`kb connect` + `kb probe`**: Client-Config für OpenCode/Claude erzeugen/mergen, echter MCP-Handshake | Der Wert entsteht erst im Client; heute ist das Handarbeit | S–M |
| **P2** | **Query-Transparenz**: Original vs. expandiert, Glossar-Begriffe, Identifier, Filter, `mode_used` vs. `requested_mode`, Match-Felder | Modell und Nutzer verstehen den Treffer | S |
| **P2** | **Zero-Hit-Recovery**: Diagnose `empty_index`/`filter_mismatch`/`query_too_specific`, verworfene Terme, Vorschläge, `relaxed`-Flag | Kein ratloses Umformulieren | M |
| **P2** | **Dokumentgruppierung + Outline + Zitat-Deep-Link**: Treffer je Dokument, TOC, `#Lx-Ly`, `prev/next` | Verifizieren wird schnell statt Suchen im Text | M |
| **P3** | **Source-Preflight + Preview + Ingest-Digest**: Test ohne Schreiben, Chunk-Vorschau, „neu/geändert/unverändert/gelöscht/übersprungen“, nur Fehlgeschlagene erneut | umgesetzt (Q3.2): Preflight/Preview, `ingest-digest`, `retry-failed` | M–L |

### Ergänzend, aber später

- Backup/Restore mit Manifest und `verify-restore`
- Log-Rotation + Support-Bundle
- Modell-Manager mit Checksumme, Resume und Offline-Modus
- Platz- und Heap-Leitplanken
- Scheduling pro Quelle
- Feedback/Eval-in-the-Loop
- Gespeicherte Suchen und Query-History
- i18n und Barrierefreiheit der UI

---

## 3. Wenn nur fünf Dinge gebaut werden

1. **`kb status` / `kb doctor` / `kb_health`** – eine ehrliche Zustandsantwort.
2. **`kb init` + Demo-Korpus** – sofortiger Ersteindruck ohne Netz und ohne Modell.
3. **`kb connect` + `kb probe`** – in fünf Minuten in OpenCode/Claude.
4. **Query-Transparenz + Zero-Hit-Diagnose** – verstehen, warum Treffer oder nicht.
5. **Ingestion-Wahrheit** – `FAILED`, Skip-Gründe, Digest, Retry nur Fehlgeschlagene.

Dazu zwei stille Fundamente, ohne die 1–5 nicht halten:

- **Quellen-Autorität:** Klare Regel, ob YAML oder Derby die Wahrheit ist.
- **Schema-Versionierung:** Upgrades müssen vorwärts migrieren können.

Die sieht der Nutzer nie, aber ohne sie sind Laufzeit-Edits und Upgrades Glücksspiel.

---

## 4. UI-Einordnung

UI bleibt sinnvoll. Aber in dieser Reihenfolge:

1. **Read-only-UI zuerst**
   - Dashboard, Status, Suche, Dokumentansicht.
   - Keine Mutationen.
   - Sie zeigt nur, was `status`, `search` und `document` ohnehin liefern.

2. **Admin-UI danach**
   - Quellen, Jobs, MCP, Settings.
   - Erst wenn Quellen-Autorität, Job-Service und Fehlermodell stehen.

3. **Packaging zuletzt**
   - `jpackage` mit gebündelter JRE, `.desktop`/Startskripte.
   - Doppelklick auf `.jar` ist kein verlässlicher Installer.

**Stack:** Server-gerendertes HTML mit lokalem CSS/JS, kein SPA, kein npm, kein CDN,
kein Thymeleaf. `app.js` ist progressive Enhancement; die Seiten funktionieren ohne
JavaScript. Die UI ist eine dünne Schicht über denselben Services wie CLI und MCP.

### UI-MVP-Seiten

| Seite | Inhalt |
|---|---|
| Dashboard | Health, Docs/Chunks, Index-Lag, DB-Art, MCP-Status, letzte Jobs |
| Suche | Query-Playground, Filter, Treffer, Zitat, Dokumentansicht |
| Dokument | Outline, Abschnitte, Zeilenbereiche, `prev/next` |
| Jobs (später) | laufend/historisch, Fortschritt, Log-Tail, Cancel |
| Quellen (später) | CRUD, Test, Preview, Ingest |
| MCP (später) | Enable/Disable, URL, Token, Client-Snippets |
| Settings (später) | Hot-Settings, Restart-Marker, Backup/Rebuild/Eval |

---

## 5. Was bewusst nicht empfohlen wird

- **Kein SPA/React/npm-Build** – Toolchain-Overhead ohne Nutzen für Single-User.
- **Keine LLM-Antwortsynthese im Server** – der Server liefert Belege, der Client formuliert.
- **Keine Fake-Confidence** wie „87 % sicher“ – BM25/Cosine/RRF sind nicht kalibriert.
- **Keine Admin-Tools im normalen MCP** – Prompt-Injection darf keine Ingestion/Löschung auslösen.
- **Kein Connector-Plugin-System** – fünf feste Typen reichen.
- **Kein Multi-User/Cloud/Zwangstelemetrie** – bricht das lokale Versprechen.
- **Keine In-DB-Volltextsuche als Ersatz für Lucene** – doppelte Ranking-/Snippet-Logik.
- **Keine exakten Facettenzahlen pro Query** – teuer, Lock-Druck, Scheinpräzision.
- **Kein OCR/Installer/Auto-Updater vor dem Kern** – frisst Wochen ohne den täglichen Suchpfad zu verbessern.

---

## 6. Konkreter 2-Wochen-Schnitt

### Woche 1 – Wahrheit

- [x] `RuntimeStatus`-Service + `kb status` / `kb doctor` + MCP `kb_health`.
- [x] Silent-Success-Fixes: Modus-Exit, 0-Kandidaten-Warnung, `FAILED`, Skip-Report.
- [x] Single-Instance-Lock + Port-/Endpoint-Datei.
- [x] Quellen-Autorität + `schema_version`.

### Woche 2 – Einstieg und Suche

- [x] `kb init` + Demo-Korpus.
- [x] `kb connect` + `kb probe`.
- [x] Query-Interpretation, Match-Gründe, Zero-Hit-Diagnose.
- [x] Read-only-UI: Dashboard, Suche und Dokumentansicht (Q3.1).
- [x] Gemeinsame Website-Shell mit lokalem CSS/JS, Theme und mobiler Navigation (Q3.3).

### Definition of Done

Frischer Rechner:

1. Ein Befehl startet die App.
2. Demo-Korpus liefert sofort einen Treffer.
3. Ein Befehl verbindet OpenCode/Claude.
4. Die UI zeigt ehrlichen Status.
5. Kein grüner Leerlauf mehr.

---

## 7. Offene Entscheidungen

1. **Quellen-Autorität:** YAML nur für Neuanlagen (`managed_by=YAML`), oder YAML
   überschreibt bewusst weiter? Empfehlung: YAML nur Bootstrap, Derby ist
   Laufzeit-Wahrheit.
2. **Statusmodell:** Ein gemeinsamer Service für CLI, MCP und UI? Empfehlung: ja,
   keine zweite Health-Logik.
3. **Demo-Korpus:** Classpath-Ressource im Jar oder separates Download-Paket?
   Empfehlung: klein (20 Seiten) als Classpath, damit offline sofort nutzbar.
4. **`kb connect --write`:** Client-Configs automatisch mergen oder nur drucken?
   Empfehlung: Default nur drucken, `--write` mit Backup und Diff.
5. **Admin-UI-Auth:** umgesetzt als Form-Login + CSRF, unabhängig von der Bindung;
   Admin bleibt default aus, Compose bindet den Port auf Loopback.

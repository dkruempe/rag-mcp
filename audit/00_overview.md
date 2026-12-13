# Phase 1 – Orientierung und Bestandsaufnahme

**Audit-Gegenstand:** RAG-MCP (`kb`) – lokale Knowledge-Base-Anwendung
**Audit-Datum:** 2026-12-13
**Methode:** reine Black-Box-Interaktion über den Browser (Playwright gegen `http://127.0.0.1:8080`).
Kein Quellcode gelesen, keine Logs, keine Datenbank, keine Netzwerk-Details ausgewertet, außer dem,
was der Browser selbst sichtbar macht (gerenderte Seite, Accessibility-Snapshot, Konsolenmeldungen,
HTTP-Status der vom UI ausgelösten Requests).

---

## 1. Anwendungsübersicht

Die Anwendung präsentiert sich als **lokale Wissensdatenbank** mit einem schlanken, read-only
Lesebereich (Dashboard, Suche, Dokumente, Status) und einer optionalen, passwortgeschützten
**Admin-Konsole** (Betrieb, Daten, Qualität, System). Sie ist eine Single-Page-Anwendung mit
sichtbarer Server-Anbindung; alle Zustände stehen in der URL.

Sichtbare Kennzahlen beim Start (Dashboard):

| Kennzahl | Wert |
|---|---|
| Dokumente | 6.243 |
| Aktive Chunks | 97.313 |
| Indexierte Chunks | 97.313 |
| Embedding | enabled, `multilingual-e5-base` |
| Fehlgeschlagene Dokumente | 0 |
| Queries (in dieser Instanz) | ~111.000 |
| Antwortbarkeitsrate (Query-Log) | 57,6 % |
| p50 / p95 Suche | 53 ms / 163 ms |

Inhaltlich enthält die Instanz 22 Quellen (IBM-Handbücher als PDF, Spring-, Gradle-, Maven-,
Docker-, Kubernetes-, PostgreSQL-, JUnit-, TypeScript- und Home-Assistant-Dokumentation).
Der UI-Sprachraum ist durchgehend **Englisch**, Zahlen- und Datumsformate folgen der
**deutschen Browser-Locale** (`6.243`, `13.12.2026, 18:58:24`).

---

## 2. Navigationsstruktur

```
Header (immer sichtbar)
├── Brand "kb – local knowledge base"        → /
├── Dashboard                                → /
├── Search                                   → /search
├── Documents                                → /documents
├── Status                                   → /status
├── Admin (nur wenn KB_ADMIN_ENABLED=true)   → /admin
└── Theme-Umschalter (System → Dark → Light)

Admin-Konsole (Sidebar, nur nach Login)
├── OPERATE: Overview → /admin
│            Jobs     → /admin/jobs
│            Sources  → /admin/sources
│            Documents→ /admin/documents
├── DATA:    Backups  → /admin/backups
│            Import   → /admin/import
├── QUALITY: Evaluation Lab → /admin/evals
│            Ranking        → /admin/ranking
│            Optimizer      → /admin/optimizer
├── SYSTEM:  Settings       → /admin/settings
└── Fuß:     Signed in as admin · Sign out · Back to knowledge base

Footer (öffentlich): "kb · local knowledge base" + technischer Hinweis
Footer (admin):      "kb · admin console" + "Local session authentication, CSRF protected."
```

Unterhalb von ca. 900 px wird die Hauptnavigation zu einem Burger-Menü (`Toggle navigation`).
Unterhalb von ca. 543 px ist dieser Burger **nicht mehr erreichbar** (siehe SCREEN-20).

---

## 3. Erkannte Masken und Dialoge

| ID | Maske | URL | Erreichbarkeit |
|---|---|---|---|
| SCREEN-01 | Dashboard | `/` | öffentlich |
| SCREEN-02 | Suche (leer, Treffer, Fehler) | `/search?q=…` | öffentlich |
| SCREEN-03 | Dokument-Leser | `/document/{id}` | öffentlich, aus Suche/Liste |
| SCREEN-04 | PDF-Viewer (seitenweise) | `/document/{id}/pdf/view?page=N` | aus Treffer/Dokument |
| SCREEN-05 | Dokumentliste | `/documents` | öffentlich |
| SCREEN-06 | Status / Diagnose | `/status` | öffentlich |
| SCREEN-07 | Admin-Anmeldung | `/admin/login` | öffentlich (Restricted Area) |
| SCREEN-08 | Admin-Übersicht + "Start a job" | `/admin` | nur eingeloggt |
| SCREEN-09 | Admin-Jobs + Job-Detail | `/admin/jobs`, `/admin/jobs/{uuid}` | nur eingeloggt |
| SCREEN-10 | Admin-Quellen + Quellen-Editor | `/admin/sources`, `/admin/sources/{id}`, `/admin/sources/new` | nur eingeloggt |
| SCREEN-11 | Admin-Dokumente | `/admin/documents` | nur eingeloggt |
| SCREEN-12 | Admin-Backups | `/admin/backups` | nur eingeloggt |
| SCREEN-13 | Admin-Import | `/admin/import` | nur eingeloggt |
| SCREEN-14 | Evaluation Lab | `/admin/evals` | nur eingeloggt |
| SCREEN-15 | Ranking-Profile | `/admin/ranking` | nur eingeloggt |
| SCREEN-16 | Ranking-Optimizer | `/admin/optimizer` | nur eingeloggt |
| SCREEN-17 | Admin-Settings | `/admin/settings` | nur eingeloggt |
| SCREEN-18 | Quelltext-Viewer | `/document/{id}/source` | öffentlich |
| SCREEN-19 | Fehler- und Systemseiten | z. B. `/does-not-exist`, `/admin` (deaktiviert), `/document/999999` | teilweise |
| SCREEN-20 | App-Shell (Navigation, Theme, Tastatur, Responsive) | global | – |

**Nicht als eigene Maske, aber untersucht:** Inline-Zustände "Searching the index…",
"Search failed", "No reliable answer found", "Nothing loaded", "No active documents",
"Sign-in failed", "No evaluation runs yet".

---

## 4. Erreichbare Workflows

1. **Frage → Treffer → Beleg**: Suche stellen → Answerability-Banner → Trefferliste mit
   Sektion/Pfad/Zeilen/Seite → "Open cited passage" (Deep-Link auf Chunk) → "Copy citation".
2. **Frage → Original**: Treffer → "Open PDF page N" (neuer Tab) oder "Open source at line N".
3. **Stöbern**: Documents → Filter (Produkt/Sprache/Quelle) → Seite → Dokument → Outline →
   ggf. PDF-Viewer → Seite springen.
4. **Administration**: Login → Job starten → Fortschritt/Details → Quelle anlegen/bearbeiten →
   Backup erstellen/prüfen → Import hochladen → Evaluation starten → Ranking/Optimizer pflegen.
5. **Diagnose**: Dashboard → System diagnostics → Statusseite → Detail-Kennzahlen.

---

## 5. Nicht erreichbare bzw. nicht ausgeführte Bereiche

| Bereich | Grund |
|---|---|
| Admin-Konsole bei Standardkonfiguration | nicht aktiviert (`KB_ADMIN_ENABLED` nicht gesetzt); die Seite meldet das nur als Umgebungsvariable. |
| Ingest / Rebuild / Backup / Restore / Eval / Optimizer **ausführen** | bewusst nicht ausgeführt (verändert Produktdaten bzw. ist langlaufend). Nur Formulare und Zustände inspiziert. |
| Quelle speichern/löschen/deaktivieren | mutierend – nicht ausgeführt. Pflichtfelder und Validierung nur inspiziert. |
| "Verify" bei Backups | mutierend/langlaufend – nicht ausgeführt. |
| Restore | laut UI nur CLI/Container – im Browser nicht vorhanden. |
| MCP-Schnittstelle | keine Browser-Oberfläche; nicht Teil dieses UI-Audits. |
| Clipboard-Inhalt nach "Copy citation" | Browser verweigert Lesezugriff; nur die sichtbare Zustandsänderung ("Copied") geprüft. |
| Fehlerzustand "Embedding nicht verfügbar" | nicht herbeiführbar ohne Eingriff in die Installation. |
| Sehr große Uploads (> 4 GiB) | nicht getestet. |

---

## 6. Testumgebung und Vorgehen

- **Viewports:** 1280×900 (Desktop), 768×1024 (Tablet), 414×812 und 375×812 (Telefon).
- **Themes:** System/Light und Dark, inkl. Kontraststichproben und Tastaturfokus.
- **Sprache:** Deutsch und Englisch als Suchsprache, deutsche Browser-Locale.
- **Zustände:** leere Suche, Treffer, Off-Corpus-Frage, deutsche Frage, Operator-Fehler,
  ungültige Seitennummer, unbekanntes Dokument, unbekannte Route, ausgeloggte Admin-Session.
- **Screenshots:** `audit/shots/*.png` (Belege zu jeder Feststellung).

**Wichtiger Hinweis zur Reproduzierbarkeit:** Für SCREEN-07 bis SCREEN-17 wurde die Instanz
einmalig mit `KB_ADMIN_ENABLED=true` und einem Wegwerf-Passwort neu gestartet (gleiches
`KB_HOME=./data`, keine Datenänderung). Öffentliche Masken wurden in beiden Konfigurationen
geprüft; die Befunde unterscheiden sich nur dort, wo ausdrücklich vermerkt.

---

## 7. Offene Fragen (zu Beginn)

1. Ist die Admin-Konsole für Endanwender gedacht oder ausschließlich für Betreiber? Die
   öffentliche Oberfläche verweist mehrfach auf sie, ohne sie zu verlinken.
2. Sollen PDF-Dokumente im Leser navigierbar sein (nur ein Outline-Eintrag bei 1.163 Seiten)?
3. Ist die Antwortbarkeits-Anzeige eine Empfehlung oder eine harte Aussage? Sie widerspricht
   in mindestens zwei Fällen den sichtbaren Top-Treffern.
4. Gibt es eine Zielgruppe ohne Admin-Rechte, die trotzdem den Korpusumfang verstehen muss?
5. Ist mobiler Einsatz vorgesehen? Das Layout bricht unter 543 px.

---

## 8. Geplante Reihenfolge der Untersuchung

1. Shell und Navigation (SCREEN-20) – Verhalten in allen Viewports.
2. Öffentliche Kernwege: Dashboard → Suche → Dokument → PDF → Liste → Status.
3. Admin: Login → Übersicht → Jobs → Quellen → Dokumente → Backups → Import → Qualität → System.
4. Fehler- und Sonderzustände.
5. Übergreifende Workflow-Analyse, State-of-the-Art-Benchmark, Roadmap, Management Summary.

Die Reihenfolge wurde eingehalten; die Shell-Analyse wurde zuletzt dokumentiert, weil sie
 erst durch die Messungen in allen Viewports belastbar war.

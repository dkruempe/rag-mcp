# Phase 3 – Workflow-übergreifende Analyse

Ziel dieser Phase ist, Probleme sichtbar zu machen, die erst durch die Kombination mehrerer
Masken entstehen. Alle Aussagen beruhen auf den in Phase 2 dokumentierten Beobachtungen.

---

## 1. Die drei Nutzerreisen im Überblick

### A. Frage beantworten (Kernreise)
```
Dashboard ──CTA──▶ Suche ──Treffer──▶ Dokument-Leser ──▶ PDF-Viewer (neuer Tab)
   ▲                 │                    │
   └──── Nav ◀───────┘                    └──▶ "All documents" ──▶ Dokumentliste
```
**Reibungspunkte:**
- Zurück aus dem Dokument landet man in der Suche – aber **ohne Scrollposition** (SCREEN-02,
  4.9). Bei 10–20 langen Treffern ist die Stelle verloren.
- Der Dokument-Leser bietet **keinen Rückweg zur Trefferliste** (SCREEN-03, 4.4).
- Aus dem PDF-Viewer führt "Back to document" nur zur **letzten Sektion**, nicht zum Chunk
  (SCREEN-04, 4.).
- Der PDF-Treffer öffnet einen **neuen Tab**, der Dokumenttreffer denselben Tab – zwei
  unterschiedliche Navigationsmodelle für dieselbe Reise.

### B. Dokument finden (Stöberreise)
```
Dashboard ──▶ Dokumentliste ──Filter──▶ 241 Seiten ──▶ Dokument
                    │
                    └── keine Titelsuche, keine Sortierung
```
**Reibungspunkte:**
- Wer ein Dokument sucht (nicht eine Passage), hat **keine Suche** – die globale Suche liefert
  Passagen, keine Dokumenttitel (SCREEN-05, 4.).
- 0-Chunk-Dokumente sind nicht markiert und enden im Leerzustand (SCREEN-03, SCREEN-05).
- Der Admin-Bereich hat die fehlende Suche – die öffentliche Liste nicht (SCREEN-11).

### C. Betrieb (Admin-Reise)
```
Login ──▶ Operations ──▶ Job starten ──▶ Jobs ──▶ Detail
              │
              ├── Sources ──▶ Editor ──▶ Test/Ingest
              ├── Backups ──▶ Verify
              ├── Evaluation Lab ──▶ Coverage ──▶ Run
              ├── Ranking ──▶ Edit ──▶ (Messen im Evaluation Lab)
              └── Optimizer ──▶ Run ──▶ (Ergebnis?)
```
**Reibungspunkte:**
- **Zwei Job-Begriffe:** Dashboard "Recent ingestion runs" (IDs 7605, 7505 …) und Admin "Jobs"
  (UUIDs, nur OPTIMIZE). Kein gemeinsamer Ort, keine Erklärung (SCREEN-01, SCREEN-09).
- **Kein Rückkanal** vom Ranking ins Evaluation Lab (nur umgekehrt über "Ranking settings").
- **Kein Anwenden-Schritt** im Optimizer sichtbar; "Nothing is applied without confirmation"
  wird versprochen, der Bestätigungsdialog ist nicht auffindbar (SCREEN-16).
- **Import** verweist nicht auf Backups, **Backups** nicht auf Import (SCREEN-12, SCREEN-13).

---

## 2. Medienbrüche und Zustandsverluste

| Übergang | Beobachtung | Wirkung |
|---|---|---|
| Suche → Dokument | Scrollposition der Trefferliste geht verloren (Zurück) | Nutzer muss Treffer wiederfinden |
| Suche → PDF (neuer Tab) | Neuer Tab, kein gemeinsamer Verlauf | Zwei Fenster, zwei Kontexte |
| Dokument → PDF → Dokument | "Back to document" öffnet Sektion, nicht Chunk | Beleg muss erneut gesucht werden |
| Dokument → Quelltext → Dokument | "Back to document" ohne Zeilenbezug | Orientierungsverlust |
| Suche (Apply-Button) → Dokumentliste (sofort) | Zwei Filtermodelle | Lernaufwand, Fehlerquellen |
| Dashboard → Administration | Verweise ohne Link, wenn Admin deaktiviert | Sackgasse |
| Admin → öffentliche Suche | "Back to knowledge base" führt auf das Dashboard, nicht zur Suche | Umweg |
| Login → Deep-Link | `next` fehlt bei direkter Admin-URL | Ziel verloren |

---

## 3. Informationsarchitektur und Gruppierung

**Gut gruppiert:**
- Admin-Sidebar nach Aufgabe (Operate/Data/Quality/System) statt nach Technik.
- Suchseite: Frage → Urteil → Transparenz → Belege (Entscheidungsreihenfolge).
- Dokumentseite: Kopf → Outline → Inhalt (Orientierung vor Detail).

**Schlecht gruppiert / redundant:**
- **Kennzahlen dreifach:** Dashboard, Status und Admin-Übersicht zeigen dieselben Werte in
  leicht unterschiedlicher Form ("Embedding enabled" vs. "available", "Documents 6.243" vs.
  "6.025 entries").
- **Qualitätskennzahlen** (Answerable Rate, Zero-Hit-Rate, p50/p95) erscheinen nur auf dem
  Dashboard, obwohl sie ins Evaluation Lab gehören.
- **Job-Historie** ist auf zwei Orte verteilt (Dashboard-Tabelle, Admin-Jobs).
- **Ranking-Parameter** stehen in "Settings" (read-only) und "Ranking" (editierbar) – ohne
  Querverweis.
- **Quellen** erscheinen in drei Rollen: Dashboard-Tabelle, Admin-Sources, Dokumentliste-Filter.

**Fehlende Gruppierung:**
- Der öffentliche Bereich hat **keine Korpusübersicht** (welche Produkte, wie viele Dokumente,
  welche Aktualität). Diese Information existiert nur im Admin (Evaluation Lab "Coverage",
  Dashboard "Sources").
- Es gibt **keine Hilfe/About-Seite** – weder "Was ist das?", "Wie zitiere ich?", "Welche
  Sprachen?" noch ein Glossar für BM25/RRF/Chunk.

---

## 4. Konsistenz der Interaktionsmuster

| Muster | Suche | Dokumentliste | Admin | Bewertung |
|---|---|---|---|---|
| Filter anwenden | Button "Apply filters" | sofort bei Änderung | "Apply" (Admin-Dokumente) | **inkonsistent** |
| Filter zurücksetzen | Link "Reset filters" | Link "Clear filters" | – | Benennung inkonsistent |
| Primäraktion | Button "Search" | – | Button "Start job" | konsistent |
| Detail öffnen | Link "Open document" (Sekundärbutton) | Titel-Link | "Details" | drei Muster |
| Kopieren | "Copy citation" → "Copied" | – | – | nur ein Ort |
| Fehleranzeige | Block mit Retry | Leerzustand (teils falsch) | Fehlertext im Job | **inkonsistent** |
| Leerzustand | Hinweisbox | "No active documents" | "No evaluation runs yet" | überwiegend gut |
| Statusbadge | – | ACTIVE | COMPLETED/FAILED/VALID | konsistent gestaltet |

---

## 5. Wo der Anwender den Überblick verliert

1. **Nach der Suche:** Die Seite ist sehr lang; es gibt keine Sprungmarken, kein "Zurück nach
   oben", keine Trefferzahl-Steuerung außer dem Zahlenfeld.
2. **Im Dokument:** Bei PDFs fehlt jede Struktur (ein Outline-Eintrag, 434 Abbildungen).
3. **Im Admin:** Zwei Job-Begriffe und zwei Historie-Orte; keine Filter.
4. **Beim Zitieren:** Das Format `[102:L50748-L50758]` ist intern eindeutig, aber für eine
   Hausarbeit oder ein Ticket ohne Titel/URL nicht verwendbar.
5. **Bei Fehlern:** Drei verschiedene Fehlerniveaus (JSON, ENV-Hinweis, gestaltete Seite).

---

## 6. Prozesse, die zusammengefasst werden könnten

| Heute | Besser |
|---|---|
| Suche und Dokumentliste getrennt, beide mit Filtern | Eine Suche mit Umschalter "Passagen / Dokumente" |
| Dashboard, Status und Admin-Übersicht mit denselben Kennzahlen | Eine Kennzahlenquelle, kontextuelle Auszüge |
| Ranking (editieren) und Evaluation Lab (messen) | Zeile "Messen" direkt in der Ranking-Tabelle |
| Backups und Import getrennt | Ein Bereich "Sicherung" mit Erstellen/Prüfen/Importieren |
| Job-Liste (Admin) und Ingest-Runs (Dashboard) | Eine Job-Liste mit Typ-Filter |
| Quellen auf Dashboard und in Admin | Öffentlich: "Was ist enthalten?"; Admin: "Verwalten" |

---

## 7. Nicht ausreichend erklärte Workflows

- **Zitieren:** Das Format wird im Dokument-Leser erklärt ("Citation links use [doc:lines]"),
  aber nicht, wie man es außerhalb der App verwendet.
- **Deutsch suchen:** Der Hinweis "English questions rank best" steht im Seitentext, nicht am
  Suchfeld; die Auswirkung (Absage trotz Treffer) bleibt unerklärt.
- **Full rescan:** Erklärt, aber an zwei Orten und ohne Kosten-/Zeitangabe.
- **Evaluation/Optimizer:** Metriken, Splits, Policies und Gates werden nirgends definiert.
- **Antwortbarkeit:** Der Unterschied zwischen Konfidenz, Kandidaten und Trefferzahl ist nicht
  erklärt – und führt zu den Widersprüchen aus SCREEN-02.

---

## 8. Zusammenfassende Bewertung der Workflow-Qualität

| Kriterium | Bewertung |
|---|---|
| Klarheit der Kernreise (Frage → Beleg) | 8/10 – kurz, logisch, schnell |
| Kontinuität zwischen den Masken | 5/10 – Zustands- und Kontextverluste an jedem Übergang |
| Konsistenz der Interaktionsmuster | 6/10 – mehrere Filter-/Detail-/Fehlermodelle |
| Auffindbarkeit von Funktionen | 6/10 – Suche gut, Dokumente/Admin-Betrieb schwach |
| Erklärungsgrad | 5/10 – viel Fachsprache, kaum Glossar/Hilfe |
| Skalierbarkeit der Workflows | 5/10 – 6.000 Dokumente, 241 Seiten, 37 Eval-Sets ohne Suche/Filter |

**Kernbefund:** Die Anwendung ist auf **eine** Reise optimiert – Frage stellen, Passage lesen,
Zitat kopieren. Sobald der Nutzer diese Reise verlässt (Dokument suchen, ganze Handbücher
erschließen, Betrieb nachvollziehen), verliert er Orientierung, weil Zustand, Kontext und
einheitliche Muster fehlen.

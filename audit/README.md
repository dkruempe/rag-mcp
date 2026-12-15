# RAG-MCP – Unabhängiges UX-, Usability- & QA-Audit

**Gegenstand:** RAG-MCP (`kb`), lokale Knowledge-Base-Anwendung
**Datum:** 2026-12-13
**Methodik:** Black-Box-Audit über den Browser (Desktop 1280 px, Tablet 768 px, Telefon 375/414 px,
Light/Dark, Tastatur, Deutsch/Englisch). Kein Quellcode gelesen, keine Daten verändert.
**Umfang:** 20 Masken, 45 priorisierte Maßnahmen, 62 Screenshot-Belege.

---

## 1. Die Anwendung aus Anwendersicht

RAG-MCP ist eine lokale Wissensdatenbank mit einem schlanken Lesebereich und einer optionalen
Admin-Konsole. Man stellt eine Frage, bekommt – bevor überhaupt Treffer erscheinen – ein Urteil,
ob die Wissensbasis die Frage beantworten kann, liest danach belegte Passagen mit Sektion, Zeile
und Seite und kann das Zitat in einem Klick kopieren. Wer ein ganzes Handbuch braucht, wechselt in
den Dokument-Leser oder in einen seitenweisen PDF-Viewer, der bewusst verhindert, dass riesige
PDFs den Browser blockieren.

Das ist ein klar erkennbares Produkt mit einer klaren Kernreise. Die visuelle Sprache ist ruhig,
konsistent und in Light wie Dark gleichwertig. Die Belegtransparenz ist besser als in vielen
kommerziellen Enterprise-Suchen.

Die Bruchstellen beginnen, sobald man diese Kernreise verlässt: auf dem Telefon (keine
Navigation), beim Stöbern (6.025 Dokumente ohne Titelsuche), beim Erschließen großer PDFs (ein
Outline-Eintrag für 1.163 Seiten), beim Zitieren außerhalb der App, beim Betrieb (zwei
Job-Begriffe, keine Filter) – und bei der zentralen Vertrauensaussage, die in mindestens zwei
getesteten Fällen dem sichtbaren Ergebnis widerspricht.

---

## 2. Gesamtbewertung

| Dimension | Note | Kurzbegründung |
|---|---:|---|
| Funktionalität | 6,7 | Kernreise zuverlässig; Antwortbarkeit, Filterzustand und Fehlerfälle nicht. |
| Verständlichkeit | 6,5 | Klarer Aufbau, aber viel Fachjargon ohne Glossar. |
| Usability | 6,2 | Desktop gut, Telefon unbenutzbar, Listen ohne Suche/Filter. |
| Visuelles Design | 8,1 | Konsistent, ruhig, hochwertige Typografie in beiden Themes. |
| Fehlerbehandlung | 5,4 | Gute Einzelfälle, aber JSON-404, Sackgasse Admin, Log-Verweise. |
| **Gesamt** | **6,6 / 10** | Überdurchschnittliches Fundament mit einem gravierenden Responsive-Bruch und einer unzuverlässigen Kernaussage. |

*Die Gesamtnote ist der ungewichtete Mittelwert der 20 Maskenbewertungen (Spanne 4,2–8,2).*

---

## 3. Die fünf größten Stärken

1. **Belegtransparenz und Zitierbarkeit.** Jeder Treffer nennt Sektion, Zeilenbereich, Seite und
   Chunk-Art; `[268:L53-L69]` ist in einem Klick kopierbar, der Deep-Link hebt den Chunk sichtbar
   hervor (`screens/SCREEN-02-suche.md`, `screens/SCREEN-03-dokument-leser.md`).
2. **Antwortbarkeit vor den Treffern.** Ein Urteil mit Begründung, bevor der Nutzer liest – ein
   Muster, das viele RAG-Produkte nicht haben (`screens/SCREEN-02-suche.md`).
3. **Seitenweiser PDF-Viewer.** Löst das reale Problem riesiger Handbücher: 1.163 Seiten, jede
   Seite einzeln, mit Modus- und Größenwahl und funktionierender Validierung
   (`screens/SCREEN-04-pdf-viewer.md`).
4. **Visuelle Konsistenz und Zugänglichkeitsbasis.** Tokens, Karten, Badges, Fokusringe,
   Skip-Link, Alt-Texte, Sprachauszeichnung, Dark/Light-Parität (`screens/SCREEN-20-app-shell.md`).
5. **Betreibertransparenz.** Statusfrische ("Stats 35 s old" mit Tooltip), Job-Details,
   Backup-Zustand, Konfigurationsanzeige ohne Secret-Risiko
   (`screens/SCREEN-06-status.md`, `screens/SCREEN-09-admin-jobs.md`).

---

## 4. Die zehn wichtigsten Schwächen

1. **Keine Navigation auf Telefonen.** Bei 375/414 px ist die Seite 543–1.102 px breit; Burger
   und Theme liegen außerhalb des Viewports (`screens/SCREEN-20-app-shell.md`, UX-01).
2. **Widersprüchliche Answerability.** "No reliable answer" + "Confidence 100 %"; deutsche Frage
   mit korrektem Top-Treffer wird als unbeantwortbar markiert (`screens/SCREEN-02-suche.md`,
   UX-02).
3. **Unbekannte Route liefert rohes JSON.** Keine Gestaltung, keine Navigation, kein Titel
   (`screens/SCREEN-19-fehler-und-systemseiten.md`, UX-03).
4. **Deaktivierte Administration als Sackgasse.** Nur eine ENV-Anweisung, kein Rückweg
   (`screens/SCREEN-19-fehler-und-systemseiten.md`, UX-04).
5. **Dokumentliste ohne Suche.** 6.025 Dokumente, 241 Seiten, nur Previous/Next
   (`screens/SCREEN-05-dokumentliste.md`, UX-09).
6. **PDFs im Leser nicht erschließbar.** Ein Outline-Eintrag für 1.163 Seiten; 434 Abbildungen
   erzeugen eine 35.571 px lange Seite (`screens/SCREEN-03-dokument-leser.md`, UX-11/UX-12).
7. **Filterzustand aus URL defekt.** Produktfilter wird angewendet, aber nicht angezeigt; ein
   Klick auf "Apply filters" verwirft ihn (`screens/SCREEN-02-suche.md`, UX-05).
8. **Keine Treffer-Pagination.** 8 von 22 Treffern, kein Nachladen (UX-06).
9. **Fehlende Live-Regionen.** Ladezustand, Ergebnis und "Copied" werden Screenreadern nicht
   angekündigt (`screens/SCREEN-20-app-shell.md`, UX-13).
10. **Betrieb ohne gemeinsame Job-Historie.** Dashboard zeigt Ingest-Runs mit Nummern, Admin nur
    OPTIMIZE-Jobs mit UUIDs (`screens/SCREEN-09-admin-jobs.md`, UX-14).

---

## 5. Die größten ungenutzten Potenziale

1. **Antwort-Ebene über den Passagen.** Die Belegdaten sind vorhanden; eine synthetisierte
   Antwort mit Zitaten, Streaming und Folgefragen fehlt vollständig (UX-41).
2. **Öffentlicher Korpuskatalog.** Welche Produkte, wie viele Dokumente, wie aktuell? Diese
   Information existiert nur im Admin (UX-42).
3. **Eingabeunterstützung.** Keine Vorschläge, kein Autocomplete, keine Suchhistorie – bei
   97.313 Chunks (Abschnitt 6 in `02_state_of_the_art.md`).
4. **Zitat-Export.** `[102:L…]` ist intern eindeutig, aber außerhalb der App nicht verwendbar.
5. **Feedback-Rückkanal.** Kein „hilfreich/veraltet" pro Treffer, obwohl die Infrastruktur dafür
   vorhanden wirkt.

---

## 6. Die wichtigsten UX-Verbesserungen

| Rang | Maßnahme | ID |
|---|---|---|
| 1 | Mobile Shell reparieren (Reflow, Burger, Tabellen) | UX-01 |
| 2 | Answerability mit dem Trefferbild in Einklang bringen | UX-02 |
| 3 | Gestaltete 404-/Systemseiten | UX-03, UX-04 |
| 4 | Titelsuche und Sortierung in der Dokumentliste | UX-09 |
| 5 | Filterzustand aus der URL korrekt übernehmen | UX-05 |
| 6 | Treffer nachladen (Pagination) | UX-06 |
| 7 | PDF-Struktur im Leser zugänglich machen | UX-11 |
| 8 | Live-Region für Statusmeldungen | UX-13 |
| 9 | Schwache Treffer visuell trennen | UX-16 |
| 10 | Einheitliche Job-Historie im Admin | UX-14 |

---

## 7. Die kritischsten Workflow-Probleme

1. **Zustandsverlust an jedem Übergang:** Suche → Dokument → zurück (Scrollposition weg),
   PDF → Dokument (Chunk weg), Dokument → Quelltext → zurück (Zeile weg).
   Siehe `01_workflow_analysis.md`, Abschnitt 2.
2. **Zwei parallele Bedienmodelle für Filter** (sofort vs. "Apply") und **zwei Job-Begriffe**
   (Ingest-Runs vs. Admin-Jobs) – derselbe Nutzer muss zwei Logiken lernen.
3. **Sackgassen:** Deaktivierter Admin, falscher Leerzustand der Dokumentliste, JSON-404.
4. **Fehlende Rückwege:** Der Dokument-Leser bietet keinen Weg zurück zur Trefferliste; das
   Login verliert das Deep-Link-Ziel.
5. **Skalierung:** 6.025 Dokumente, 241 Seiten, 37 Eval-Sets und 22 Quellen ohne Suche, Filter
   oder Sortierung an den entscheidenden Stellen.

---

## 8. Priorisierte Handlungsempfehlungen

| Welle | Inhalt | Wirkung |
|---|---|---|
| **1 – P0** | UX-01 (Responsive Shell), UX-02 (Answerability) | Grundbenutzbarkeit + Vertrauen |
| **2 – P1 Quick Wins** | UX-29, UX-19, UX-18, UX-20, UX-21, UX-13, UX-03, UX-04, UX-08, UX-10 | Sichtbare Fehler und Sackgassen beseitigen |
| **3 – P1 Kern** | UX-05, UX-06, UX-09, UX-11, UX-14, UX-15, UX-16, UX-25, UX-33, UX-35, UX-42 | Auffindbarkeit, Vollständigkeit, Sicherheit |
| **4 – P2** | UX-22–UX-24, UX-26–UX-28, UX-30–UX-32, UX-34, UX-36, UX-37, UX-40, UX-43–UX-45 | Feinschliff und Konsistenz |
| **5 – Innovation** | UX-41 (Antwort-Ebene), Vorschläge, Feedback, Zitat-Export | Produktkern stärken |

Details, Aufwände und Erfolgskriterien: `03_optimization_roadmap.md`.

---

## 9. Dokumentenindex

### Einzelanalysen
| Datei | Maske | Note |
|---|---|---:|
| [SCREEN-01-dashboard.md](screens/SCREEN-01-dashboard.md) | Dashboard | 7,6 |
| [SCREEN-02-suche.md](screens/SCREEN-02-suche.md) | Suche | 6,8 |
| [SCREEN-03-dokument-leser.md](screens/SCREEN-03-dokument-leser.md) | Dokument-Leser | 5,9 |
| [SCREEN-04-pdf-viewer.md](screens/SCREEN-04-pdf-viewer.md) | PDF-Viewer | 8,0 |
| [SCREEN-05-dokumentliste.md](screens/SCREEN-05-dokumentliste.md) | Dokumentliste | 5,8 |
| [SCREEN-06-status.md](screens/SCREEN-06-status.md) | Status / Diagnose | 6,6 |
| [SCREEN-07-admin-anmeldung.md](screens/SCREEN-07-admin-anmeldung.md) | Admin-Anmeldung | 8,2 |
| [SCREEN-08-admin-uebersicht.md](screens/SCREEN-08-admin-uebersicht.md) | Admin-Übersicht | 6,8 |
| [SCREEN-09-admin-jobs.md](screens/SCREEN-09-admin-jobs.md) | Admin-Jobs | 6,2 |
| [SCREEN-10-admin-quellen.md](screens/SCREEN-10-admin-quellen.md) | Admin-Quellen | 6,6 |
| [SCREEN-11-admin-dokumente.md](screens/SCREEN-11-admin-dokumente.md) | Admin-Dokumente | 6,5 |
| [SCREEN-12-admin-backups.md](screens/SCREEN-12-admin-backups.md) | Admin-Backups | 7,4 |
| [SCREEN-13-admin-import.md](screens/SCREEN-13-admin-import.md) | Admin-Import | 5,7 |
| [SCREEN-14-admin-evaluation.md](screens/SCREEN-14-admin-evaluation.md) | Evaluation Lab | 5,8 |
| [SCREEN-15-admin-ranking.md](screens/SCREEN-15-admin-ranking.md) | Ranking | 7,4 |
| [SCREEN-16-admin-optimizer.md](screens/SCREEN-16-admin-optimizer.md) | Optimizer | 6,0 |
| [SCREEN-17-admin-settings.md](screens/SCREEN-17-admin-settings.md) | Settings | 7,2 |
| [SCREEN-18-quelltext-viewer.md](screens/SCREEN-18-quelltext-viewer.md) | Quelltext-Viewer | 7,8 |
| [SCREEN-19-fehler-und-systemseiten.md](screens/SCREEN-19-fehler-und-systemseiten.md) | Fehlerseiten | 4,2 |
| [SCREEN-20-app-shell.md](screens/SCREEN-20-app-shell.md) | App-Shell | 6,4 |

### Übergreifende Analysen
- [00_overview.md](00_overview.md) – Bestandsaufnahme, Navigation, Maskeninventar
- [01_workflow_analysis.md](01_workflow_analysis.md) – Workflows, Medienbrüche, Konsistenz
- [02_state_of_the_art.md](02_state_of_the_art.md) – NN/g, Material, HIG, WCAG 2.2, AI/RAG-Muster
- [03_optimization_roadmap.md](03_optimization_roadmap.md) – 45 Maßnahmen, Priorisierung, Wellen
- [shots/](shots/) – 62 Screenshot-Belege

---

## 10. Transparenz: Grenzen des Audits

- **Kein Quellcode, keine Logs, keine Datenbank** – bewertet wurde ausschließlich die
  Browser-Oberfläche.
- **Keine mutierenden Aktionen ausgeführt:** kein Ingest, kein Rebuild, kein Backup/Verify/
  Restore, kein Eval-, Optimizer- oder Job-Start, kein Speichern/Löschen/Deaktivieren von Quellen
  oder Dokumenten, kein Import.
- **Nicht abschließend bewertbar:** Verhalten bei fehlendem Embedding-Modell, bei
  Sitzungsablauf, bei sehr großen Uploads, bei 200 % Zoom, bei defekten PDF-Seiten, bei
  gleichzeitig laufenden Jobs; Clipboard-Inhalt (Browser verweigert Lesezugriff).
- **Eine Konfigurationsänderung** war für die Admin-Masken nötig (Administration aktiviert,
  Wegwerf-Passwort). Öffentliche Masken wurden in beiden Konfigurationen geprüft; die
  Unterschiede sind in den Einzelanalysen benannt.
- **Reproduzierbarkeit:** Jede Feststellung ist mit Ablauf und Screenshot belegt; Messwerte
  (Dokumentbreiten, Kontraste, Zeilenzahlen) wurden im Browser erhoben.

---

## 11. Fazit

RAG-MCP ist ein ernsthaftes, sorgfältig gestaltetes Retrieval-Werkzeug mit einer
überdurchschnittlichen Beleg- und Betreibertransparenz. Es verliert seine Qualität nicht durch
schlechtes Design, sondern durch **fehlende Robustheit an den Rändern**: auf kleinen Bildschirmen,
in Fehlerfällen, bei großen Beständen und an den Übergängen zwischen Masken. Zwei Korrekturen –
die responsive Shell und die Konsistenz der Antwortbarkeits-Aussage – würden die wahrgenommene
Qualität stärker heben als jede kosmetische Überarbeitung.

---

## Anhang – Belege (Auswahl)

**Telefon 375 px: Inhalt abgeschnitten, Navigation nicht erreichbar**
![375 px Dashboard](shots/22-mobile-dashboard.png)

**Antwortbarkeit widerspricht der Trefferlage ("No reliable answer" + "Confidence 100 %")**
![Answerability-Widerspruch](shots/34-answerability-contradiction.png)

**Unbekannte Route liefert rohes JSON ohne App-Rahmen**
![404 als JSON](shots/18-404.png)

**Dokumentleser: ein Outline-Eintrag für ein 1.163-Seiten-PDF**
![Dokumentleser](shots/09-document-102.png)

**Dokumentliste: 1.102 px Breite bei 375 px Viewport**
![Dokumentliste mobil](shots/24-mobile-documents.png)

**Admin-Jobs: nur ein Job-Typ, UUIDs als Identität**
![Admin-Jobs](shots/41-admin-jobs.png)

Weitere 56 Belege liegen in [`shots/`](shots/).

---

## 12. Remediation, Verifikation und Neubewertung (2026-12-13)

Dieser Abschnitt ergänzt das ursprüngliche Audit. Die ursprünglichen Befunde und Noten bleiben
unverändert dokumentiert; hier stehen Umsetzung, Nachweise und die neue Bewertung.

### 12.1 Ausgangslage und Vorgehen

- Branch `feat/gui-ux-overhaul`, Basis `1f964a5`, keine Commits/Pushes, keine Änderung des Korpus.
- Alle 45 Roadmap-Maßnahmen wurden einzeln entschieden (implementiert, teilweise, zurückgestellt,
  nicht sinnvoll) – siehe [`implementation/01_remediation_plan.md`](implementation/01_remediation_plan.md).
- Technische Ursachen, Risiken und Testlücken: [`implementation/00_technical_assessment.md`](implementation/00_technical_assessment.md).
- Umsetzung: [`implementation/03_implementation_report.md`](implementation/03_implementation_report.md).
- Tests: [`implementation/04_test_report.md`](implementation/04_test_report.md).
- Mutierende Funktionen: [`implementation/02_extended_verification.md`](implementation/02_extended_verification.md).
- Offene Punkte: [`implementation/05_remaining_issues.md`](implementation/05_remaining_issues.md).

### 12.2 Behobene P0-Probleme

| Befund | Ergebnis | Nachweis |
|---|---|---|
| **P0-01 Responsive Design** | 22 Masken × 8 Viewports = 176 Messungen, **0 horizontale Überläufe**; Burger und Theme auf allen Breiten im Viewport; Tabellen scrollen/stapeln; Touch-Ziele ≥ 44 px | `responsive.spec.ts`, `admin-responsive.spec.ts`, Screenshots `implementation/shots/` |
| **P0-02 Answerability/Confidence** | SQL-Fall ist „zu allgemein“ ohne Prozentwert; deutsche DB2-Frage ist answerable mit 48 % (Schwelle 0.40); Confidence ist der Entscheidungsscore, nicht eine separate IDF-Anzeige; fünf Statuskategorien | `AnswerabilityTest`, `SearchServiceTest`, Live-Fälle A1/A2/A10, `answerability-results.json` |

### 12.3 Behobene P1-Probleme

| Befund | Ergebnis |
|---|---|
| 404 als JSON | Gestaltete 404-Seite im App-Rahmen, HTTP 404, Suche und Quick-Links |
| Admin deaktiviert | Erklärung im App-Rahmen mit drei Rückwegen, kein sinnloses Loginformular |
| URL-Produktfilter | Select wird aus URL initialisiert; Apply behält den Filter; History konsistent |
| Keine Pagination | Alle Treffer über Seiten erreichbar (First/Prev/Next/Last/Jump), inkl. Zustandserhalt |
| Große PDFs | 409 Quell-Bookmarks live, Kapitel-Sprung, Seiten-Slider, Figuren eingeklappt und in 24er-Schritten |
| Keine Titelsuche | Titel-/URI-Suche mit Live-Debounce, Sortierung, Trefferzahl und aktiv/gespeichert-Zählung |
| `[object Object]` | Rekursiver Status-Renderer, Gruppierung, Filter, lokale Zeitstempel, „–“ |
| Fehlende aria-live-Regionen | Polite-Region, Copy-/Ergebnis-/Seitenansagen, Fokus auf `main`, Toast-`aria-live` |

### 12.4 Weitere umgesetzte Verbesserungen

- Theme dreistufig (System → Dunkel → Hell → System).
- Hilfe-/Glossarseite `/help` mit Workflow, Begriffen, Zitierformat und Tastaturhinweisen.
- Schwache Treffer visuell gedämpft und erklärt; Rankingdetails eingeklappt.
- Moduslabel korrekt (Deep ≠ Hybrid), Results-Validierung, invalid_query als 400.
- Dokumentleser: Back/Back-to-search, Metadaten eingeklappt, Chunk-Auto-Scroll.
- Quelltext-Viewer: Vor-/Zurück-Fenster.
- Admin: Quellenfilter und Bestätigungsdialog, Job-Filter, Import-/Backup-Hinweise,
  Settings-Tooltips, responsive Tabellen.
- Dashboard: Lauf vs. Korpusgröße getrennt, aktive Dokumente, Quellenfilter und Alter.
- Kein `KB_HOME/logs` mehr in Nutzerfehlermeldungen.

### 12.5 Neue Bewertung

| Dimension | Alt | Neu | Begründung |
|---|---:|---:|---|
| Funktionalität | 6,7 | **8,6** | Kernreise, Filter, Pagination, Titelsuche und PDF-Navigation funktionieren; offen bleiben Antwortgenerierung, Import-Anwenden, Job-Konsolidierung. |
| Verständlichkeit | 6,5 | **7,9** | Answerability-Gründe im Klartext, Statuskategorien, Glossar/Help, technische Details eingeklappt; Ranking-/Eval-Fachsprache bleibt. |
| Usability | 6,2 | **8,5** | Telefon voll bedienbar, Suche und Dokumente auffindbar, PDF erschließbar; Vorschläge/Historie/Dokumentsuche fehlen. |
| Responsive Design | (im Audit Teil von Usability) | **9,2** | 176/176 Messungen ohne Überlauf, Navigation/Theme erreichbar, Tabellen beherrschbar. |
| Visuelles Design | 8,1 | **8,4** | Bestehende Sprache erhalten, konsistente Zustände und Details ergänzt. |
| Retrieval-Qualität | (nicht separat benotet) | **8,5** | IBM 162 Fragen: Recall@10 0,969, MRR@10 0,852; anderer Korpus als die veröffentlichte Baseline, daher kein Vergleich. |
| Answerability | (nicht separat benotet) | **8,3** | Beide Auditfälle behoben, FPR 4,7 %, TPR 93,6 % (strict); mehrdeutige Mehrprodukt-Fragen bleiben Heuristik. |
| Accessibility | (nicht separat benotet) | **8,4** | axe 0 Violations auf 6 Routen, Tastatur/Fokus/Live-Regionen; kein echter Screenreader-Test. |
| Performance | (nicht separat benotet) | **8,0** | PDF-Seiten einzeln, Figuren lazy, p95 148 ms; Reader-Seite bleibt lang, Outline kalt geparst. |
| Fehlerbehandlung | 5,4 | **8,3** | 404, Admin-Disabled, invalid_query, schwache Treffer, keine Logpfade; Import-/Sitzungsfehler nur teilweise getestet. |
| **Gesamt (dimensionsbasiert)** | **6,6** | **8,4 / 10** | Überdurchschnittliches Retrieval-Werkzeug mit belastbarer mobiler Shell und konsistenter Answerability; verbleibende Lücken sind dokumentiert. |

Die Gesamtnote ist der ungewichtete Mittelwert der zehn Dimensionen. Sie ist **kein** erneutes
Mittel der 20 Einzelmasken; die Einzelmasken wurden funktional und responsiv nachgeprüft, aber nicht
jede Maske wurde mit einer neuen Einzelnote versehen.

### 12.6 Testergebnisse (Kurzfassung)

| Prüfung | Ergebnis |
|---|---|
| Java | 1.904 Tests, 0 Fehler, 12 übersprungen |
| PMD/`mvn verify` | BUILD SUCCESS |
| Frontend | Typecheck, Lint, 10 Vitest-Tests, Vite-Build: PASS |
| Playwright | **43 Tests, 0 Fehler** |
| Responsive | 176 Messungen, 22 Masken, 0 Überläufe |
| axe | 6 Routen, 0 Violations |
| Eval | Recall@10 0,969 · MRR@10 0,852 · FPR 4,7 % · TPR 93,6 % |
| Mutierende Drills | Ingest, Backup, Verify, Restore, Rebuild, Doctor, Eval: PASS (isoliertes Home) |

### 12.7 Nicht behobene Probleme

Die vollständige Liste steht in [`implementation/05_remaining_issues.md`](implementation/05_remaining_issues.md).
Die wichtigsten:

1. Keine Antwortgenerierung (UX-41) – bewusst nicht erfunden.
2. Keine einheitliche Job-Historie; Admin-Jobs und Ingest-Runs bleiben getrennt.
3. Altbestand enthält Parser-Artefakte; ein vollständiger Rescan wurde nicht ausgeführt.
4. Mehrprodukt-/widersprüchliche Fragen (A8) werden nicht speziell als mehrdeutig behandelt.
5. Kein echter Screenreader-, Firefox-/WebKit- oder 200-%-Zoom-Test.
6. Import-Anwenden, Sitzungs-Timeout, korrupte PDFs und große Uploads sind nicht vollständig getestet.
7. Reader-Seite großer PDFs bleibt lang; Outline wird kalt geparst.
8. Kein Backup-Download, keine Admin-Dokument-Pagination/Retry, keine Eval-Set-Metadaten.

### 12.8 Belege

- [`implementation/00_technical_assessment.md`](implementation/00_technical_assessment.md)
- [`implementation/01_remediation_plan.md`](implementation/01_remediation_plan.md)
- [`implementation/02_extended_verification.md`](implementation/02_extended_verification.md)
- [`implementation/03_implementation_report.md`](implementation/03_implementation_report.md)
- [`implementation/04_test_report.md`](implementation/04_test_report.md)
- [`implementation/05_remaining_issues.md`](implementation/05_remaining_issues.md)
- [`implementation/answerability-results.json`](implementation/answerability-results.json)
- `implementation/shots/` – mobile/desktop Belege der nachgeprüften Masken

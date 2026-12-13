# Phase 4 – State-of-the-Art UX & QA Benchmark

Bewertet wird RAG-MCP gegen etablierte Maßstäbe: **Nielsen-Norman-Group-Heuristiken**,
**Material Design 3**, **Apple Human Interface Guidelines** (soweit für Web relevant),
**WCAG 2.2 AA**, Muster moderner **SaaS-Dashboards** und zeitgemäßer **AI-/RAG-Anwendungen**.
Jede Aussage ist an eine Beobachtung aus Phase 2 gebunden. Subjektive Geschmacksfragen sind
ausdrücklich als solche markiert.

---

## 1. Nielsen Norman Group – 10 Usability Heuristics

| # | Heuristik | Bewertung | Belege |
|---|---|---|---|
| 1 | **Visibility of system status** | **Gut, mit Lücke** | READY-Badges, "Stats 35 s old", "Searching the index…", Job-Fortschritt, "Page 1 of 1163". Lücke: keine Live-Region, "Copied" nur 1 s inline, kein Ladeindikator beim Filterwechsel (SCREEN-02/03/20). |
| 2 | **Match between system and real world** | **Schwach** | "chunk 994559", "BM25 #3", "vector #1", "PROSE", "candidates 98", "identifier_absent", "2000 token budget", "UUIDs". Gegenteil: "Page 1 of 1163", "Documents", "Sign in". |
| 3 | **User control and freedom** | **Mittel** | Deep-Links, "Back to document", "Reset filters". Aber: Zurück verliert Scrollposition, kein "Zurück zu den Treffern", Theme kommt nicht zu "System", kein Stop für laufende Jobs, "Disable" ohne Undo/Confirm (ungetestet). |
| 4 | **Consistency and standards** | **Mittel** | Einheitliche Tokens, Badges, Karten. Aber: drei Filter-Modelle, zwei Job-Begriffe, drei Fehlerniveaus (JSON / ENV-Hinweis / gestaltete Seite), "Reset filters" vs. "Clear filters". |
| 5 | **Error prevention** | **Schwach** | "Results 0/25" wird still ignoriert; "Disable"/"Ingest" ohne sichtbare Sicherung; unbekannte Route liefert JSON; `AND OR NOT` erzeugt 500 statt Hinweis. Einziger guter Fall: PDF-Seitennummer wird validiert. |
| 6 | **Recognition rather than recall** | **Schwach** | Keine Suchhistorie, keine Vorschläge, kein Autocomplete; 37 Eval-Sets als Dateinamen; Ranking ohne sichtbare geerbte Werte; UUIDs als Job-Identität; Quellen müssen aus 22 Zeilen erkannt werden. |
| 7 | **Flexibility and efficiency of use** | **Mittel** | Tastaturfokus, Deep-Links, Zitieren in einem Klick, "Use in launcher". Fehlen: Tastaturkürzel, echte Pagination, Massenaktionen, gespeicherte Suchen, Filter-Presets. |
| 8 | **Aesthetic and minimalist design** | **Gut** | Ruhige Flächen, klare Typografie, konsistente Karten. Ausnahmen: Trefferkarten mit 8 Metazeilen, Status-Dump mit 44 Zeilen, 434-Bilder-Galerie. |
| 9 | **Help users recognize, diagnose, recover from errors** | **Gemischt** | Login: vorbildlich. Suche: gestalteter Fehlerblock, aber Verweis auf Serverlog. 404: roher JSON. Dokument: vorbildlich. Leerzustand der Dokumentliste: falsche Diagnose. |
| 10 | **Help and documentation** | **Schwach** | Keine Hilfe-, Glossar- oder About-Seite. Nur Inline-Hinweise ("The wizard …", "English questions rank best", Zitierformat). Fachbegriffe bleiben undefiniert. |

**Ergebnis:** Von zehn Heuristiken sind zwei gut erfüllt (Status, Ästhetik), vier mittel und vier
schwach. Die Schwächen konzentrieren sich auf **Sprache** (Heuristik 2/10), **Fehlerprävention**
(5) und **Konsistenz** (4).

---

## 2. Material Design 3

| Prinzip | Beobachtung | Bewertung |
|---|---|---|
| **Color roles / Tokens** | Konsequente Primär-/Surface-/Muted-Rollen in Light und Dark; Badges semantisch (grün/rot/amber). | Erfüllt |
| **Typography scale** | Klare H1/H2/Body/Eyebrow-Skala, gute Zeilenlängen. | Erfüllt |
| **Elevation** | Karten mit dezentem Schatten/Rahmen, konsistent. | Erfüllt |
| **State layers** | Hover/Focus auf Links und Buttons sichtbar; aktive Navigation klar. | Weitgehend erfüllt |
| **Responsive breakpoints (compact/medium/expanded)** | Compact (≤ 599 dp) ist **nicht** umgesetzt: Mindestbreiten 543–1.102 px. | **Nicht erfüllt** |
| **Navigation rail/bottom bar auf Compact** | Stattdessen Sidebar über volle Breite (Admin), Burger unerreichbar (öffentlich). | **Nicht erfüllt** |
| **Snackbar/Toast für transiente Rückmeldung** | "Copied" nur als Button-Label, keine globale Meldung; Notifications-Region leer. | Teilweise |
| **Motion** | Sehr zurückhaltend; kein reduced-motion-Handling nötig, aber auch kein Feedback bei SPA-Wechsel. | Neutral |

---

## 3. Apple Human Interface Guidelines (Web-relevante Punkte)

| Prinzip | Beobachtung | Bewertung |
|---|---|---|
| **Clarity** | Klare Titel, eindeutige Aktionen, keine dekorative Ablenkung. | Erfüllt |
| **Deference** | Inhalte stehen im Vordergrund, Chrome ist ruhig. | Erfüllt |
| **Touch targets ≥ 44 pt** | Buttons/Felder wirken ausreichend groß; kleine Textlinks ("Reset filters", "Details") sind Grenzfälle. Nicht vermessen. | Unklar |
| **Safe areas / viewport** | Kein horizontales Layout auf Telefonen. | **Nicht erfüllt** |
| **Konsistente Navigation** | Auf Desktop ja, auf Telefon nicht erreichbar. | Teilweise |

---

## 4. WCAG 2.2 AA – Prüfung

| Kriterium | Status | Beleg / Anmerkung |
|---|---|---|
| 1.3.1 Info and Relationships | **Erfüllt** | Semantische Tabellen mit `caption`, `label`-umschlossene Felder, Landmarks, ein H1. |
| 1.4.3 Contrast (Minimum) | **Überwiegend erfüllt** | Fließtext ≥ 4,5:1, Badges 5,7–9,7:1 in Light/Dark. Grenzfall: Eyebrow/Meta auf getönter Fläche ~4,46:1 (Messungenauigkeit möglich). |
| 1.4.4 Resize Text | **Nicht geprüft** | Bei 200 % Zoom ist aufgrund der Mindestbreiten ein Überlauf wahrscheinlich; nicht verifiziert. |
| 1.4.10 Reflow (320 CSS px) | **Nicht erfüllt** | 543 / 604 / 1.102 / 612 px Dokumentbreite bei 375 px (SCREEN-20). |
| 1.4.11 Non-text Contrast | **Unklar** | Fokusring sichtbar; Checkbox-/Badge-Kontraste nicht einzeln gemessen. |
| 2.1.1 Keyboard | **Erfüllt (Stichproben)** | Suche, Filter, Nav, Theme, PDF-Steuerung per Tab bedienbar. |
| 2.4.1 Bypass Blocks | **Erfüllt** | Skip-Link → `#main`. |
| 2.4.3 Focus Order | **Erfüllt** | Logische Reihenfolge (Skip → Brand → Nav → Theme → Inhalt). |
| 2.4.7 Focus Visible | **Erfüllt** | 2 px Outline + 3 px Schatten. |
| 2.4.11 Focus Not Obscured | **Unklar** | Auf Telefonen liegen fokussierbare Header-Elemente außerhalb des Viewports. |
| 3.1.1 Language of Page | **Erfüllt** | `lang="en"`. |
| 3.3.1 Error Identification | **Teilweise** | Suchfehler und Loginfehler klar; "Results"-Feld ohne Fehlermeldung. |
| 3.3.3 Error Suggestion | **Teilweise** | Login ja; 404 nein; Operator-Query nein. |
| 3.3.4 Error Prevention (Daten) | **Unklar** | "Disable"/"Ingest"/"Reset" ohne sichtbare Bestätigung; nicht ausgeführt. |
| 4.1.2 Name, Role, Value | **Erfüllt** | Icon-Buttons mit `aria-label`, Burger mit `aria-expanded`/`aria-controls`, Tabellen mit Caption. |
| 4.1.3 Status Messages | **Nicht erfüllt** | Kein `aria-live`, kein `role="status"`; "Notifications"-Region ohne Live-Semantik. |

**Zusammenfassung:** Die Anwendung hat eine **überdurchschnittliche Accessibility-Basis** für ein
internes Tool (Skip-Link, Fokus, Labels, Alt-Texte, Sprachauszeichnung) und **zwei klare
Durchfälle**: Reflow (1.4.10) und Status Messages (4.1.3).

---

## 5. Moderne SaaS-Dashboard-Muster

| Muster | Vorhanden? | Bewertung |
|---|---|---|
| Zeitraum-/Kontextfilter für Kennzahlen | Nein | Kennzahlen ohne Zeitbezug ("Answerable rate 57,6 %"). |
| Drill-down von Kachel zu Detail | Teilweise | "System diagnostics" ja; Kacheln selbst nicht klickbar. |
| Skeletons statt Textzeile | Nein | "Loading the knowledge base overview…". |
| Gespeicherte Sichten/Filter | Nein | – |
| Command Palette / Tastaturkürzel | Nein | – |
| Bulk-Aktionen in Tabellen | Nein | – |
| Export (CSV/JSON) | Nein | – |
| Kontextuelle leere Zustände mit Aktion | Teilweise | Evaluation Lab gut; Dokumentliste falsch. |
| Einheitliche Toasts | Nein | Inline-Label. |
| Breadcrumbs | Nein | Nur "Back to …"-Links. |
| "Zuletzt besucht"/Favoriten | Nein | – |

---

## 6. Zeitgemäße AI-/RAG-Muster

### Was bereits State of the Art ist
1. **Antwortbarkeit vor der Trefferliste** mit Begründung – das machen viele kommerzielle
   RAG-Produkte nicht; hier ist es ein Kernfeature.
2. **Retrieval-Transparenz** (Original/Expanded Query, Rerank-Status, Fusion-Ränge).
3. **Belegbasierte Treffer** mit Sektion, Zeilen, Seite und drei konsistenten Aktionen.
4. **Deep-Link auf Chunk mit Hervorhebung** – hervorragend für Nachvollziehbarkeit.
5. **Seitenweiser PDF-Viewer** statt Riesen-PDF – pragmatisch und schnell.
6. **Quelltext-Viewer mit Zeilenlink** – ein starkes Muster für Entwicklerdokumentation.
7. **Ehrliche Fehler- und Leerzustände** an mehreren Stellen.

### Was fehlt (und in modernen RAG-Produkten Standard ist)
| Muster | Status | Warum es zählt |
|---|---|---|
| **Synthetisierte Antwort mit Zitaten** | fehlt vollständig | Der Name "RAG" verspricht Antworten; geliefert werden Passagen. |
| **Streaming-Antwort** | fehlt | Erwartetes Feedback-Muster bei LLM-Antworten. |
| **Folgefragen / Konversation** | fehlt | Reale Fragestellungen sind mehrstufig. |
| **"Nicht genug Information" mit Alternativen** | teilweise (Banner) | Aber ohne Alternativvorschläge ("Vielleicht meinen Sie …"). |
| **Query-Vorschläge / Autocomplete** | fehlt | Bei 97.313 Chunks essenziell. |
| **Feedback pro Treffer (👍/👎, "veraltet")** | fehlt | Ohne Rückkanal kein Lernen. |
| **Antwort-/Zitat-Export (Markdown, BibTeX)** | nur `[102:L…]` | Zitieren außerhalb der App unmöglich. |
| **Korpus-Katalog für Endnutzer** | fehlt | Nutzer weiß nicht, was die KB kann. |
| **Konfidenz in Klartext** | fehlt | "62 %" ist keine Handlungsanweisung. |

---

## 7. Wo die Anwendung über dem Durchschnitt liegt

1. **Vertrauens- und Belegorientierung** ist besser als in vielen kommerziellen
   Enterprise-Suchen: Jede Aussage ist auf Zeile und Seite zurückführbar.
2. **Visuelle Konsistenz und Ruhe** – kein Marketing-Lärm, keine überflüssigen Animationen.
3. **Dark/Light-Parität** und solide Typografie.
4. **Barrierefreiheits-Grundlagen** (Skip-Link, Fokus, Labels, Alt-Texte, Sprache).
5. **Betreibertransparenz**: Frische der Kennzahlen, Konfigurationsanzeige, Job-Details,
   Backup-Zustand.
6. **Kontextabhängige Aktionen** statt generischer Links.

---

## 8. Wo die Anwendung deutlich unter dem Standard liegt

1. **Responsive Verhalten** (P0): Auf Telefonen keine Navigation, Inhalte abgeschnitten.
2. **Fehlerseiten** (P1): 404 als roher JSON, deaktivierter Admin als Sackgasse.
3. **Skalierung der Listen** (P1): 6.025 Dokumente ohne Suche, 37 Eval-Sets ohne Beschreibung,
   Jobs ohne Filter.
4. **Statusansagen für assistive Technologien** (P1): keine Live-Region.
5. **Sprachniveau** (P1): Fachjargon ohne Glossar oder Umschalter.
6. **Antwortgenerierung** (P1): Der zentrale RAG-Mehrwert fehlt.
7. **Konsistenz der Interaktionsmuster** (P2): Filter, Fehler, Jobs, Benennungen.

---

## 9. Notwendige Verbesserungen vs. subjektive Präferenzen

**Notwendig (objektiv begründbar):**
- Reflow/Navigation auf Telefonen (WCAG 1.4.10, Kernfunktion).
- 404-/Fehlerseiten im App-Rahmen (Orientierung, Vertrauen).
- Live-Regionen (WCAG 4.1.3).
- Antwortbarkeit konsistent zur Trefferlage (Korrektheit der Kernaussage).
- Filterzustand aus URL (Funktionsfehler).
- Suchfeld in der Dokumentliste (Aufgabe nicht erfüllbar).
- Pagination/„mehr laden“ in der Suche (Information unerreichbar).
- Job-Historie vereinheitlichen (Informationsverlust).
- `[object Object]` beheben (Darstellungsfehler).

**Subjektiv / Geschmack (nicht als Fehler gewertet):**
- Ob das Dashboard eine Kachel weniger braucht.
- Ob "Fit/Large" durch Prozentwerte ersetzt werden sollte.
- Ob die Startseite eine Illustration oder ein Suchfeld im Hero haben sollte.
- Ob der Footer technische Hinweise enthalten soll.
- Ob das Farbschema stärkerMarkenidentität zeigen sollte.

---

## 10. Die fünf Designentscheidungen mit dem größten Mehrwert

1. **Mobile-Shell zuerst reparieren** (Breakpoints, Burger immer erreichbar, Tabellen
   scrollbar). Ohne das ist die Anwendung für einen großen Teil der Nutzung nicht existent.
2. **Antwortbarkeit und Trefferbild in Einklang bringen** – die zentrale Vertrauensaussage darf
   nicht dem sichtbaren Ergebnis widersprechen.
3. **Eine Antwort-Ebene über den Passagen** („So beantwortet die KB Ihre Frage“, mit Zitaten) –
   das ist der eigentliche RAG-Mehrwert und heute die größte Lücke.
4. **Suche und Dokumente zusammenführen** (Umschalter Passagen/Dokumente, Titelsuche,
   Sortierung) – löst die größte Auffindbarkeitslücke.
5. **Fehler- und Leerzustände vereinheitlichen** (404-Seite, Admin-deaktiviert, ungültige Seite,
   Filter ohne Treffer) – billig umzusetzen, hoher Vertrauenseffekt.

---

## 11. Fazit des Benchmarks

RAG-MCP ist **kein generisches CRUD-Tool mit Suchfeld**, sondern eine durchdachte
Retrieval-Anwendung mit ungewöhnlich hoher Belegtransparenz. Gemessen an modernen
AI-/RAG-Produkten fehlt ihr die **Antwort-Ebene**; gemessen an modernen Web-Standards fehlt ihr
die **responsive und fehlertolerante Grundausstattung**. Die visuelle und interaktive Qualität
liegt über dem, was man für ein lokales Einzelplatzwerkzeug erwartet – die Bruchstellen liegen
systematisch dort, wo mehrere Masken, mehrere Nutzergruppen oder mehrere Zustände
zusammentreffen.

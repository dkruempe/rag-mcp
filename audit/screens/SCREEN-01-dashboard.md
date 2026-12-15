# Dashboard

## 1. Allgemeine Informationen
- **Name:** Dashboard / "Knowledge base overview"
- **Zweck (beobachtet):** Einstiegsseite mit Laufzeitstatus, Kennzahlen zu Dokumenten/Chunks/
  Embeddings, Qualitätskennzahlen, letzten Ingest-Läufen und konfigurierten Quellen.
- **Erreichbarkeit:** `/` (Brand-Link, Nav "Dashboard", Footer-Logo). Immer öffentlich.
- **Erwartete Zielgruppe:** Betreiber und Fachexperten, die den Zustand der Wissensbasis prüfen.
- **Tatsächlich beobachtete Funktionalität:**
  - Ladezustand "Loading the knowledge base overview…" (ca. 1–2 s, kein Skeleton).
  - Statuskarte "Knowledge base is ready" mit READY-Badge und Zeitstempel.
  - Karte "Last ingest": 100 %, 221/221 Chunks, "COMPLETED".
  - Sechs Kennzahlkarten (Dokumente, aktive Chunks, indexierte Chunks, Embedding,
    fehlgeschlagene Dokumente, Queries).
  - Abschnitt "Quality and operations" mit sieben Kennzahlen (Zero-Hit-Rate,
    Answerable Rate, p50, p95, Failed docs, Unresolved skips, Embedding coverage).
  - Tabelle "Recent ingestion runs" (5 Zeilen).
  - Tabelle "Sources" (22 Zeilen, Name/Kind/Dokumente/Last sync).
  - Zwei CTAs: "Search the knowledge base" (primär), "System diagnostics" (sekundär).
  - Mit aktivierter Administration zusätzlich: Nav-Link "Admin", Button "Admin console",
    Link "All jobs".

## 2. Erster Eindruck
- **Verständlichkeit:** Hoch. Die Seite beantwortet in einem Blick "läuft es?" und "wie groß ist
  der Korpus?". Die Zweckzeile darunter ist präzise.
- **Visuelle Hierarchie:** Klar. Ein H1, Eyebrow, Lead, zwei CTAs, dann Karten in abnehmender
  Wichtigkeit. Gute Abstände, ruhige Flächen.
- **Orientierung:** Der aktive Nav-Punkt ist hervorgehoben. Zurück-Navigation ist nicht nötig.
- **Informationsdichte:** Im oberen Drittel angemessen, unten zu hoch: zwei lange Tabellen ohne
  Sortier-, Filter- oder Suchfunktion.
- **Intuitivität:** Die Kennzahlen sind selbsterklärend – **außer** "Last ingest" und
  "Answerable rate".

## 3. Was funktioniert gut?
- **Status auf einen Blick:** READY-Badge, Klartext ("No action required; Derby and Lucene are
  consistent.") und Zeitstempel. Ein Betreiber weiß sofort, ob Handlungsbedarf besteht.
- **CTAs sind hierarchisiert** und führen zu den zwei plausibelsten nächsten Schritten.
- **Frische-Indikator:** Nach einiger Zeit erscheint "Stats 36 s old" mit erklärendem Tooltip
  ("Document and index counts come from a cached snapshot. The refresh of the status is current.").
  Das ist ehrliche, kontextbezogene Transparenz – selten in Dashboards.
- **Konsistente Kennzahlenkarten** (Label in Versalien, großer Wert, erklärende Unterzeile),
  gleiche Komponente wie auf der Statusseite.
- **Dark und Light** sind visuell gleichwertig; Kontrast der Primär- und Sekundärtexte ist
  ausreichend (Stichproben ≥ 4,5:1 für Fließtext, Badges ≥ 5,7:1).
- **Leer-/Fehlerzustände** der Karten sind definiert (z. B. `–` bei "Last sync").

## 4. Was funktioniert nicht?
- **Widersprüchliche Größenangabe "Last ingest".** Die Karte meldet "100 % 221 / 221 chunks" und
  "Ingest completed", während dieselbe Seite 97.313 aktive Chunks und 6.243 Dokumente zeigt.
  Ein Erstnutzer liest das als "der letzte Ingest hat nur 221 Chunks erzeugt" und zweifelt an der
  Vollständigkeit des Korpus. Die Unterzeile "INDEX · last recorded run" erklärt den Unterschied
  nicht.
- **Zwei Kennzahlen mit identischem Label, unterschiedlicher Aussage:** "Failed documents 0 –
  Needs attention" (Kachel-Reihe) und "FAILED DOCUMENTS 0 – Needs operator attention"
  (Quality-Bereich). Redundanz ohne Mehrwert; der Unterschied (falls vorhanden) ist unsichtbar.
- **"Answerable rate 57,6 %"** steht ohne Bezugsrahmen. Welcher Zeitraum? Welche Fragen? Ist das
  gut? Die Unterzeile "Recorded verdicts in the query log" hilft nur technisch Versierten.
- **Tote Verweise auf die Admin-Konsole.** Im Standardbetrieb (Administration deaktiviert) sagt
  die Seite "maintenance runs in the admin console" und "Open the admin jobs page for full
  detail" – ohne Link und ohne Hinweis, dass diese Konsole gar nicht existiert. Der Nutzer sucht
  einen Bereich, den er nicht erreichen kann.
- **Quellentabelle ohne Werkzeuge.** 22 Zeilen, keine Sortierung, kein Filter, keine Suche.
  "Letzte Synchronisation" reicht von 7.11. bis 12.12.; veraltete Quellen fallen nicht auf.
- **Zahlen-Diskrepanz zur Dokumentliste:** Dashboard "6.243 Dokumente" vs. Documents
  "6025 entries" (SCREEN-05). Die Differenz (218) wird nirgends erklärt.
- **Ladezustand ohne Struktur:** Statt eines Skeletts erscheint eine einzelne Textzeile auf
  leerer Fläche; bei 1–2 s Ladezeit entsteht kurz der Eindruck einer leeren Seite.

## 5. Unklare Funktionalität
- **"Active chunks" vs. "Indexed chunks"** sind beide 97.313. Wann dürfen sie abweichen, und was
  bedeutet das für den Nutzer? Kein Hinweis.
- **"Derby rev 24178" / "Lucene gen 537"** sind für Betreiber sinnvoll, für Fachexperten
  bedeutungslos – ohne Erklärung im UI.
- **"Queries 110.982 – Recorded in this home"**: unklar, ob alle jemals gestellten oder nur die
  dieser Sitzung/Instanz.
- **Zero-Hit-Rate 0,0 %** bei gleichzeitig 57,6 % Answerable Rate ist erklärungsbedürftig
  (jede Suche liefert *irgendwelche* Treffer – siehe SCREEN-02).

## 6. Workflow-Analyse
- **Einstieg:** Start der Anwendung, Lesezeichen oder Brand-Link.
- **Erwarteter nächster Schritt:** Suchen oder den Korpus durchstöbern – beides ist als CTA
  vorhanden.
- **Tatsächlicher Ablauf:** Der Nutzer liest Status und Kennzahlen; für Details muss er auf
  "System diagnostics" wechseln (eigene Seite), für Inhalte auf "Search"/"Documents".
- **Unnötige Schritte:** Wer die Quellen prüfen will, muss 22 Zeilen lesen, ohne filtern zu können.
- **Fehlende Schritte:** Kein Link von "Recent ingestion runs" zu den Job-Details (wenn Admin
  aktiv ist, existiert "All jobs" – der Bezug zur Tabelle ist aber nicht verlinkt).
- **Abbruchmöglichkeiten:** Keine Aktion, kein Abbruch nötig.
- **Feedback und Ergebnis:** Statusfarben und Badges sind eindeutig; die Seite aktualisiert sich
  (SSE-Indikator im Quality-Bereich), ohne dass ein manueller Refresh nötig ist.

## 7. UX/UI-Probleme
1. **Redundante Kacheln** ("Failed documents" zweimal) verwässern die Hierarchie.
2. **Keine Filter/Sortierung** in der Quellentabelle; lange Tabelle ohne Werkzeuge.
3. **Kryptische Unterzeilen** ("Derby rev", "Lucene gen") ohne Glossar/Tooltip.
4. **Inkonsistente Einheiten/Größen** (221/221 vs. 97.313) ohne Erklärung.
5. **Textliche Verweise ohne Link** auf die Admin-Konsole.
6. **Ladezustand** ohne Skeleton; leere Fläche wirkt wie ein Fehler.
7. **Zahlenformat deutsch, UI englisch** (`6.243`, `13.12.2026`): konsistent zur Locale, aber
   gemischt mit englischen Labels – für internationale Teams uneinheitlich.

## 8. Ungenutzte Potenziale
- **Korpus-Profil auf dem Dashboard:** Welche Produkte/Domänen sind enthalten (z. B. "IBM 29
  Dokumente, Spring 118, …")? Das würde Erstnutzern sofort zeigen, wofür die KB gut ist.
- **Freshness-Ampel pro Quelle:** "seit 36 Tagen nicht synchronisiert" statt nur Datum.
- **Trends statt Momentaufnahmen:** Zero-Hit-Rate und Answerable Rate über 7/30 Tage.
- **Kontextuelle Empfehlung:** Bei 0 fehlgeschlagenen Dokumenten könnte die Seite aktiv
  "alles in Ordnung" kommunizieren statt einer weiteren 0-Kachel.
- **Suche direkt auf dem Dashboard** (Quick-Search-Feld) statt nur CTA.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| "Last ingest: 221 / 221 chunks" | widerspricht 97.313 Chunks | Label präzisieren ("Letzter Lauf: Quelle X, 221 Chunks") und Gesamtkorpus danebenstellen; verlinken | Kein Zweifel an Vollständigkeit | P1 |
| "Failed documents" doppelt | Redundanz | eine Kachel entfernen, Quality-Bereich behalten | klarere Hierarchie | P2 |
| "Answerable rate 57,6 %" | kein Bezugsrahmen | Zeitraum + Stichprobengröße + Kurzinterpretation ("hoch/mittel/niedrig") | Kennzahl wird handlungsfähig | P1 |
| Verweise auf Admin-Konsole | toter Verweis | Link nur rendern, wenn Admin aktiv; sonst neutral formulieren | kein Suchen im Nichts | P1 |
| Quellentabelle 22 Zeilen | keine Werkzeuge | Sortierung nach "Last sync", Filter "veraltet", Spalte "Alter" | veraltete Quellen sofort sichtbar | P2 |
| "Derby rev / Lucene gen" | kryptisch | in "System diagnostics" verschieben oder Tooltip | Fokus auf Nutzerkennzahlen | P3 |
| Ladezustand | leere Fläche | Skeleton-Karten | wahrgenommene Geschwindigkeit | P3 |
| Keine Korpusübersicht | Orientierung fehlt | Produkt-/Quellenverteilung als Balken oder Chips | Erstnutzer versteht Inhalt | P1 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 8/10 | Alle Kennzahlen laden, Status ist korrekt, Verweise funktionieren – aber eine Kennzahl ist inhaltlich irreführend und zwei Verweise sind tote Enden. |
| Verständlichkeit | 7/10 | Klarer Aufbau, aber "Last ingest", "Answerable rate" und technische Unterzeilen brauchen Vorwissen. |
| Usability | 7/10 | Zwei sinnvolle CTAs, aber lange Tabellen ohne Filter und keine Quick-Search. |
| Visuelles Design | 9/10 | Ruhig, konsistent, gute Typografie und Hierarchie in Light und Dark. |
| Fehlerbehandlung | 7/10 | Status- und Leerzustände definiert; Ladezustand ohne Struktur; tote Admin-Verweise. |
| **Gesamtqualität** | **7,6/10** | Professionelles Betreiber-Dashboard mit zwei inhaltlichen Unsauberkeiten und fehlender Filterbarkeit. |

## 11. Offene Fragen
- Ist "Last ingest" der letzte *administrative* Job oder der letzte *vollständige* Ingest?
- Warum weichen 6.243 (Dashboard) und 6.025 (Dokumentliste) voneinander ab?
- Ist die Admin-Konsole für dieselbe Zielgruppe gedacht? Wenn nein, sollten die Verweise
  kontextabhängig sein.

## 12. Screenshots und Belege

![Dashboard in Light](../shots/00-dashboard.png)

- `../shots/00-dashboard.png` – Gesamtansicht (Light, Desktop).
- `../shots/36-dashboard-adminenabled.png` – Dashboard mit aktiver Administration (Nav "Admin",
  Button "Admin console", Link "All jobs").
- `../shots/20-theme-dark.png` – Dark Mode inkl. "Stats 36 s old".
- `../shots/22-mobile-dashboard.png` – 375 px: Inhalt abgeschnitten, keine Navigation sichtbar.
- `../shots/27-tablet-dashboard.png` – 768 px: Burger-Menü vorhanden, Karten brechen um.

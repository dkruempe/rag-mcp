# App-Shell: Navigation, Theme, Tastatur, Responsives Verhalten

## 1. Allgemeine Informationen
- **Name:** Globale Shell (Header, Navigation, Theme-Umschalter, Footer, Benachrichtigungsregion)
- **Zweck (beobachtet):** Orientierung und globale Aktionen auf jeder Seite.
- **Erreichbarkeit:** global.
- **Erwartete Zielgruppe:** alle Nutzer, auch auf Tablets/Telefonen.
- **Tatsächlich beobachtete Funktionalität:**
  - Header mit Brand, vier Navigationslinks (+ Admin), Theme-Button.
  - Unter ca. 900 px: Burger-Button (`aria-expanded`, `aria-controls="site-nav"`,
    Screenreader-Text "Toggle navigation") und einklappbares Menü.
  - Theme: Ausgangszustand "system", danach abwechselnd "dark"/"light", gespeichert in
    `localStorage` (`kb-theme`).
  - Skip-Link "Skip to content" → `#main`.
  - Sichtbarer Fokusring (2 px + 3 px Schatten) auf Links, Buttons, Feldern.
  - Leere Region "Notifications" am Dokumentende.
  - Footer mit Produktzeile und technischem Hinweis.

## 2. Erster Eindruck
- **Verständlichkeit:** Auf Desktop ausgezeichnet: vier klare Bereiche, aktiver Zustand markiert.
- **Visuelle Hierarchie:** Brand links, Navigation mittig, Theme rechts – klassisch und richtig.
- **Orientierung:** Auf Desktop immer gegeben. Auf Telefonen **nicht**: Unter 543 px liegt der
  Burger außerhalb des Viewports.
- **Informationsdichte:** Niedrig, angemessen.
- **Intuitivität:** Sehr hoch – bis auf den fehlenden Rückweg zu "system" beim Theme.

## 3. Was funktioniert gut?
- **Semantische Struktur:** `banner`, `navigation`, `main`, `contentinfo` vorhanden; ein H1 pro
  Seite; `lang="en"`.
- **Skip-Link** als erstes fokussierbares Element; Ziel `#main` existiert.
- **Fokusindikator** auf allen getesteten Elementen sichtbar (Tab-Reihenfolge: Skip-Link →
  Brand → Nav → Theme → Inhalt).
- **Burger-Menü** ist barrierefrei benannt, mit `aria-expanded` und `aria-controls`; das Menü
  öffnet unter dem Header und markiert die aktive Seite.
- **Theme-Umschaltung** funktioniert sofort, ohne Flackern; Dark und Light sind gleichwertig
  gestaltet.
- **Konsistente Abstände und Typografie** über alle Masken.
- **Responsive Kennzahlenkarten** brechen sauber um (768 px: 3 Spalten).

## 4. Was funktioniert nicht?

### 4.1 Auf Telefonen gibt es keine Navigation (kritisch)
Gemessene Dokumentbreiten (`document.documentElement.scrollWidth`):

| Seite | 375 px | 414 px | 768 px | 1280 px |
|---|---:|---:|---:|---:|
| `/` | **543** | **543** | 768 | 1280 |
| `/search?q=db2start` | **604** | **604** | 768 | 1280 |
| `/documents` | **1102** | **1102** | **1102** | 1280 |
| `/document/42` | **612** | **612** | 768 | 1280 |
| `/status` | 375 | 414 | 768 | 1280 |

Folgen bei 375/414 px:
- Der Header ist 543 px breit; **Burger und Theme-Button liegen rechts außerhalb des
  Viewports** (`burgerVisible = false`). Es gibt damit **keinen Zugang zu Search, Documents,
  Status** – die Anwendung ist auf dem Telefon nur über die Startseite und dort sichtbare Links
  bedienbar.
- Inhalte werden abgeschnitten (`../shots/22-mobile-dashboard.png`: H1 "Knowledge base ove…",
  CTA "Search the knowledge ba…", Filter rechts abgeschnitten).
- Die Dokumentliste ist mit **1.102 px** fast dreimal so breit wie der Viewport, auch auf dem
  Tablet (`../shots/28-tablet-documents.png`).

### 4.2 Theme kommt nicht zu "System" zurück
System → Dark → Light → Dark → Light. Nach dem ersten Klick ist der Automatikmodus nicht mehr
erreichbar; die Beschriftung wechselt nur zwischen "current: dark" und "current: light".

### 4.3 Keine Live-Region für Statusmeldungen
Die "Notifications"-Region ist leer und hat **kein `aria-live`**. Auf der Suchseite existiert
weder `aria-live` noch `role="status"`. Ladezustand ("Searching the index…"), Ergebniswechsel,
Fehler und "Copied" werden Screenreadern nicht angekündigt.

### 4.4 Favicon fehlt
Jeder Seitenaufruf erzeugt `404 /favicon.ico` in der Browser-Konsole.

### 4.5 Kleinere Inkonsistenzen
- **Fokus nach SPA-Navigation** wird nicht systematisch gesetzt (z. B. Outline-Klick:
  `scrollY = 0`, Fokus bleibt auf dem Button).
- **`/does-not-exist`** verlässt die Shell vollständig (siehe SCREEN-19).
- **Mobile Admin-Shell** nutzt ein anderes Layout (Sidebar über volle Breite) als die öffentliche
  Shell; dort gibt es keinen Overflow, aber die Navigation steht vor dem Inhalt.

## 5. Unklare Funktionalität
- **Breakpoint-Verhalten:** Zwischen 543 px und ~880 px ist der Burger sichtbar, darunter nicht –
  obwohl er dort am nötigsten wäre. Ursache ist die Mindestbreite des Inhalts, nicht die
  Navigation.
- **Theme-Icon:** ☾/☀ symbolisiert den *aktuellen* oder den *nächsten* Zustand? Die
  Beschriftung "current: …" hilft, das Icon allein ist mehrdeutig.
- **Notifications-Region:** für welche Meldungen ist sie vorgesehen? Aktuell ungenutzt.

## 6. Workflow-Analyse
- **Einstieg:** beliebige Seite.
- **Erwarteter nächster Schritt:** Bereich wechseln.
- **Tatsächlicher Ablauf (Desktop/Tablet):** Nav-Klick, aktiver Zustand sichtbar.
- **Tatsächlicher Ablauf (Telefon):** kein Bereichswechsel möglich.
- **Unnötige Schritte:** keiner auf Desktop.
- **Fehlende Schritte:** Mobile Navigation, Rückkehr zu "System"-Theme, Statusansagen.
- **Abbruchmöglichkeiten:** Skip-Link, Browser-Zurück.
- **Feedback und Ergebnis:** Aktive Seite markiert; Theme-Wechsel sofort sichtbar.

## 7. UX/UI-Probleme
1. **Kein Zugang zur Navigation unter 543 px** (P0).
2. **Horizontales Scrollen** auf vier von fünf öffentlichen Seiten.
3. **Theme ohne Automatikmodus** nach dem ersten Klick.
4. **Keine Live-Region** für dynamische Inhalte.
5. **Favicon 404** auf jeder Seite.
6. **Fokusmanagement** bei SPA-Navigation unvollständig.

## 8. Ungenutzte Potenziale
- **Mobile-first-Navigation** mit Bottom-Bar oder einklappbarem Menü auf allen Breiten.
- **"System"-Theme als dritte Stufe** (Auto/Dark/Light) mit klarer Beschriftung.
- **Live-Region** für Suche, Kopieren, Fehler.
- **Tastaturkürzel** (z. B. `/` für Suche) – bei einer Suchanwendung naheliegend.
- **Brotkrumen** auf Dokumentseiten ("Search → Treffer → Dokument").

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| Mindestbreite 543/604/1102 px | Telefon unbenutzbar | Layout auf 320 px auslegen; Tabellen nur in eigenem Scrollcontainer | Mobile Nutzung | P0 |
| Burger außerhalb des Viewports < 543 px | keine Navigation | Header-Layout entkoppeln, Burger immer sichtbar | Kernnavigation | P0 |
| Theme nur Dark/Light | Automatik verloren | dreistufig (System/Dark/Light) | Nutzererwartung | P3 |
| keine `aria-live`-Region | Screenreader stumm | Statusregion für Laden/Ergebnis/Fehler | WCAG 4.1.3 | P1 |
| Favicon 404 | Konsolenfehler | Favicon hinzufügen | Sauberkeit | P3 |
| Fokus nach SPA-Wechsel | Orientierung | Fokus auf H1/Main setzen, Scroll restaurieren | Barrierefreiheit | P2 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 5/10 | Desktop/Tablet vollständig; Telefon ohne Navigation. |
| Verständlichkeit | 8/10 | Klare, reduzierte Shell; Theme-Icon mehrdeutig. |
| Usability | 5/10 | Sehr gut auf Desktop, unbrauchbar auf Telefonen. |
| Visuelles Design | 9/10 | Konsistent, ruhig, hochwertige Typografie und Zustände. |
| Fehlerbehandlung | 5/10 | Keine Live-Ansagen, Favicon-Fehler, SPA-Fokus. |
| **Gesamtqualität** | **6,4/10** | Ausgezeichnetes Desktop-Fundament mit einem gravierenden Responsive-Bruch. |

## 11. Offene Fragen
- Ist mobiler Einsatz ein Produktziel? (Die vorhandene Burger-Logik deutet ja.)
- Welche Mindestbreite wird offiziell unterstützt?
- Sollen Statusmeldungen für Screenreader angekündigt werden?

## 12. Screenshots und Belege

![375 px: abgeschnittener Inhalt, keine Navigation](../shots/22-mobile-dashboard.png)

- `../shots/22-mobile-dashboard.png` – 375 px: abgeschnittener Inhalt, keine Navigation.
- `../shots/23-mobile-search.png` – 375 px: Filter und Treffer abgeschnitten.
- `../shots/24-mobile-documents.png` – 375 px: Tabelle 1.102 px.
- `../shots/26-mobile-document.png` – 375 px: Dokumentseite 612 px.
- `../shots/27-tablet-dashboard.png` – 768 px: Burger vorhanden, Karten brechen um.
- `../shots/30-mobile-menu-768.png` – geöffnetes Burger-Menü.
- `../shots/21-focus.png` – sichtbarer Fokusring.

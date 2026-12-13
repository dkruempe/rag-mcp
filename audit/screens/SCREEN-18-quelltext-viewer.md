# Quelltext-Viewer (Original Source)

## 1. Allgemeine Informationen
- **Name:** "Original source"
- **Zweck (beobachtet):** Den Originaltext einer Textquelle (z. B. AsciiDoc) mit Zeilennummern
  ansehen, zu einer Zeile springen und das Rohformat öffnen.
- **Erreichbarkeit:** `/document/{id}/source`, aus Treffern "Open source at line N",
  aus dem Dokument-Leser "Original source".
- **Erwartete Zielgruppe:** Leser, die eine Passage im Original prüfen wollen.
- **Tatsächlich beobachtete Funktionalität:**
  - Kopf: Quelle, H1 (Dokumenttitel), URL, "320 lines", `text/asciidoc`, Fensterangabe
    "lines 1–200".
  - Aktionen: "Back to document", "Open raw file".
  - "Go to line" (Zahlenfeld + Button), Hinweis "Line links use #L<n>."
  - Hinweisbox "Showing a window of the source".
  - Zeilenliste mit Zeilennummer und Code; gewählte Zeile farblich hervorgehoben.

## 2. Erster Eindruck
- **Verständlichkeit:** Sehr klar. Die Fensterangabe und der Hinweis erklären die Begrenzung.
- **Visuelle Hierarchie:** Kopf → Steuerung → Zeilen. Gut.
- **Orientierung:** Zeilennummern sind sichtbar und mit `#L<n>` verlinkbar.
- **Informationsdichte:** Angemessen; Monospace, gute Lesbarkeit.
- **Intuitivität:** "Go to line" ist selbsterklärend.

## 3. Was funktioniert gut?
- **Deep-Link auf Zeile:** `?line=111#L111` öffnet das Fenster "lines 11–210" und hebt Zeile 111
  sichtbar hervor (`../shots/60-source-line111.png`).
- **Ehrliche Begrenzung:** "Showing a window of the source" mit zwei Auswegen.
- **Rohdatei-Link** für vollständige Ansicht.
- **Zeilennummern** sind nicht selektierbar/verlinkt im Text, aber als Anker nutzbar.
- **Kein überflüssiges Chrome** – die Seite konzentriert sich auf den Inhalt.

## 4. Was funktioniert nicht?
- **Nur 200 Zeilen pro Fenster**, kein "nächste 200 Zeilen"-Button; man muss eine Zeilennummer
  raten oder die Rohdatei öffnen (die dann ohne Zeilennummern ist).
- **Keine Suche im Quelltext.**
- **Keine Syntaxhervorhebung** (AsciiDoc/Code bleibt einfarbig).
- **Kein Bezug zur zitierten Passage**: Beim Aufruf aus einem Treffer wird die Zeile markiert –
  aber es gibt keinen Hinweis "Zeile 111 entspricht Chunk …".
- **Bei sehr großen Dateien** (laut Anwendung bis 16 MB / 20.000 Zeilen) ist unklar, wie die
  Fenstergröße gewählt wird.

## 5. Unklare Funktionalität
- **Fenstergröße** (200 Zeilen) – fest oder konfigurierbar?
- **`#L<n>`** funktioniert als Anker; ist es auch als dauerhafter Link gedacht (Teilen)?
- **Rohdatei**: Download oder Anzeige im Browser? (Nicht geöffnet.)

## 6. Workflow-Analyse
- **Einstieg:** Suchtreffer "Open source at line 111" oder Dokument-Leser.
- **Erwarteter nächster Schritt:** Zeile prüfen → ggf. weiterblättern → zurück.
- **Tatsächlicher Ablauf:** Treffer → Fenster um die Zeile → "Go to line" oder Rohdatei.
- **Unnötige Schritte:** manuelles Springen für benachbarte Bereiche.
- **Fehlende Schritte:** "nächste/vorherige Seite", Suche im Quelltext.
- **Abbruchmöglichkeiten:** "Back to document".
- **Feedback und Ergebnis:** Sprung funktioniert, Hervorhebung sichtbar.

## 7. UX/UI-Probleme
1. **Kein Blättern** innerhalb des Quelltexts.
2. **Keine Suche.**
3. **Keine Syntaxhervorhebung.**
4. **Rohdatei ohne Zeilennummern** – als Ausweichlösung nur bedingt hilfreich.
5. **Monospace-Text** kann auf schmalen Viewports horizontal scrollen (nicht separat geprüft).

## 8. Ungenutzte Potenziale
- **"Nächste 200 Zeilen"** als Button.
- **Suche im Dokument** mit Trefferhervorhebung.
- **Syntaxhervorhebung** für Codeblöcke.
- **"Diese Zeile zitieren"** mit fertigem Zitatstring.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| nur 200 Zeilen | kein Blättern | Previous/Next-Fenster | Vollständigkeit | P2 |
| keine Suche | langes Suchen | Suchfeld mit Trefferliste | Effizienz | P2 |
| keine Hervorhebung | schwer lesbar | Syntax-Highlighting | Lesbarkeit | P3 |
| Rohdatei ohne Zeilen | Ausweichlösung schwach | Rohdatei mit Zeilennummern oder Download | Konsistenz | P3 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 8/10 | Deep-Link, Hervorhebung, Rohdatei funktionieren; kein Blättern/Suchen. |
| Verständlichkeit | 9/10 | Klar und ehrlich erklärt. |
| Usability | 7/10 | Gut für einzelne Zeilen, mühsam für größere Bereiche. |
| Visuelles Design | 8/10 | Aufgeräumt, gut lesbar. |
| Fehlerbehandlung | 7/10 | Begrenzung wird erklärt; Verhalten bei ungültiger Zeile nicht geprüft. |
| **Gesamtqualität** | **7,8/10** | Kleine, präzise Funktion mit zwei fehlenden Komfortschritten. |

## 11. Offene Fragen
- Ist die Fenstergröße konfigurierbar?
- Verhalten bei Zeilennummern außerhalb des Bereichs?
- Ist `#L<n>` als teilbarer Link gedacht?

## 12. Screenshots und Belege
- `../shots/33-source-viewer.png` – Quelltext-Fenster 1–200.
- `../shots/60-source-line111.png` – Deep-Link auf Zeile 111 mit Hervorhebung.

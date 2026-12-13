# PDF-Viewer (seitenweise Originalansicht)

## 1. Allgemeine Informationen
- **Name:** "Page-wise original" / PDF viewer
- **Zweck (beobachtet):** Originalseiten eines PDF-Dokuments ansehen, ohne das gesamte PDF zu
  laden; zwischen gerendertem Bild und eingebetteter PDF-Seite wechseln; zu einer Seite springen.
- **Erreichbarkeit:** `/document/{id}/pdf/view` (Button im Dokument-Leser), `?page=N` (aus
  Suchtreffern "Open PDF page N"), `?mode=pdf`.
- **Erwartete Zielgruppe:** Leser, die Layout, Tabellen, Syntaxdiagramme oder Abbildungen im
  Original prüfen wollen.
- **Tatsächlich beobachtete Funktionalität:**
  - Kopf: "PDF VIEWER · DOCUMENT 102", H1 "Page-wise original", "Page 1 of 1163",
    Erklärsatz "Page-wise rendering avoids loading a huge PDF at once.", PDF-Badge.
  - Aktionen: "Back to document", "Full PDF".
  - Steuerung: Previous (deaktiviert auf Seite 1), Next, Zahlenfeld "Page" + "Go".
  - Ansichtsoptionen: "Image" (aktiv), "PDF page", "Small", "Fit" (aktiv), "Large".
  - Bildbereich mit `img alt="Document 102, page 500"` bzw. iframe im PDF-Modus.
  - Direkteingabe einer zu großen Seite erzeugt den Browser-Validierungshinweis
    ("Wert muss kleiner als oder gleich 1163 sein.").

## 2. Erster Eindruck
- **Verständlichkeit:** Sehr klar. Der Zweck (Original, seitenweise, ohne Riesen-Download) steht
  als Satz auf der Seite – vorbildlich.
- **Visuelle Hierarchie:** Kopf → Steuerleiste → Seite. Die Seite selbst dominiert, wie es sein soll.
- **Orientierung:** Seitenzahl im Kopf und im Feld synchron; URL enthält die Seite.
- **Informationsdichte:** Angemessen; keine Überladung.
- **Intuitivität:** Previous/Next und Seitenzahl sind selbsterklärend. "Image" vs. "PDF page" und
  "Small/Fit/Large" sind erst nach Ausprobieren verständlich.

## 3. Was funktioniert gut?
- **Genau das richtige Problem gelöst:** Ein 1.163-Seiten-PDF wird nicht als Ganzes geladen;
  jede Seite kommt einzeln (ca. 50 KB) – die Seite bleibt schnell.
- **Seitensprung funktioniert:** Seite 500 eintippen → "Go" → URL `?page=500`, Kopf "Page 500 of
  1163", Bild wird geladen (`../shots/14-pdf-page500.png`).
- **Validierung mit Feedback:** 9999 → Browser-Hinweis "Wert muss kleiner als oder gleich 1163
  sein." (besser als das stumme Verhalten im Suchfilter, siehe SCREEN-02).
- **Zwei Ansichten:** "PDF page" bettet die Original-PDF-Seite in ein iframe ein
  (`?page=500&mode=pdf`); "Image" nutzt das gerenderte PNG. Beide funktionieren
  (`../shots/57-pdf-pdfpage-mode.png`).
- **Alt-Text** am Bild nennt Dokument und Seite – Screenreader-tauglich.
- **Deaktivierter Previous-Button** auf Seite 1 verhindert ungültige Navigation.

## 4. Was funktioniert nicht?
- **Kein Feedback bei fehlgeschlagenem Bildladen** beobachtet – allerdings trat auch kein Fehler
  auf; ungetestet bleibt das Verhalten bei fehlender Seite.
- **Kein Thumbnail/keine Miniaturansicht** und keine Kapitelmarken: Um von Kapitel 1 nach
  Kapitel 7 zu kommen, muss man die Seitenzahl kennen. Aus dem Dokument-Leser gibt es keinen
  Link "hier geht Kapitel 7 los".
- **"Full PDF" ist ein 4,7-MB-Download** (Content-Type `application/pdf`, inline). Für ein
  1.163-Seiten-Dokument ist das vertretbar, aber der Unterschied zu "PDF page" wird nicht erklärt.
- **Keine Zoomstufe in Prozent**; "Small/Fit/Large" sind drei nicht quantifizierte Stufen.
- **Kein direkter Rücksprung zur Textstelle**, aus der man kam (nur "Back to document", das die
  letzte Sektion öffnet, nicht den Chunk).
- **Kein Drucken/Teilen/Download einer Einzelseite** (nur das gesamte PDF).
- **Mobile Ansicht** wurde nicht separat geprüft; die Steuerleiste ist bei 375 px nicht getestet
  (der Dokument-Leser bricht dort bereits, siehe SCREEN-03).

## 5. Unklare Funktionalität
- **"Image" vs. "PDF page":** Beide zeigen dieselbe Seite. Der Unterschied (gerendertes PNG vs.
  eingebettetes PDF mit eigenem Viewer/Textauswahl) ist nirgends erklärt.
- **"Fit" vs. "Large":** Ist "Fit" seitenbreit oder fensterfüllend? Kein Maßstab sichtbar.
- **"Go"** – reagiert das Feld auch auf Enter? (Nicht separat geprüft.)
- **Grenzverhalten:** Was passiert bei Seite 0 oder einer leeren letzten Seite? 9999 wird
  abgefangen; 0 wurde nicht getestet.

## 6. Workflow-Analyse
- **Einstieg:** Suchtreffer "Open PDF page 1061" (neuer Tab) oder Dokument-Leser "Open PDF viewer".
- **Erwarteter nächster Schritt:** Seite prüfen, blättern, zurück zum Text.
- **Tatsächlicher Ablauf:** Seite lesen → ggf. Seitenzahl ändern → "Go" → weiterblättern →
  "Back to document".
- **Unnötige Schritte:** Seitenzahl tippen, wenn man nur ein Kapitel sucht.
- **Fehlende Schritte:** Kapitel-/Lesezeichennavigation, Rücksprung zum Chunk, Einzelseiten-Export.
- **Abbruchmöglichkeiten:** "Back to document", Nav, Zurück-Taste.
- **Feedback und Ergebnis:** Seitenzahl und Bild sind synchron; kein Ladeindikator beim
  Seitenwechsel beobachtet (Bild erschien zügig).

## 7. UX/UI-Probleme
1. **Drei gleichrangige Umschaltergruppen** (Image/PDF page, Small/Fit/Large) ohne Gruppenlabel;
   sie wirken wie eine einzige Reihe aus fünf Buttons.
2. **Keine aktive Kennzeichnung** der Größenstufe außer `[pressed]` (visuell nur "Fit"
   hervorgehoben, "Image" ebenfalls).
3. **Keine Seitenminiaturen/Progress** – bei 1.163 Seiten fehlt das Gefühl für Position.
4. **"Full PDF"** ist ein unauffälliger Textlink neben einem Button; die Konsequenz (Download
   von 4,7 MB) ist nicht erkennbar.
5. **Technische Kopfzeile** ("PDF VIEWER · DOCUMENT 102") ist redundant zum Dokumenttitel.

## 8. Ungenutzte Potenziale
- **Kapitelmarken** aus der PDF-Outline als Dropdown ("Kapitel 7: System commands").
- **Thumbnail-Leiste** oder Slider für schnelles Blättern.
- **"Textstelle im PDF markieren"**: Suchbegriffe auf der Seite hervorheben.
- **Direkter Sprung** aus dem Leser: "Diese Passage als PDF öffnen".
- **Seite teilen/downloaden** (einzeln), nicht nur das Gesamtdokument.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| keine Kapitelnavigation | Seitenzahl raten | PDF-Outline als Sprungliste anbieten | schnelles Finden | P1 |
| "Image"/"PDF page" unerklärt | Auswahl unklar | Kurzlabels mit Tooltip ("Gerendertes Bild (schnell)" / "Original-PDF (Textauswahl)") | Verständlichkeit | P2 |
| "Small/Fit/Large" unquantifiziert | kein Maßstab | Zoom in % oder klar benannte Stufen | Kontrolle | P3 |
| "Full PDF" ohne Warnung | unerwarteter Download | Label "Gesamtes PDF (4,7 MB)" | Transparenz | P3 |
| kein Rücksprung zum Chunk | Kontextverlust | "Zurück zur Textstelle" | Workflow | P2 |
| keine Position im Dokument | Orientierung | Fortschrittsbalken/Seitenzahlbereich | Orientierung | P3 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 9/10 | Blättern, Springen, Modus- und Größenwechsel funktionieren; Validierung greift. |
| Verständlichkeit | 8/10 | Zweck und Bedienung klar; "Image/PDF page" und "Fit" brauchen Erklärung. |
| Usability | 7/10 | Schnell und direkt; ohne Kapitelmarken und Thumbnails mühsam bei 1.163 Seiten. |
| Visuelles Design | 8/10 | Aufgeräumt, Fokus auf der Seite; Umschaltergruppen könnten klarer gruppiert sein. |
| Fehlerbehandlung | 8/10 | Ungültige Seite wird mit Browser-Hinweis abgefangen; kein Fehlerzustand für Ladefehler geprüft. |
| **Gesamtqualität** | **8,0/10** | Die stärkste Maske der Anwendung: löst ein reales Problem sichtbar und zuverlässig. |

## 11. Offene Fragen
- Verhalten bei Seite 0, bei fehlender Seite oder bei einem Dokument ohne Rasterbild?
- Ist "Fit" auf sehr breiten Monitoren identisch mit "Large"?
- Soll der Viewer auch aus der Dokumentliste erreichbar sein (aktuell nur über den Leser)?

## 12. Screenshots und Belege
- `../shots/13-pdf-viewer.png` – Startseite mit Steuerung und Optionen.
- `../shots/14-pdf-page500.png` – Sprung auf Seite 500.
- `../shots/15-pdf-invalid-page.png` – Validierungshinweis bei Seite 9999.
- `../shots/57-pdf-pdfpage-mode.png` – Modus "PDF page" (iframe).

# Dokument-Leser

## 1. Allgemeine Informationen
- **Name:** Dokumentansicht / "Document"
- **Zweck (beobachtet):** Eine zitierte Passage im Kontext lesen, Sektionen des Dokuments
  durchblättern, Zitat kopieren, Original (PDF-Seite oder Quelltextzeile) öffnen.
- **Erreichbarkeit:** `/document/{id}` (aus Suche "Open document"/"Open cited passage", aus
  Dokumentliste) sowie Deep-Link mit `?chunk=` und `?section=`.
- **Erwartete Zielgruppe:** Leser, die einen Beleg prüfen oder ein ganzes Dokument erschließen.
- **Tatsächlich beobachtete Funktionalität:**
  - Dokumentkopf: ID, Produkt, Titel, Quell-Pfad/URL, Badges (Status, Sprache, Lizenz),
    "N loaded sections", "2000 token budget".
  - Aktionen: "Open PDF viewer", "Full PDF" (PDF) bzw. "Original source" (AsciiDoc),
    "All documents".
  - Outline-Sidebar mit Sektionen (Buttons).
  - Sektionstitel, Anker `§N`, Chunk-Metadaten (Chunk-ID, Zeilen, Seite, Art, Tokenzahl),
    "Copy citation".
  - Treffer-Chunk farblich hervorgehoben (amber), wenn per `?chunk=` geöffnet.
  - Abschnitt "Figures" mit allen extrahierten Abbildungen des Dokuments.
  - Leerzustand "Nothing loaded – This document has no readable sections."
  - Fehlerzustand "Document unavailable – Unknown document" mit "Back to documents".

## 2. Erster Eindruck
- **Verständlichkeit:** Der Kopf ist klar, der Zweck der Seite sofort erkennbar. Die
  Outline-Sidebar suggeriert vollständige Navigation – das ist bei PDFs eine falsche Erwartung.
- **Visuelle Hierarchie:** Dokumenttitel > Sektion > Fließtext; gut lesbare Typografie und
  Zeilenlänge.
- **Orientierung:** Innerhalb einer Sektion gut (Anker, Zitat-Metadaten). Über das Dokument
  hinweg schlecht: bei großen PDFs gibt es faktisch nur eine Sektion.
- **Informationsdichte:** Im Kopf zu technisch (Dateipfad `file:///home/dominik/...`,
  "1 loaded sections", "2000 token budget"), im Text angemessen.
- **Intuitivität:** "§345", "#994559", "PROSE", "341 tokens" sind ohne Vorwissen nicht deutbar.

## 3. Was funktioniert gut?
- **Deep-Link auf einen Beleg:** `?chunk=…&lines=…` öffnet das Dokument an der richtigen Stelle
  und hebt den Chunk sichtbar hervor (`../shots/09-document-102.png`).
- **Chunk-Metadaten als Beleg:** Zeilenbereich und Seite sind direkt am Chunk – nachvollziehbar
  und zitierfähig.
- **Kopieren mit Feedback:** Der Button wechselt zu "Copied" (ca. 1 s); achtlos, aber
  funktional.
- **AsciiDoc-Dokumente sind vollständig navigierbar:** Outline mit 11 Sektionen, Klick lädt die
  Sektion (`?section=1`), aktive Sektion ist markiert (`../shots/32-document-springboot.png`).
- **Sticky Outline:** Die Sektionsliste bleibt beim Scrollen sichtbar und scrollt bei Bedarf
  intern – ein Detail, das viele Dokumentleser falsch machen.
- **Leerzustand** erklärt das Problem und bietet zwei Auswege ("original PDF or source").
- **Unbekanntes Dokument** wird sauber abgefangen ("Unknown document", "Back to documents").
- **Abbildungen** sind lazy geladen (`loading="lazy"`, 434 Bilder ohne Ladefehler).

## 4. Was funktioniert nicht?

### 4.1 PDF-Dokumente sind im Leser nicht erschließbar
`/document/102` (IBM Db2 Command Reference, 1.163 Seiten) zeigt:
- **eine** Sektion ("Chapter 1. Command line processor"), **einen** Outline-Eintrag,
- "1 loaded sections",
- keine Möglichkeit, Kapitel 7 (die zitierte `db2start`-Passage) ohne Deep-Link zu erreichen.
Dasselbe Bild beim Deep-Link: Der Leser zeigt Sektion 345 – die Outline bleibt bei Kapitel 1
und markiert die aktuelle Sektion nicht. Ein Nutzer, der das Dokument „durchblättern" will,
findet keinen Einstieg (`../shots/09-document-102.png`, `../shots/10-document-102-default.png`).

### 4.2 "Figures"-Galerie macht die Seite unbrauchbar lang
Am Ende desselben Dokuments stehen **434 Abbildungen** untereinander – die Seite ist
**35.571 px** hoch (`../shots/11-document-102-full.png`). Es gibt keine Gruppierung nach Seite
oder Kapitel, keinen Filter, keine Vorschaugröße. Für einen Leser, der nur den Text will, ist
das eine massive Störung; für die Bildsuche fehlt jede Ordnung.

### 4.3 Technische Interna im Dokumentkopf
- absoluter Serverpfad `file:///home/dominik/rag-mcp/data/ibm/db2/db2_commands_115.pdf`,
- "1 loaded sections",
- "2000 token budget" (ein Retriever-Parameter),
- Chunk-Metadaten mit "PROSE" und "341 tokens".
Das ist Betreiber-/Entwicklerinformation, keine Leseinformation.

### 4.4 Kein Rückweg zur Suche
Die Aktionen lauten "Open PDF viewer", "Full PDF", "All documents". Wer aus einem Suchtreffer
kommt, landet beim Zurückgehen zwar wieder in der Suche – aber die Seite selbst bietet keinen
kontextuellen Rückweg ("Zurück zu den Treffern für …").

### 4.5 Rohmarkup im Lesefluss (AsciiDoc)
In Dokument 42 steht im Fließtext:
`*xref:messaging/amqp.adoc#messaging.amqp.generic[Generic AMQP 1.0]* ( spring-boot-starter-amqp )`
– ungerenderte AsciiDoc-Syntax mitten im Lesetext (`../shots/32-document-springboot.png`).
Das wirkt wie ein Darstellungsfehler und mindert die Lesbarkeit der betroffenen Absätze.

### 4.6 Outline-Einträge sind unhandlich
Lange Sektionspfade ("AMQP > RabbitMQ AMQP 1.0 Support > Sending a Message") werden in
hohe, graue Schaltflächen umbrochen. Bei 11 Einträgen ist die Sidebar länger als der Viewport;
sie scrollt nicht mit (kein Sticky), sodass man beim Lesen den Kontext verliert.

### 4.7 Mobile Darstellung bricht
Bei 375 px ist die Seite **612 px** breit (horizontaler Scroll). Der Dokumentkopf und die
Metadatenzeile laufen aus dem Viewport (`../shots/26-mobile-document.png`).

## 5. Unklare Funktionalität
- **"2000 token budget":** Budget wofür? Wird der Text abgeschnitten? Die Seite zeigt trotzdem
  beliebig viele Chunks.
- **"N loaded sections":** Bei 1.163 Seiten ist "1" erklärungsbedürftig.
- **"Full PDF" vs. "Open PDF viewer":** Beide führen zum Original; der Unterschied (Download des
  gesamten PDF vs. seitenweise Ansicht) wird nicht benannt.
- **"§345" vs. "#994559":** Zwei Anker mit unterschiedlicher Funktion (Sektion vs. Chunk), ohne
  Legende.
- **Figures ohne Kontext:** Zu welchem Kapitel gehört eine Abbildung? Es steht nur die Seite im
  Alt-Text.

## 6. Workflow-Analyse
- **Einstieg:** Suchtreffer → "Open cited passage" (belegt, hervorgehoben) oder "Open document"
  (Anfang des Dokuments).
- **Erwarteter nächster Schritt:** Weiterlesen, nächste Sektion, Original prüfen.
- **Tatsächlicher Ablauf (PDF):** Man sieht genau eine Sektion; für alles andere muss man in den
  PDF-Viewer wechseln und Seitenzahlen raten.
- **Unnötige Schritte:** Um von Kapitel 1 zu Kapitel 7 zu kommen, sind mehrere Seitenzahlen im
  PDF-Viewer nötig (oder ein neuer Suchtreffer).
- **Fehlende Schritte:** Sektionswechsel bei PDFs, "nächste/vorherige Sektion", "im Dokument
  suchen", Rücksprung zur Trefferliste.
- **Abbruchmöglichkeiten:** Sidebar, "All documents", Nav – vorhanden.
- **Feedback und Ergebnis:** Highlight und Zitat-Feedback funktionieren; kein Feedback beim
  Sektionswechsel (kein Ladezustand, kein Scroll-Sprung).

## 7. UX/UI-Probleme
1. **Falsche Vollständigkeitserwartung** durch die Outline (1 Eintrag bei 1.163 Seiten).
2. **Seitenlänge** durch 434 Abbildungen (35.571 px) ohne Struktur.
3. **Technische Metadaten** gleichrangig neben Lesetext.
4. **Rohmarkup** im Fließtext.
5. **Keine aktive Sektion bei Deep-Links**; lange Pfade in der Outline.
6. **Keine Lesefortschritts-/Positionsanzeige** in sehr langen Sektionen.
7. **Mobile Overflow** (612 px bei 375 px).

## 8. Ungenutzte Potenziale
- **Kapitelnavigation aus dem PDF-Inhaltsverzeichnis** (Lesezeichen/Outline des PDF) statt einer
  einzigen Sektion – die Daten liegen im PDF.
- **Abbildungen kontextuell** unter der zugehörigen Passage zeigen (laut Architektur vorhanden)
  statt als Gesamtgalerie; Galerie optional und gruppiert.
- **"Im Dokument suchen"** mit Trefferliste und Sprungmarken.
- **Lesemodus** ("nur Text", "Original", "Abbildungen") als Umschalter.
- **Rückweg mit Kontext:** "Zurück zu den 8 Treffern für ‚db2start'".
- **Zitat mit Kurztitel** statt nur `[102:L50748-L50758]`.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| 1 Sektion / 1 Outline-Eintrag bei 1.163-Seiten-PDF | Dokument nicht erschließbar | Sektionen aus PDF-Outline/Kapiteln ableiten und in der Sidebar listen; sonst klar sagen "nur ausgewählte Sektion geladen" | Dokumente werden nutzbar | P0/P1 |
| 434 Abbildungen am Seitenende | 35.571 px Seite | Abbildungen unter der jeweiligen Passage, Galerie einklappbar und nach Seite gruppiert | Lesbarkeit, Performance | P1 |
| `file:///…`, "2000 token budget", "PROSE", "341 tokens" | technisches Rauschen | in "Details" einklappen | Fokus auf Inhalt | P2 |
| keine aktive Sektion in der Outline | Orientierung | aktuelle Sektion markieren und in den Blick scrollen | Orientierung | P2 |
| kein Rückweg zur Suche | Kontextverlust | "Zurück zu den Treffern für …" | Workflow-Kontinuität | P2 |
| AsciiDoc-`xref` im Text | Darstellungsfehler | Makros rendern oder entfernen | Lesbarkeit | P1 |
| kein "im Dokument suchen" | langes Suchen | Volltextsuche im Dokument | Effizienz | P2 |
| 612 px bei 375 px | Mobile unbrauchbar | responsive Metadaten, umbrechende Aktionen | Mobile Nutzung | P1 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 5/10 | Beleg-Deep-Link und AsciiDoc-Navigation funktionieren; PDF-Dokumente sind praktisch nicht navigierbar, Abbildungsgalerie unbrauchbar lang. |
| Verständlichkeit | 6/10 | Gute Textdarstellung, aber technische Metadaten und ungerendertes Markup verwirren. |
| Usability | 5/10 | Kein Sektionswechsel bei PDFs, keine Dokumentsuche, kein Rückweg zur Trefferliste. |
| Visuelles Design | 7/10 | Sauberer Lesefluss, gute Typografie; Kopf zu technisch, Galerie unstrukturiert. |
| Fehlerbehandlung | 8/10 | Unbekanntes Dokument und leeres Dokument werden gut erklärt. |
| **Gesamtqualität** | **5,9/10** | Überzeugend für einzelne Belege, schwach als Dokumentleser – genau dort, wo Nutzer ein ganzes Handbuch erschließen wollen. |

## 11. Offene Fragen
- Ist der Leser bewusst auf "eine Sektion pro Aufruf" beschränkt (Performance)?
- Warum hat ein 1.163-Seiten-PDF nur eine Sektion, während AsciiDoc-Dokumente vollständig
  sektioniert sind?
- Sollen Abbildungen primär im Leser oder im PDF-Viewer betrachtet werden?

## 12. Screenshots und Belege

![Dokumentleser: ein Outline-Eintrag für 1.163 Seiten](../shots/10-document-102-default.png)

- `../shots/09-document-102.png` – Deep-Link auf Chunk mit Hervorhebung, Outline mit 1 Eintrag.
- `../shots/10-document-102-default.png` – Standardaufruf: nur Sektion 6 sichtbar.
- `../shots/11-document-102-full.png` – Gesamtseite (35.571 px) mit Figuren-Galerie.
- `../shots/12-document-figures.png` – 434 Abbildungen, lazy geladen.
- `../shots/32-document-springboot.png` – AsciiDoc-Dokument mit funktionierender Outline und
  Rohmarkup im Text.
- `../shots/55-document-268-chunk.png` – Chunk-Deep-Link aus der Suche (Spring Batch).
- `../shots/35-document-zero-chunks.png` – Leerzustand "Nothing loaded".
- `../shots/19-document-missing.png` – "Unknown document".
- `../shots/26-mobile-document.png` – 375 px, horizontaler Overflow.

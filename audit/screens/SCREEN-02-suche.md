# Suche

## 1. Allgemeine Informationen
- **Name:** Suche / "Search the knowledge base"
- **Zweck (beobachtet):** Beantwortbare Passagen zu einer Frage finden, mit Beleg (Dokument,
  Sektion, Zeilen, Seite), Vertrauensurteil ("Answerability") und Filtern nach Produkt, Sprache,
  Lizenz und Modus.
- **Erreichbarkeit:** Nav "Search", CTA auf dem Dashboard, Deep-Link `/search?q=…`.
- **Erwartete Zielgruppe:** Fachexperten, die eine konkrete technische Frage beantworten wollen.
- **Tatsächlich beobachtete Funktionalität:**
  - Suchfeld (Enter und Button "Search" lösen die Suche aus).
  - Filterzeile: Product (18 Produkte), Language, License (8 Werte), Mode (Hybrid/Keyword/
    Vector/Deep), Results (1–20), "Apply filters", "Reset filters".
  - Hinweisbox "Start with a question" im Leerzustand.
  - Nach der Suche: Answerability-Banner, Block "Query transparency", Trefferkarten mit
    Dokumentkopf, Sektionspfad, Zeilenbereich, Seite, Chunk-Art, BM25-/Vektor-Rang, Score,
    Treffertext und Aktionen.
  - Aktionen pro Treffer: "Open cited passage", "Copy citation" (wechselt kurz zu "Copied"),
    "Open PDF page N" bzw. "Open source at line N".
  - Fehlerzustand "Search failed" mit "Retry".
  - Modus "Deep" erzwingt Passage-Rerank (Transparenz: "Passage rerank: reordered").

## 2. Erster Eindruck
- **Verständlichkeit:** Die Suchseite ist in 90 % der Fälle selbsterklärend: Frage eintippen,
  Enter, Treffer lesen. Die Filter sind optional und klar beschriftet.
- **Visuelle Hierarchie:** H1 → Suchfeld (prominent) → Filter (sekundär) → Answerability →
  Transparenz → Treffer. Das Suchfeld ist die stärkste Fläche – richtig priorisiert.
- **Orientierung:** URL enthält die komplette Suche (`q`, `product`, `top_k`, `mode`) – teilbar
  und per Zurück-Taste wiederherstellbar.
- **Informationsdichte:** Trefferkarten sind **sehr** dicht: 8 Textzeilen Metadaten vor dem
  eigentlichen Inhalt, teils 1.000+ Zeichen Fließtext pro Treffer, keine Collapse-Funktion.
- **Intuitivität:** Antwortbarkeit und Transparenz sind gute Ideen, aber in Fachsprache
  formuliert ("candidates 98", "identifier_absent", "BM25 #3", "score 2.155").

## 3. Was funktioniert gut?
- **Antwortbarkeit vor den Treffern:** Der Nutzer erfährt *vor* dem Lesen, ob die KB die Frage
  überhaupt beantworten kann – inklusive Begründung und Konfidenz. Das ist der wichtigste
  Vertrauensbaustein der Anwendung.
- **Query transparency:** Original, erweiterte Query, Rerank-Status und Truncation-Flag sind
  sichtbar. Nachvollziehbar, warum ein Treffer oben steht – zumindest für Experten.
- **Belegqualität:** Jeder Treffer nennt Sektionspfad, Zeilenbereich, Seite und Chunk-Art und
  bietet drei konsistente Aktionen (Passage, Zitat, Original).
- **Kontextabhängige Aktion:** PDF-Quellen zeigen "Open PDF page N", AsciiDoc-Quellen
  "Open source at line N". Kein sinnloser Link.
- **Zitatformat** `[268:L53-L69]` ist knapp, kopierbar und im Dokument-Leser erklärt.
- **Ladezustand** "Searching the index…" erscheint innerhalb von ~90 ms; Ergebnisse in ~0,7 s
  (Deep-Modus). Kein Layout-Sprung.
- **Filter wirken sofort nach "Apply filters"** und bleiben in der URL erhalten.
- **Fehlerzustand mit Retry:** Bei einem Serverfehler erscheint ein klar abgegrenzter Block mit
  "Search failed" und Wiederholen-Button.
- **Tastaturbedienung:** Suchfeld, Filter, Buttons sind per Tab erreichbar, Fokusring ist sichtbar.

## 4. Was funktioniert nicht?

### 4.1 Answerability widerspricht dem Trefferbild (kritisch)
- **Reproduktion A:** `?q=SELECT * FROM table` → Banner "**No reliable answer found in the
  knowledge base**", darunter "**Confidence 100 %** · candidates 105 · identifier_absent".
  Eine 100-%-Konfidenz unter einer Absage ist inhaltlich nicht vermittelbar
  (`../shots/34-answerability-contradiction.png`).
- **Reproduktion B:** Deutsche Frage "Wie starte ich ein DB2-Subsystem?" (Product = Db2 LUW)
  → Banner "No reliable answer found" (Confidence 14 %, low_coverage), **aber der Top-Treffer
  ist exakt die richtige Passage** ("db2start – Start Db2", vector #1, Score 2.099)
  (`../shots/05-search-german.png`). Der Nutzer wird von der richtigen Antwort weggewarnt.
- **Nebenbeobachtung:** Die Query-Erweiterung der deutschen Frage ergibt "starte DB2-Subsystem?"
  – ein Fragment, in dem "starte" nicht übersetzt wurde. Die UI erklärt nicht, dass Deutsch
  schlechter rankt als Englisch (Hinweis steht nur im Seitentext, nicht am Ergebnis).

### 4.2 Off-Corpus-Treffer werden nicht als "unwahrscheinlich" markiert
Bei "How do I bake sourdough bread at home?" liefert die Suche 8 Treffer (Home-Assistant-FAQ,
Docker-"Bake"), obwohl das Banner korrekt "No reliable answer" meldet. Die Treffer sehen
visuell identisch zu echten Treffern aus; nur der Score ist kleiner. Ein Nutzer kann die
irrelevanten Treffer nicht von belastbaren unterscheiden (`../shots/04-search-offcorpus.png`).

### 4.3 Produktfilter aus der URL wird nicht in das Formular übernommen
- **Reproduktion:** `/search?q=db2start&product=db2-luw` öffnen → die Anfrage geht mit
  `product=db2-luw` an den Server (gefilterte Treffer), **das Product-Select zeigt aber "Any
  product"** – auch nach 2,5 s nicht.
- **Folgefehler:** Ein Klick auf "Apply filters" entfernt `product=db2-luw` aus der URL, weil das
  leere Select die Quelle der Wahrheit ist. Der Filter verschwindet stillschweigend.
- **Reproduktion 2:** `/search?q=…&product=spring-batch` in einer neuen Sitzung → Select leer,
  Treffer ungefiltert sichtbar.

### 4.4 Modus "Deep" wird als "hybrid mode" ausgewiesen
Mode-Select = "Deep", Transparenzzeile = "hybrid mode · 8 returned of 43 matches", gleichzeitig
"Passage rerank: reordered". Drei Aussagen zum selben Vorgang, davon eine falsch beschriftet.

### 4.5 Ungültige Werte im Feld "Results" werden still ignoriert
- **0 eingeben + "Apply filters"** → nichts passiert, keine Meldung, keine Fehlermarkierung
  (`validationMessage` existiert nur im Browser, wird aber nicht angezeigt).
- **25 eingeben** (Maximum ist 20) → ebenfalls still ignoriert; die Trefferzahl bleibt 8.
- **Vergleich:** Im PDF-Viewer erscheint bei ungültiger Seite ein Sprechblasen-Hinweis
  ("Wert muss kleiner als oder gleich 1163 sein."). Dasselbe Problem wird an zwei Stellen
  unterschiedlich behandelt.

### 4.6 Keine Pagination, kein "mehr laden"
Die Transparenzzeile meldet "8 returned of 22 matches". Es gibt **keine** Möglichkeit, die
restlichen 14 Treffer zu sehen – außer man ändert manuell "Results" auf bis zu 20 und wendet die
Filter erneut an, wodurch eine sehr lange Einzelseite entsteht. Bei 20 Treffern ist die Seite
mehrere Bildschirme lang.

### 4.7 Operator-Query führt zu HTTP 500
`?q=AND OR NOT` → "Search failed / The request failed. See KB_HOME/logs/kb.log for details."
Der Fehler ist sichtbar und hat einen Retry-Button (gut), aber:
- eine reine Operator-Eingabe ist ein realistischer Nutzerfehler und sollte als
  "ungültige Suchanfrage" erklärt werden, nicht als Serverfehler;
- die Handlungsanweisung "See KB_HOME/logs/kb.log" ist für einen Browser-Nutzer nicht ausführbar.

### 4.8 Lange Treffer ohne Lesesteuerung
Ein Treffer kann fast eine Bildschirmhöhe füllen (z. B. db2start-Passage). Es gibt kein
"Aufklappen/Zuklappen", keine Hervorhebung der Query-Begriffe im Treffertext und keine
"ähnliche Passage"-Funktion. Bei 8–20 Treffern entsteht viel Scrollarbeit.

### 4.9 Zurück-Navigation verliert die Scrollposition
Suche mit 10 Treffern → 900 px scrollen → "Open document" → Browser-Zurück: URL und Trefferzahl
sind korrekt, aber die Seite steht wieder bei `scrollY = 0`. Der Nutzer muss die Stelle suchen.

### 4.10 Keine Statusansagen für Screenreader
Auf der Suchseite existiert **kein** `aria-live` und **kein** `role="status"`. Der Ladezustand,
das Ergebnis und die "Copied"-Bestätigung werden nicht angekündigt. Die leere
"Notifications"-Region der App hat kein `aria-live`.

## 5. Unklare Funktionalität
- **Score-Zahlen sind nicht vergleichbar:** Für "How do I start a DB2 subsystem?" zeigt der
  Top-Treffer `score 2.155`, für "db2start" derselbe Treffer `score 0.056`, im Deep-Modus
  `0.013`. Ohne Skala, Einheit oder Erklärung ist der Wert für Nutzer wertlos und wirkt
  widersprüchlich.
- **"candidates 98" vs. "22 matches"** – zwei verschiedene Zählungen ohne Definition.
- **"Truncated: yes"** – was wurde gekürzt (Query, Treffer, Kontext)? Keine Erklärung.
- **"Deep"** ist als eigener Modus gelistet, verhält sich laut UI aber wie Hybrid mit Rerank.
- **"License"-Filter** ist eine technische Lizenzkennung (`IBM_COPYRIGHT`, `APACHE2` vs.
  `APACHE-2.0` – zwei Schreibweisen derselben Lizenz). Für Endnutzer selten relevant, für
  Compliance wichtig – ohne Erklärung.
- **Deutsch als Suchsprache** ist im Filter wählbar, rankt aber messbar schlechter; der Hinweis
  steht nur im Seitentext.

## 6. Workflow-Analyse
- **Einstieg:** Suchfeld ist fokussierbar und sofort nutzbar; Placeholder zeigt ein Beispiel.
- **Erwarteter nächster Schritt:** Frage eingeben → Enter. Das funktioniert.
- **Tatsächlicher Ablauf:** Frage → Ladezustand → Answerability → Transparenz → Treffer →
  Beleg öffnen → zurück (Scrollposition verloren).
- **Unnötige Schritte:** Für mehr als 8 Treffer muss der Nutzer das Zahlenfeld ändern und
  "Apply filters" klicken, obwohl die Treffer bereits geladen sind ("22 matches" bekannt).
- **Fehlende Schritte:** Es gibt keinen Weg, eine Folgefrage zu stellen, die Antwort
  zusammenzufassen, oder einen Treffer als "hilfreich/nicht hilfreich" zu markieren.
- **Abbruchmöglichkeiten:** Query löschen, Filter zurücksetzen, Retry – vorhanden.
- **Feedback und Ergebnis:** Ladezustand, Fehlerzustand und "Copied" vorhanden; keine
  Screenreader-Ansage, kein globaler Toast.

## 7. UX/UI-Probleme
1. **Fachjargon im Hauptfluss:** "BM25 #3", "vector #1", "chunk 994559", "prose",
   "identifier_absent", "candidates", "score" – für Fachexperten nützlich, für alle anderen
   Rauschen. Es fehlt eine Umschaltung "einfach / detailliert".
2. **Keine visuelle Unterscheidung** zwischen belastbaren und schwachen Treffern.
3. **Filterzeile ist eng:** 5 Felder + 2 Aktionen in einer Reihe; "Hybrid (recommended)" wird
   bei 1280 px abgeschnitten ("Hybrid (recomme").
4. **"Apply filters" wirkt wie ein Pflichtschritt**, obwohl Filter auch automatisch wirken
   könnten; der Button suggeriert, dass Änderungen sonst verloren gehen (was für den
   URL-Produktfilter tatsächlich stimmt).
5. **Keine Suchhistorie, keine Vorschläge, kein Autocomplete** – bei 97.313 Chunks und 6.243
   Dokumenten fehlt jede Eingabeunterstützung.
6. **Trefferkarten wiederholen den Dokumentkopf** bei jedem Chunk desselben Dokuments.
7. **Keine Hervorhebung der Suchbegriffe** im Treffertext.

## 8. Ungenutzte Potenziale
- **Antwortzusammenfassung (RAG im engeren Sinn):** Die Anwendung liefert ausschließlich
  Passagen. Eine synthetisierte Antwort mit Quellenangaben („laut [102:L50748] …") wäre der
  naheliegendste Mehrwert – gerade weil die Belegdaten bereits perfekt vorliegen.
- **Konfidenz in Handlung übersetzen:** Statt "Confidence 62 %" ein Satz wie "Die KB enthält
  eine direkte Anleitung; die übrigen Treffer sind verwandt."
- **Schwache Treffer einklappen** ("3 weitere, vermutlich nicht relevant") statt sie gleichrangig
  zu zeigen.
- **Query-Vorschläge** aus Titel/Sektionen (z. B. beim Tippen von "db2start" → "db2start –
  Start Db2").
- **"In diesem Dokument suchen"** vom Treffer aus.
- **Deutsch→Englisch transparent machen:** "Ihre Frage wurde als … interpretiert" mit der
  Möglichkeit, die Übersetzung zu korrigieren.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| "No reliable answer" + "Confidence 100 %" | logischer Widerspruch | Konfidenz nur bei positiver Antwort zeigen; bei Absage Grund in Klartext ("Ihre Frage enthält nur Operatoren") | Vertrauen | P0 |
| Deutsche Frage, richtiger Top-Treffer, Absage-Banner | falsche Warnung | Antwortbarkeit und Ranking konsistent kalibrieren; Banner bei Top-Treffer mit hohem Vektorrang abschwächen ("eingeschränkt belegt") | korrekte Führung | P1 |
| Off-Corpus-Treffer gleichrangig | Irreführung | Treffer unterhalb der Antwortbarkeitsschwelle visuell dämpfen und gruppieren ("schwache Treffer") | schnelleres Verwerfen | P1 |
| `product` aus URL nicht im Select | Zustandsfehler | Filterzustand aus URL initialisieren, bevor Treffer gerendert werden | Deep-Links funktionieren | P1 |
| "Deep" zeigt "hybrid mode" | falsche Beschriftung | Modusnamen konsistent aus einer Quelle rendern | Klarheit | P2 |
| Results 0/25 still ignoriert | fehlendes Feedback | Inline-Validierung mit Bereichshinweis, konsistent zum PDF-Viewer | Fehler vermeidbar | P2 |
| 8 von 22 Treffern, keine Pagination | Information unerreichbar | "Weitere Treffer laden" oder echte Seitenzahlen | Vollständigkeit | P1 |
| Operator-Query → 500 | Serverfehler statt Nutzerhinweis | Query parsen und als `invalid_query` mit Tipp erklären | Robustheit | P1 |
| `KB_HOME/logs/kb.log` in Fehlermeldung | nicht handlungsfähig | nutzerfreundlicher Text + optionale technische Details (aufklappbar) | Selbsthilfe | P1 |
| Score ohne Skala | Zahlen nicht interpretierbar | Score entfernen oder als relative Rangfolge ("Treffer 1 von 8, Stärke: hoch") | Verständlichkeit | P2 |
| kein `aria-live` | Screenreader hören nichts | Statusregion für Laden/Ergebnis/Fehler/Kopieren | WCAG 4.1.3 | P1 |
| Zurück verliert Scrollposition | Orientierungsverlust | Scroll-Restoration pro Verlaufseintrag | Komfort | P2 |
| keine Hervorhebung | langsames Erfassen | Query-Begriffe im Treffer markieren | Lesegeschwindigkeit | P2 |
| keine Antwortgenerierung | RAG-Mehrwert ungenutzt | optionale "Antwort zusammenfassen"-Funktion mit Zitaten | Produktkern | P1 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 7/10 | Suche, Filter, Belege und Fehlerzustand funktionieren; Antwortbarkeit widerspricht dem Trefferbild, Produktfilter aus URL geht verloren, Operator-Query erzeugt 500. |
| Verständlichkeit | 6/10 | Gute Struktur, aber Fachjargon, nicht interpretierbare Scores und unklare Zählungen. |
| Usability | 7/10 | Schnell, tastaturbedienbar, klare Aktionen; keine Pagination, kein Collapse, keine Vorschläge, Scrollverlust. |
| Visuelles Design | 8/10 | Klar und ruhig; Filterzeile zu eng, abgeschnittene Select-Labels, sehr textlastige Treffer. |
| Fehlerbehandlung | 6/10 | Fehlerblock mit Retry vorhanden; Meldung verweist auf Serverlog, Validierungsfeedback inkonsistent, keine Live-Ansagen. |
| **Gesamtqualität** | **6,8/10** | Starke Retrieval-Transparenz, aber die zentrale Vertrauensaussage (Answerability) ist nicht verlässlich und mehrere Zustandsfehler sind reproduzierbar. |

## 11. Offene Fragen
- Ist die Answerability ein Hinweis oder ein Gate? Verhalten und Formulierung widersprechen sich.
- Soll "Deep" ein eigener Modus bleiben oder nur ein Rerank-Schalter sein?
- Warum ist `APACHE2` neben `APACHE-2.0` als eigener Lizenzwert gelistet?
- Ist die 500 bei Operator-Queries ein Einzelfall oder ein allgemeines Query-Parsing-Problem?
  (Nur dieser eine Fall wurde beobachtet.)

## 12. Screenshots und Belege

![Widerspruch zwischen Answerability und Trefferlage](../shots/34-answerability-contradiction.png)

- `../shots/01-search-empty.png` – Leerzustand mit Hinweisbox.
- `../shots/02-search-results.png` – Treffer mit Answerability, Transparenz, Belegen.
- `../shots/03-copy-citation.png` – "Copy citation" mit Zustandswechsel zu "Copied".
- `../shots/04-search-offcorpus.png` – Off-Corpus-Frage: Absage + 8 gleichrangige Treffer.
- `../shots/05-search-german.png` – deutsche Frage: Absage trotz korrektem Top-Treffer.
- `../shots/34-answerability-contradiction.png` – "No reliable answer" + "Confidence 100 %".
- `../shots/40-search-500.png` – Fehlerzustand mit Log-Verweis.
- `../shots/06-search-topk25.png` – ungültiger Results-Wert ohne Feedback.
- `../shots/07-search-deep.png` – Deep-Modus (Transparenzzeile "hybrid mode").
- `../shots/23-mobile-search.png` – 375 px: Filter und Treffer abgeschnitten.
- `../shots/29-tablet-search.png` – 768 px: Filterzeile bricht um.
- `../shots/54-search-springbatch.png` – Treffer einer Nicht-PDF-Quelle mit "Open source at line N".

# Dokumentliste

## 1. Allgemeine Informationen
- **Name:** "Documents"
- **Zweck (beobachtet):** Aktiven Korpus nach Produkt, Sprache und Quelle durchblättern und
  Dokumente öffnen.
- **Erreichbarkeit:** Nav "Documents", `/documents`, Deep-Link mit `?product=`, `?lang=`,
  `?source=`, `?page=`.
- **Erwartete Zielgruppe:** Nutzer, die ohne konkrete Frage stöbern oder ein Dokument suchen.
- **Tatsächlich beobachtete Funktionalität:**
  - Drei Filter (Product, Language, Source), die **sofort** beim Ändern angewendet werden
    (kein "Apply"-Button, im Gegensatz zur Suche).
  - "Clear filters"-Link.
  - Tabelle "Active documents": Titel (Link + Quell-URL), Produkt+Version, Sprache, Chunks,
    Quelle, Status.
  - Seitennavigation "Previous" / "Page 1 of 241 · 6025 entries" / "Next".
  - Leerzustand "No active documents – Adjust the filters or run an ingest from the admin console."

## 2. Erster Eindruck
- **Verständlichkeit:** Zweck und Filter sind klar. Die Tabelle ist auf den ersten Blick lesbar.
- **Visuelle Hierarchie:** Titel-Link dominant, Quell-URL sekundär – gute Gewichtung.
- **Orientierung:** Seite und Gesamtzahl sind sichtbar; Filter stehen in der URL.
- **Informationsdichte:** 25 Zeilen pro Seite, 241 Seiten. Ohne Suchfeld wird das Durchblättern
  zur Geduldsprobe.
- **Intuitivität:** Die Filterlogik (sofort anwenden) widerspricht der Suchseite
  ("Apply filters") – zwei Bedienmodelle für dieselbe Aufgabe.

## 3. Was funktioniert gut?
- **Sofortfilter:** Ändern des Produktfilters aktualisiert Liste und URL unmittelbar
  (`?product=cics` → "Page 1 of 1 · 8 entries"). Kein zusätzlicher Klick.
- **Klare Spalten:** Produkt+Version, Sprache, Chunk-Anzahl und Quelle sind genau die Attribute,
  die man zum Bewerten eines Dokuments braucht.
- **Statusbadge** ("ACTIVE") ist eindeutig.
- **Titel ist Link** auf das Dokument; die Quell-URL darunter hilft bei der Einordnung.
- **Deep-Links funktionieren:** `?page=241` zeigt die letzte Seite.

## 4. Was funktioniert nicht?
- **Keine Titelsuche.** Bei 6.025 Dokumenten ist das die wichtigste fehlende Funktion. Der
  Admin-Bereich hat ein Suchfeld (SCREEN-11), die öffentliche Liste nicht.
- **Keine Sortierung** (Titel, Produkt, Chunks, letzte Änderung). Die Reihenfolge wirkt
  alphabetisch – das ist nirgends gesagt.
- **Nur Previous/Next, kein Seitenzähler-Sprung.** Von Seite 1 zu Seite 120 sind 119 Klicks nötig.
- **Zahlen-Diskrepanz:** Dashboard meldet 6.243 Dokumente, die Liste "6025 entries". 218
  Dokumente sind nicht erklärt (vermutlich nicht-aktive, aber das steht nirgends).
- **0-Chunk-Dokumente werden nicht markiert.** In der Liste stehen Einträge mit `0` Chunks und
  Status ACTIVE (z. B. `heicko`, `maven-probe`), die beim Öffnen "This document has no readable
  sections" zeigen. Ein Warnhinweis fehlt.
- **Irreführender Leerzustand bei ungültiger Seite:** `/documents?page=999` zeigt "No active
  documents – Adjust the filters or run an ingest from the admin console." Obwohl 6.025
  Dokumente existieren. Der Nutzer wird zu einer falschen Diagnose und zu einer Admin-Aktion
  geleitet, die im Standardbetrieb nicht verfügbar ist (`../shots/31-documents-badpage.png`).
- **Horizontaler Overflow:** Bei 768 px ist die Seite **1.102 px** breit, bei 375 px ebenfalls –
  die Tabelle schiebt das gesamte Layout, inklusive Kopfbereich, aus dem Viewport
  (`../shots/24-mobile-documents.png`, `../shots/28-tablet-documents.png`).

## 5. Unklare Funktionalität
- **"Active documents"** – was ist mit den anderen 218? Die Zweckzeile sagt "Disabled and failed
  rows stay in the admin console" – das erklärt die Differenz nur indirekt.
- **"Chunks"** als Spalte: Warum sollte ein Endnutzer die Chunk-Anzahl kennen? Sie ist ein
  Qualitätsindikator (0 = nicht lesbar), wird aber nicht als solcher erklärt.
- **"Clear filters"** ist ein Link, "Apply filters" in der Suche ein Button – inkonsistent.
- **Seitenzahl in der URL** wird bei Filterwechsel zurückgesetzt? (Nicht systematisch geprüft.)

## 6. Workflow-Analyse
- **Einstieg:** Nav "Documents" oder Rückkehr aus einem Dokument ("All documents").
- **Erwarteter nächster Schritt:** Suchen/filtern → Zeile öffnen.
- **Tatsächlicher Ablauf:** Filtern (sofort) → blättern → Titel anklicken → Dokument.
- **Unnötige Schritte:** Blättern über bis zu 241 Seiten ohne Suche/Sortierung.
- **Fehlende Schritte:** Titel-Suche, Sortierung, Sprung zu Seite N, Filter "nur Dokumente mit
  0 Chunks" oder "seit 30 Tagen nicht aktualisiert".
- **Abbruchmöglichkeiten:** Filter löschen, Seite wechseln.
- **Feedback und Ergebnis:** Filter wirken sofort; kein Ladeindikator beim Filterwechsel
  beobachtet (Tabelle aktualisiert sich schnell).

## 7. UX/UI-Probleme
1. **Fehlende Suche** bei 6.025 Einträgen.
2. **Fehlende Sortierung** und keine sichtbare Sortierangabe.
3. **Unhandliche Pagination** (nur Previous/Next).
4. **Kein Hinweis auf problematische Dokumente** (0 Chunks).
5. **Falscher Leerzustand** bei ungültiger Seite.
6. **Tabelle erzwingt 1.102 px** und bricht das responsive Layout.
7. **Zwei Bedienmodelle** für Filter (sofort vs. "Apply") zwischen Suche und Liste.

## 8. Ungenutzte Potenziale
- **Korpusübersicht als Einstieg:** Produktkarten mit Dokument-/Chunk-Zahl ("IBM Db2 – 9
  Dokumente, 3.100 Chunks"), darunter die Tabelle.
- **"Zuletzt aktualisiert"-Sortierung** mit Altersampel.
- **Titel-Suche mit Fuzzy-Matching** ("db2start" findet "IBM Db2 V11.5: Command Reference").
- **Mehrfachauswahl** und Sammelaktionen (nur lesend: vergleichen, exportieren).
- **Chunk-Qualität** als Ampel (0 Chunks, sehr wenige Chunks).

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| kein Titelsuchfeld | 6.025 Dokumente unauffindbar | Suchfeld mit Live-Filter (wie im Admin) | Kernfunktion | P1 |
| 0-Chunk-Dokumente unmarkiert | Nutzer öffnet leere Dokumente | Badge "keine lesbaren Abschnitte" + Filter | Erwartungsmanagement | P2 |
| `?page=999` → "No active documents" | falsche Diagnose | "Seite existiert nicht" mit Link auf Seite 1 / letzte Seite | Korrektheit | P2 |
| 1.102 px bei 768 px | Layout bricht | Tabelle horizontal scrollbar machen (nur Tabelle) oder Spalten priorisieren | Responsive | P1 |
| keine Sortierung | unüberschaubar | Sortierung nach Titel/Produkt/Chunks/Änderung | Auffindbarkeit | P2 |
| nur Previous/Next | 241 Klicks | Seitenzahlen + "Springe zu Seite" | Effizienz | P2 |
| 6.243 vs. 6.025 | Widerspruch | Zählung im Kopf erklären ("6.025 aktiv von 6.243") | Vertrauen | P1 |
| unterschiedliche Filter-Interaktion | Lernaufwand | einheitlich: sofort anwenden oder überall "Apply" | Konsistenz | P3 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 6/10 | Filter und Pagination funktionieren; Suche und Sortierung fehlen, Leerzustand ist falsch, Zählung inkonsistent. |
| Verständlichkeit | 7/10 | Spalten und Filter sind klar; "Chunks" und die 218-Differenz nicht erklärt. |
| Usability | 5/10 | Ohne Suche/Sortierung bei 241 Seiten mühsam; Pagination antiquiert. |
| Visuelles Design | 7/10 | Aufgeräumte Tabelle; bricht auf Tablet/Telefon das gesamte Layout. |
| Fehlerbehandlung | 4/10 | Ungültige Seite erzeugt eine inhaltlich falsche Fehlermeldung mit unausführbarer Anweisung. |
| **Gesamtqualität** | **5,8/10** | Solide Tabelle, aber als Einstieg in 6.000 Dokumente ohne Suche und mit Layoutbruch nicht belastbar. |

## 11. Offene Fragen
- Sind die 218 fehlenden Dokumente deaktiviert, fehlgeschlagen oder gelöscht?
- Ist die Reihenfolge alphabetisch nach Titel? (Nicht systematisch geprüft.)
- Warum hat der Admin-Bereich eine Suche, die öffentliche Liste nicht?

## 12. Screenshots und Belege
- `../shots/08-documents.png` – Desktop-Ansicht mit Filtern und Tabelle.
- `../shots/24-mobile-documents.png` – 375 px: nur die Titelsäule sichtbar, Layout überbreit.
- `../shots/28-tablet-documents.png` – 768 px: 1.102 px breit.
- `../shots/31-documents-badpage.png` – `?page=999` mit irreführendem Leerzustand.

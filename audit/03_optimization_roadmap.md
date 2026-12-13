# Phase 5 – Priorisierung und Maßnahmenplan

**Prioritätenskala**
- **P0 – Kritisch:** blockiert die Nutzung oder verursacht gravierende inhaltliche Probleme.
- **P1 – Hoch:** deutliche Verbesserung von Benutzbarkeit oder Korrektheit.
- **P2 – Mittel:** sinnvolle Optimierung.
- **P3 – Niedrig:** kosmetisch oder optional.

Grundlage sind ausschließlich die in Phase 2/3 beobachteten Sachverhalte. IDs sind stabil und
werden in der Management Summary referenziert.

---

## 1. Gesamtübersicht

| ID | Bereich | Problem | Maßnahme | Priorität | Erwarteter Nutzen |
|---|---|---|---|---|---|
| UX-01 | Shell/Responsive | Bei 375/414 px ist die Seite 543–1.102 px breit; Burger und Theme liegen außerhalb des Viewports → keine Navigation | Layout ab 320 px auslegen; Header entkoppeln; Burger immer sichtbar; Tabellen in eigenen Scrollcontainer | **P0** | Telefonnutzung überhaupt möglich |
| UX-02 | Suche/Answerability | "No reliable answer" + "Confidence 100 %"; deutscher Treffer korrekt, Banner sagt Absage | Konfidenz nur bei positiver Aussage; Kalibrierung prüfen; Absage bei starkem Top-Treffer abschwächen | **P0** | Kernvertrauen wiederhergestellt |
| UX-03 | Fehlerseiten | Unbekannte Route liefert rohes JSON ohne Navigation | Gestaltete 404-Seite im App-Rahmen mit Suche/Quick-Links | P1 | Orientierung statt Defekt-Eindruck |
| UX-04 | Admin deaktiviert | `/admin` zeigt nur eine ENV-Anweisung, ohne Rückweg | App-Rahmen, zielgruppengerechte Erklärung, Rücklink | P1 | Keine Sackgasse |
| UX-05 | Suche/Filterzustand | `product` aus URL wird nicht ins Select übernommen; "Apply filters" verwirft ihn | Filterzustand aus URL initialisieren, bevor Treffer gerendert werden | P1 | Deep-Links und Filter funktionieren verlässlich |
| UX-06 | Suche/Pagination | 8 von 22 Treffern erreichbar, kein Nachladen | "Weitere Treffer laden" oder Seitenzahlen | P1 | Vollständige Ergebnisse |
| UX-07 | Suche/Fehler | Operator-Query "AND OR NOT" → HTTP 500 | Query validieren, `invalid_query` mit Tipp ausgeben | P1 | Robustheit, klare Führung |
| UX-08 | Suche/Fehlertext | "See KB_HOME/logs/kb.log" ist für Browser-Nutzer unausführbar | Nutzertext + aufklappbare technische Details/Kopierfunktion | P1 | Selbsthilfe |
| UX-09 | Dokumentliste | Keine Titelsuche bei 6.025 Dokumenten | Suchfeld mit Live-Filter + Sortierung | P1 | Dokumente auffindbar |
| UX-10 | Dokumentliste | `?page=999` → "No active documents" (falsche Diagnose) | Eigener Zustand "Seite existiert nicht" mit Navigation | P1 | Korrekte Führung |
| UX-11 | Dokumentleser | 1.163-Seiten-PDF hat 1 Sektion / 1 Outline-Eintrag | Sektionen aus PDF-Struktur ableiten; sonst klar kennzeichnen | P1 | Handbücher erschließbar |
| UX-12 | Dokumentleser | 434 Abbildungen am Seitenende (35.571 px) | Abbildungen kontextuell, Galerie einklappbar/ gruppiert | P1 | Lesbarkeit, Performance |
| UX-13 | Accessibility | Kein `aria-live`/`role=status` für Laden/Ergebnis/Fehler/Kopieren | Statusregion einführen und bespielen | P1 | WCAG 4.1.3, Screenreader |
| UX-14 | Admin/Jobs | Job-Historie zeigt nur 7 OPTIMIZE-Jobs; Ingest-Runs fehlen | Einheitliche Job-Liste mit Typ-/Statusfilter und Pagination | P1 | Betrieb nachvollziehbar |
| UX-15 | Admin/Quellen | "Disable"/"Ingest"/"Reset" ohne sichtbare Folgen/Bestätigung | Bestätigungsdialog mit Auswirkung | P1 | Fehlbedienung verhindert |
| UX-16 | Suche/Ergebnisdarstellung | Schwache/off-corpus Treffer sehen wie belastbare aus | Treffer unter Schwellwert dämpfen und gruppieren | P1 | Schnellere Bewertung |
| UX-17 | Suche/Sprache | Deutsche Frage liefert Absage trotz korrektem Treffer | Sprachhinweis am Feld; Übersetzung transparent machen | P1 | Weniger Fehlinterpretation |
| UX-18 | Dashboard | "Last ingest 221/221 chunks" vs. 97.313 Chunks | Label präzisieren (Quelle, Lauf) + Gesamtkorpus daneben | P1 | Keine Zweifel an Vollständigkeit |
| UX-19 | Dashboard/Dokumente | 6.243 vs. 6.025 Dokumente unerklärt | "6.025 aktiv von 6.243" anzeigen | P1 | Vertrauen in Zahlen |
| UX-20 | Suche/Modus | "Deep" wird als "hybrid mode" ausgewiesen | Modusbezeichnung aus einer Quelle rendern | P2 | Klarheit |
| UX-21 | Suche/Validierung | "Results 0/25" wird still ignoriert | Inline-Validierung wie im PDF-Viewer | P2 | Fehlbedienung vermeidbar |
| UX-22 | Suche/Transparenz | Score-Zahlen nicht vergleichbar (2.155 vs. 0.056) | Score entfernen oder als relative Stärke darstellen | P2 | Interpretierbarkeit |
| UX-23 | Suche/Komfort | Zurück-Navigation verliert Scrollposition | Scroll-Restoration pro Verlaufseintrag | P2 | Kein Suchen der Stelle |
| UX-24 | Suche/Lesen | Keine Hervorhebung der Suchbegriffe, kein Collapse | Markieren + "mehr anzeigen" | P2 | Schnelleres Erfassen |
| UX-25 | Dokumentleser | Rohmarkup (`xref:…`) im Fließtext | Makros rendern/entfernen | P1 | Lesbarkeit |
| UX-26 | Dokumentleser | Kein "im Dokument suchen", kein Rückweg zur Trefferliste | Dokumentsuche + kontextueller Rücklink | P2 | Effizienz |
| UX-27 | Dokumentleser | Technische Metadaten (`file://`, "2000 token budget", "PROSE") | In "Details" einklappen | P2 | Fokus auf Inhalt |
| UX-28 | PDF-Viewer | Keine Kapitelmarken/Thumbnails | PDF-Outline als Sprungliste | P2 | Schnelles Finden |
| UX-29 | Status | `chunks_by_kind [object Object]` | Objekt als Liste rendern | P1 | Korrektheit |
| UX-30 | Status | 44 ungruppierte Rohwerte, ISO-Zeitstempel, leere Werte | Gruppieren, lokalisieren, "–" für leer | P2 | Scanbarkeit |
| UX-31 | Admin-Übersicht | Zwei Job-Begriffe, doppelte Kennzahlen | Vereinheitlichen, Redundanz entfernen | P2 | Klarheit |
| UX-32 | Admin-Ranking | Geerbte effektive Werte nicht sichtbar | geerbte Werte neben "Inherit" anzeigen | P2 | Transparenz |
| UX-33 | Admin-Evaluation | 37 Eval-Sets als Dateinamen ohne Beschreibung | Gruppieren, Fragenzahl/Beschreibung anzeigen | P1 | Auswahl möglich |
| UX-34 | Admin-Optimizer | Feldreihenfolge widerspricht Hinweis; kein Anwenden-Schritt | Set → Produkt; Ergebnisvorschau + Bestätigung | P2 | Nachvollziehbarkeit |
| UX-35 | Admin-Import | Kein Format-/Warnhinweis | Format nennen, Warnblock, Manifest-Vorschau | P1 | Sicherheit |
| UX-36 | Admin-Backups | Keine Aufbewahrung, kein Download, kein Restore-Hinweis | Aufbewahrungsregel anzeigen, Download, Anleitung | P2 | Betriebssicherheit |
| UX-37 | Admin-Settings | Ranking-Parameter ohne Erklärung/Quelle | Tooltips + Herkunftsbadge | P2 | Verständnis |
| UX-38 | Shell/Theme | Kein Rückweg zu "System" | Dreistufig (System/Dark/Light) | P3 | Nutzererwartung |
| UX-39 | Shell | Favicon 404 auf jeder Seite | Favicon bereitstellen | P3 | Saubere Konsole |
| UX-40 | Global | Keine Hilfe/Glossar/About-Seite | Hilfe-Seite mit Begriffen, Zitierformat, Sprachhinweis | P2 | Selbstbedienung |
| UX-41 | Suche/Produkt | Keine Antwortgenerierung, keine Folgefrage, keine Vorschläge | Antwort-Ebene mit Zitaten + Vorschlägen | P1 | RAG-Mehrwert |
| UX-42 | Global | Kein Korpuskatalog für Endnutzer | Produkt-/Quellenübersicht öffentlich | P1 | Orientierung für Neueinsteiger |
| UX-43 | Admin-Jobs | UUID als Job-Identität, keine Filter | Sprechender Titel, Filter, Pagination | P2 | Auffindbarkeit |
| UX-44 | Admin-Dokumente | Kein Retry/Fehlerdetail, keine Pagination | Retry + Detail + Pagination | P2 | Betrieb |
| UX-45 | Quelltext-Viewer | Kein Blättern/Suchen im Quelltext | Fenster-Navigation + Suche | P2 | Effizienz |

---

## 2. Quick Wins (≤ 1 Tag, hoher Effekt)

| ID | Maßnahme | Aufwand | Wirkung |
|---|---|---|---|
| UX-27 | Technische Metadaten im Leser einklappen | S | Sofort ruhigere Leseansicht |
| UX-29 | `[object Object]` korrekt rendern | S | Sichtbarer Fehler verschwindet |
| UX-19 | Dokumentzählung erklären | S | Widerspruch beseitigt |
| UX-18 | "Last ingest"-Label präzisieren | S | Keine Fehlinterpretation |
| UX-20 | Modusbezeichnung korrigieren | S | Keine falsche Aussage |
| UX-21 | Validierung am Results-Feld | S | Kein stilles Ignorieren |
| UX-38 | Theme dreistufig | S | Erwartung erfüllt |
| UX-39 | Favicon | S | Keine Konsolenfehler |
| UX-08 | Fehlertext nutzerfreundlich | S | Selbsthilfe |
| UX-10 | Leerzustand der Dokumentliste korrigieren | S | Keine falsche Diagnose |
| UX-13 | `aria-live`-Region | S–M | WCAG 4.1.3 |
| UX-25 | AsciiDoc-Makros bereinigen | S–M | Lesbarkeit |
| UX-07 | Operator-Query als `invalid_query` behandeln | S–M | Kein 500, klare Führung |

## 3. UX-Verbesserungen (1–3 Tage)

| ID | Maßnahme |
|---|---|
| UX-16 | Schwache Treffer dämpfen/gruppieren |
| UX-22 | Score ersetzen oder erklären |
| UX-23 | Scroll-Restoration |
| UX-24 | Query-Hervorhebung + Collapse |
| UX-30 | Statusseite gruppieren/lokalisieren |
| UX-32 | Ranking-Werte sichtbar machen |
| UX-37 | Settings-Tooltips/Herkunft |
| UX-40 | Hilfe-/Glossarseite |
| UX-43 | Sprechende Job-Titel |
| UX-45 | Quelltext-Blättern |
| UX-17 | Sprachhinweis am Suchfeld + transparente Übersetzung |

## 4. Workflow-Optimierungen (3–10 Tage)

| ID | Maßnahme |
|---|---|
| UX-05 | Filterzustand aus URL |
| UX-06 | Treffer nachladen |
| UX-09 | Titelsuche + Sortierung in der Dokumentliste |
| UX-11 | PDF-Sektionen/Outline |
| UX-14 | Einheitliche Job-Historie |
| UX-15 | Bestätigungen für mutierende Aktionen |
| UX-26 | Dokumentsuche + Rückweg |
| UX-33 | Eval-Set-Bibliothek |
| UX-34 | Optimizer-Fluss |
| UX-35 | Import-Sicherheit |
| UX-36 | Backups: Aufbewahrung, Download, Restore-Anleitung |
| UX-42 | Öffentlicher Korpuskatalog |
| UX-44 | Admin-Dokumente: Retry/Detail/Pagination |

## 5. Größere Designänderungen (> 10 Tage)

| ID | Maßnahme |
|---|---|
| UX-01 | Responsive Shell (alle Masken, Tabellen, Admin) |
| UX-03/04 | Einheitliches Fehler-/Zustandssystem |
| UX-12 | Abbildungen kontextuell + Galerie |
| UX-28 | PDF-Navigation (Outline/Thumbnails) |
| UX-31 | Konsolidierung der Kennzahlenquellen |

## 6. Innovative Potenziale

| ID | Maßnahme | Begründung |
|---|---|---|
| UX-41 | Antwort-Ebene mit Zitaten, Streaming, Folgefragen | Der Name "RAG" verspricht Antworten; die Belegdaten sind bereits vorhanden. |
| – | Query-Vorschläge/Autocomplete aus Titeln und Sektionen | 97.313 Chunks ohne Eingabehilfe. |
| – | Feedback pro Treffer ("hilfreich/veraltet") | Ohne Rückkanal kein Lernen; Datenbank ist bereits vorhanden. |
| – | Zitat-Export (Markdown/BibTeX) | Zitieren außerhalb der App fehlt heute. |
| – | "Was kann diese KB?"-Assistent auf dem Dashboard | Orientierung für Neueinsteiger. |

---

## 7. Empfohlene Umsetzungsreihenfolge

1. **Welle 1 (P0):** UX-01 (Responsive Shell), UX-02 (Answerability-Konsistenz).
2. **Welle 2 (P1, Quick Wins):** UX-29, UX-19, UX-18, UX-20, UX-21, UX-13, UX-03, UX-04,
   UX-08, UX-10, UX-07.
3. **Welle 3 (P1, Kernfunktionen):** UX-05, UX-06, UX-09, UX-11, UX-12, UX-14, UX-15, UX-16,
   UX-17, UX-25, UX-33, UX-35, UX-42.
4. **Welle 4 (P2):** UX-22–UX-24, UX-26–UX-28, UX-30–UX-32, UX-34, UX-36, UX-37, UX-40,
   UX-43–UX-45.
5. **Welle 5 (Innovation):** UX-41 und die Potenziale aus Abschnitt 6.
6. **Laufend:** UX-38, UX-39 sowie Konsistenzpflege der Interaktionsmuster.

**Begründung der Reihenfolge:** Die P0-Punkte entscheiden, ob die Anwendung auf Telefonen
benutzbar ist und ob ihre zentrale Vertrauensaussage stimmt. Alles Weitere baut darauf auf, weil
UI-Verbesserungen auf einer falschen Antwortbarkeit oder einem unbenutzbaren Layout nicht
wirken.

---

## 8. Nicht empfohlene Maßnahmen (bewusst)

| Idee | Warum nicht |
|---|---|
| Komplettes Redesign der visuellen Sprache | Das Design ist konsistent und überdurchschnittlich; ein Redesign würde nur Risiko erzeugen. |
| Einführung eines UI-Frameworks | Die vorhandenen Muster funktionieren; ein Frameworkwechsel ist kein Nutzerproblem. |
| Score-Anzeige "schöner" formatieren | Das Problem ist die fehlende Vergleichbarkeit, nicht die Darstellung. |
| Weitere Kennzahlen auf dem Dashboard | Das Dashboard leidet an Redundanz, nicht an zu wenig Information. |

---

## 9. Erfolgsmessung (Vorschlag)

| Kennzahl | Ausgangswert (beobachtet) | Ziel |
|---|---|---|
| Dokumentbreite bei 375 px | 543 / 604 / 1.102 / 612 px | ≤ 375 px auf allen öffentlichen Seiten |
| Erreichbare Treffer bei 22 Matches | 8 | 22 (oder explizites Nachladen) |
| Widersprüchliche Answerability-Fälle | 2 von 8 getesteten Queries | 0 |
| Fehlerseiten mit App-Rahmen | 1 von 3 | 3 von 3 |
| Listen mit Suche/Filter | 1 von 4 (Admin-Dokumente) | 4 von 4 |
| `aria-live`-Regionen | 0 | ≥ 1, bespielt |
| Deep-Link-Filterkonsistenz | defekt | korrekt |

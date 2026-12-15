# Verbleibende Probleme und Einschränkungen

**Stand:** 2026-12-13
Diese Liste ist bewusst vollständig. Ein hoher Gesamtscore rechtfertigt nicht, offene Punkte zu
verschweigen.

---

## 1. Produktentscheidungen (nicht umgesetzt)

| ID | Offener Punkt | Warum offen | Risiko / Auswirkung |
|---|---|---|---|
| R-01 | **Keine Antwortgenerierung / kein LLM** (UX-41) | Das Produkt hat keinen Provider, keine Credentials und keine belastbare Evaluierung für generierte Antworten. Eine Attrappe wäre eine Vertrauenslücke. | Nutzer erhalten weiterhin Evidenz statt eines formulierten Texts. Der Name „RAG-MCP“ verspricht mehr, als die UI liefert. |
| R-02 | **Keine einheitliche Job-Historie** (UX-14) | Admin-Jobs und Batch-Ingest-Runs liegen in unterschiedlichen Modellen. Eine Zusammenführung wäre eine Schema-/API-Änderung. | Zwei Listen, zwei Begriffe; die UI erklärt den Unterschied jetzt, vereinheitlicht ihn aber nicht. |
| R-03 | **Keine Query-Vorschläge/Autocomplete/Suchhistorie** | Kein Index für Vorschläge, keine Datenschutzentscheidung für Historie. | Eingabe bleibt manuell; bei 97k Chunks fehlt Komfort. |
| R-04 | **Kein Feedback pro Treffer** | Kein Datenmodell, keine Betriebsroute. | Kein Lernsignal aus der Nutzung. |
| R-05 | **Kein Zitat-Export (BibTeX/Markdown)** | Außerhalb des Audit-P0/P1; Zitatformat bleibt intern. | Zitieren in Hausarbeiten/Tickets bleibt manuell. |
| R-06 | **Keine Highlighting/Collapse der Treffer** (UX-24) | Presentation-HTML nachträglich zu verändern würde die Evidenz angreifen. | Lange Treffer bleiben lang; Score ist immerhin eingeklappt. |
| R-07 | **Keine Suche im Dokument/Quelltext** (UX-26/45) | Fenster-Navigation ist vorhanden; eine echte Suche bräuchte Index/Streaming. | Man muss Zeilennummern kennen oder blättern. |

## 2. Technische Schulden und Datenabhängigkeiten

| ID | Offener Punkt | Ursache | Nächster Schritt |
|---|---|---|---|
| R-08 | **Altbestand ohne neue Parser-/Chunking-Ergebnisse** | `xref:`-Reste und einzelne fehlende Sektionen stammen aus Ingest-Läufen vor Parser-Fixes. Ein Rescan wurde nicht ausgeführt (Korpus unangetastet). | `--kb.full-rescan=true` in einem Wartungsfenster, danach `doctor` und `rebuild-index`; Chunking-Audit prüfen. |
| R-09 | **PDF-Reader-Seite weiterhin lang** | Ein Abschnitt mit vielen Chunks wird vollständig gerendert; die Figuren sind eingeklappt (14.613 px statt 35.571 px). | Chunk-Gruppierung/Sektionen-Paging im Reader; setzt Parser-/Sektionsdaten voraus. |
| R-10 | **PDF-Outline wird bei jedem Dokument lazily geparst** | Der Cache hält 64 Dokumente; ein Kaltstart öffnet die Datei. | Optional Vorab-Extraktion beim Ingest oder persistenter Outline-Cache. |
| R-11 | **Antwortbarkeit bleibt Heuristik** | Term-Coverage + Regeln; FPR 4,7 %, TPR 93,6 % (strict) auf dem Negativ-Set. | Weitere Kalibrierung, mehr Negativ-Probes, ggf. `calibrated`-Regel evaluieren. |
| R-12 | **Mehrprodukt-/widersprüchliche Fragen** | A8 (`CICS … in DB2`) wird als answerable gewertet, weil der CICS-Teil belegt ist. | Eigene Kategorie „ambiguous“ mit Produktdisambiguierung; benötigt Evaluierungsdaten. |
| R-13 | **Generische Wörter** | `COMMIT` allein wird als `query_too_generic` gewertet. Für CICS-Nutzer könnte das zu streng sein. | Produktspezifische Ausnahmen oder Klärungsfrage statt Absage. |
| R-14 | **Titelsuche nur Titel/URI** | Kein Titel-Feld im Lucene-Index; die Dokumentliste filtert SQL-seitig. | Optionaler Dokumentindex oder FTS über Titel + Heading. |
| R-15 | **Kein Backup-Download** | Backup ist ein Verzeichnis; ein ZIP-Download wäre ein neuer sicherheitsrelevanter Pfad. | Bewusste Designentscheidung; Restore-Anleitung dokumentiert. |
| R-16 | **Admin-Dokumente: max. 100 Zeilen, kein Retry** (UX-44) | `findRecent(limit=100)`; kein Paging/Retry-Endpunkt. | Repository-Paging und Retry-Aktion. |
| R-17 | **Ranking effektive Werte** (UX-32) | Die Profil-View liefert Overrides, nicht alle effektiven Werte je Feld. | Backend-Erweiterung der Ranking-View. |
| R-18 | **Eval-Set-Bibliothek** (UX-33) | Nur Dateinamen, keine Beschreibungen/Fragenzahlen. | Metadaten im Eval-Format oder Sidecar. |
| R-19 | **Import-Anwenden nicht getestet** | Ein vollständiger Import tauscht die Datenbank und braucht einen Neustart. Der Restore-Drill deckt den Swap-Mechanismus ab, nicht den Pending-Pfad. | Gezielter Drill in einem isolierten Haus mit Neustart. |
| R-20 | **Sitzungs-Timeout nicht abgewartet** | Logout/Redirect getestet, echter Ablauf nicht. | Konfigurierbaren Timeout in E2E setzen. |

## 3. Verifikationslücken

| ID | Lücke | Auswirkung | Empfehlung |
|---|---|---|---|
| V-01 | Kein echter Screenreader (NVDA/JAWS/VoiceOver) | WCAG 2.2 AA ist nicht vollständig nachgewiesen, nur automatisiert + Tastatur. | Manueller Screenreader-Durchlauf der Kernreisen. |
| V-02 | Kein echter 200-%-Browser-Zoom | Reflow bei 320 px ist strenger, ersetzt aber den Zoom-Test nicht. | Browser-Zoom-Test in CI oder manuell. |
| V-03 | Nur Chromium in Playwright | Firefox/WebKit ungetestet. | Projekte für Firefox/WebKit ergänzen. |
| V-04 | Keine korrupten PDFs / großen Uploads | Fehlerpfade nur teilweise belegt. | Fixtures für defekte PDFs und Upload-Limits. |
| V-05 | Keine Last-/Speicherprofile großer Listen | 6.025 Dokumente, 97k Chunks; die UI paginiert, aber Rendering unter Last wurde nicht profiliert. | Lighthouse/Playwright-Trace mit großem Korpus. |
| V-06 | Clipboard-Inhalt nicht gelesen | Nur die Ansage ist belegt. | Browser-Permission-Test mit Clipboard-Read. |

## 4. Bewusst nicht geändert

- Kein UI-Framework, keine neue Runtime-Abhängigkeit, kein Redesign der visuellen Sprache.
- Keine Änderung an Ingestion, Schema, Lucene-Ranking, MCP-Schema oder Sicherheitskonfiguration.
- Kein Commit, kein Push, kein Rescan des Produktivkorpus.

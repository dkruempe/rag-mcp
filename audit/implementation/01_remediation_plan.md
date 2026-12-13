# Phase 2 – Ursachenanalyse und Maßnahmenplan

**Grundlage:** `audit/README.md`, `00_overview.md`, `01_workflow_analysis.md`, `02_state_of_the_art.md`,
`03_optimization_roadmap.md`, alle 20 Einzelanalysen.
**Entscheidungsschlüssel:** ✅ implementiert · ◐ teilweise · ⏸ zurückgestellt · ✖ nicht sinnvoll.

Jeder Befund wurde einer Maßnahme zugeordnet. Keine Maßnahme ist stillschweigend entfallen; die
Begründung steht in der Spalte „Entscheidung“.

---

## 1. Auftragsgemeldete Befunde (P0/P1)

| ID | Befund | Ursache | Maßnahme | Entscheidung | Nachweis |
|---|---|---|---|---|---|
| P0-01 | Keine mobile Navigation, Überläufe 543–1102 px | `min-width:auto` in Flex-/Grid-Kontexten; Tabellen und lange Codes/URIs ohne Umbruch | Globale `min-width:0`-Regeln, Tabellen-Scrollcontainer, Umbruch für `code`/URIs, mobile Burger-Leiste, Touch-Ziele ≥ 44 px | ✅ | 176 Viewport-Messungen, 0 Überläufe; `responsive.spec.ts`, `admin-responsive.spec.ts` |
| P0-02 | „No reliable answer“ + 100 %; deutscher Treffer als unbeantwortbar | `identifier_absent`-Fehlklassifikation für SQL-Syntax; IDF-Anzeige unabhängig von der Entscheidung; fehlender globaler Alias `starte → start` | Generische-Query-Erkennung (`query_too_generic`), Confidence = Entscheidungsscore, `answerability_status`, Glossar-Aliase, UI zeigt Prozent nur bei positiver Aussage | ✅ | `AnswerabilityTest`, `SearchServiceTest`, Live-API-Fälle A1/A2/A10 |
| P1-01 | 404 liefert JSON | Filter kannte nur feste Routen | Fallback für unbekannte extension-lose GETs, Status 404, gestaltete `NotFoundPage` mit Suche/Links | ✅ | `FrontendRouteFilterTest`, `responsive.spec.ts`, Screenshot |
| P1-02 | Deaktivierter Admin ist Sackgasse | `RequireAdmin` ohne Shell/Rückweg | Shell + Erklärung + Dashboard/Search/Status; Loginformular wird nicht angeboten | ✅ | Live-Test auf isolierter Instanz, Screenshot |
| P1-03 | URL-Produktfilter wird verworfen | uncontrolled `defaultValue`, Optionen nach Fetch | Formular wird aus URL initialisiert und bei History-Wechsel synchronisiert; Apply baut URL aus State; unbekannte Werte bleiben sichtbar | ✅ | `search.spec.ts` „URL filters …“ |
| P1-04 | 8 von 22 Treffern | `offset` nicht im API/Client exponiert | `offset`-Parameter, URL `page`, First/Prev/Next/Last + Sprungfeld | ✅ | `search.spec.ts` Pagination; Live-Test |
| P1-05 | Große PDFs unerschließbar | Gespeicherte Sektionen aus altem Ingest; alle 434 Bilder gleichzeitig | Lazy Outline-Endpunkt aus Quelldatei (409 Bookmarks), Kapitel-Sprung, Slider, Figuren eingeklappt und in 24er-Schritten | ✅ | `pdf-status.spec.ts`, Messung 14.613 px statt 35.571 px |
| P1-06 | Keine Titelsuche | Repository filterte nur Quelle/Produkt/Sprache | `q`-Filter auf Titel/URI, Sortierung, Trefferzahl, `storedTotal` | ✅ | `search.spec.ts`, Live-API 1 Treffer „command reference“ |
| P1-07 | `[object Object]` | `String(value)` auf Objekten | Rekursiver Renderer für Objekte/Arrays, ISO-Zeitstempel, leere Werte, Gruppierung/Filter | ✅ | `pdf-status.spec.ts` Status-Test |
| P1-08 | Keine aria-live-Regionen | Nur Lade-/Fehlerrollen | Globale polite-Region, Copy-Ansage, Toast-`aria-live`, Fokus auf `main` | ✅ | `responsive.spec.ts`, Live-Test „Copied citation …“ |

---

## 2. Alle 45 Roadmap-Maßnahmen

| ID | Maßnahme | Entscheidung | Umsetzung / Begründung | Nachweis |
|---|---|---|---|---|
| UX-01 | Responsive Shell ab 320 px | ✅ | Zentrale Regeln, Burger immer erreichbar, Tabellen scrollen intern, Karten stapeln | 176 Messungen |
| UX-02 | Answerability-Konsistenz | ✅ | Statusmodell, generische Query, Entscheidungsscore, Glossar | Java + E2E + API |
| UX-03 | Gestaltete 404 | ✅ | Fallback + `NotFoundPage` mit Suche und Quick-Links | E2E |
| UX-04 | Admin-deaktiviert mit Rückweg | ✅ | Shell + Erklärung + drei Rückwege | Live-Test |
| UX-05 | Filterzustand aus URL | ✅ | State aus URL, Apply schreibt URL, History-synchron | E2E |
| UX-06 | Treffer-Pagination | ✅ | Offset/Page, Sprung, Zähler | E2E |
| UX-07 | Operator-Query als `invalid_query` | ✅ | 400 + verständlicher Hinweis + Tipp | Java/E2E |
| UX-08 | Log-Verweise im Nutzertext | ✅ | Nutzertext + Verweis auf Systemdiagnose; interner Pfad entfernt | Code + E2E |
| UX-09 | Titelsuche + Sortierung | ✅ | `q`, `sort=title_asc/title_desc/chunks_desc`, Live-Filter mit Debounce | E2E |
| UX-10 | Falscher Leerzustand bei `page=999` | ✅ | Eigener „Seite existiert nicht“-Zustand mit Sprung | E2E |
| UX-11 | PDF-Sektionen/Outline | ✅ | Quell-Bookmarks live, ohne erfundene Kapitel; Hinweis bei fehlenden Bookmarks | E2E |
| UX-12 | 434 Abbildungen | ✅ | `details` eingeklappt, 24 initial, lazy, Seitenlink | E2E + Messung |
| UX-13 | Live-Regionen | ✅ | Polite-Region + Copy/Toast/Fokus | E2E |
| UX-14 | Einheitliche Job-Historie | ◐ | Admin-Jobs mit Typ-/Status-/Textfilter und klarem Hinweis auf Dashboard-Ingest-Historie; eine gemeinsame Liste würde Backend-Schema ändern | Admin-E2E, Code |
| UX-15 | Bestätigung für mutierende Quellenaktionen | ◐ | Disable/Enable mit Wirkungsdialog; Ingest bleibt expliziter Wizard; Reset/Full-Rescan unverändert | Admin-E2E |
| UX-16 | Schwache Treffer dämpfen | ✅ | Warnblock + `is-weak`-Darstellung bei negativer Answerability | E2E |
| UX-17 | Sprachhinweis am Suchfeld | ✅ | Hinweis direkt unter dem Feld; Expansion transparent | Code/Screenshot |
| UX-18 | „Last ingest“-Label | ✅ | Lauf, Quelle und Korpusgröße getrennt erklärt | Code |
| UX-19 | 6.243 vs. 6.025 | ✅ | Dokumentliste zeigt aktiv/gespeichert; Dashboard zeigt aktive Quelle | API/UI |
| UX-20 | Deep als „hybrid“ | ✅ | Moduslabel aus angeforderter Betriebsart | Code |
| UX-21 | Results-Validierung | ✅ | Inline-Fehler, `aria-invalid`, Bereich 1–20 | Code |
| UX-22 | Nicht vergleichbare Scores | ✅ | Score aus der Hauptzeile entfernt, in „Ranking details“ | Code |
| UX-23 | Scroll-Restoration | ✅ | Verlaufseintrag-basierte Wiederherstellung | `RouteEffects` |
| UX-24 | Query-Hervorhebung/Collapse | ⏸ | Hervorhebung in vorgefertigtem Presentation-HTML wäre ein Eingriff in die Evidenz. Kollaps der Treffer ist ohne Chunk-Umbau riskant; zurückgestellt. | – |
| UX-25 | AsciiDoc-Rohmarkup | ⏸ | Parser ersetzt `xref` heute; Altbestand braucht `--kb.full-rescan=true` (nicht ausgeführt, Korpus unangetastet) | Analyse |
| UX-26 | Dokumentsuche + Rückweg | ◐ | „Back“, „Back to search“, Browser-Historie; Suche im Dokument nicht umgesetzt | Code |
| UX-27 | Technische Metadaten einklappen | ✅ | „Document details“ als `<details>` | Code |
| UX-28 | PDF-Outline/Thumbnails | ✅ | Outline ja; Thumbnails bewusst nicht (Speicher/Performance) | E2E |
| UX-29 | Objekt als Liste | ✅ | Rekursiver Renderer | E2E |
| UX-30 | Status gruppieren/lokalisieren | ✅ | Gruppen, Filter, Zeitstempel, „–“, Yes/No | E2E |
| UX-31 | Admin-Kennzahlen konsolidieren | ⏸ | Würde Dashboard/Admin/Status zusammenführen; kosmetisch, hohes Regressionsrisiko | – |
| UX-32 | Ranking effektive Werte | ⏸ | Benötigt Backend-Erweiterung der Profil-View; nicht Teil der P0/P1 | – |
| UX-33 | Eval-Set-Bibliothek | ⏸ | Datenmodell liefert nur Dateinamen; Beschreibungen/Fragenzahl müssten gepflegt werden | – |
| UX-34 | Optimizer-Fluss | ◐ | Bestehender Lauf-/Apply-Dialog bleibt; Feldreihenfolge nicht umgebaut | Admin-E2E |
| UX-35 | Import-Sicherheit | ✅ | ZIP-Format, Größe, Manifest-/Schema-Prüfung, Backup-Link, Warnblock | E2E |
| UX-36 | Backups: Aufbewahrung/Download | ◐ | Aufbewahrung + Restore-Befehl erklärt; Download-Endpunkt bewusst nicht neu gebaut | Code |
| UX-37 | Settings-Tooltips | ✅ | Herkunft und Wirkung der Ranking-Parameter | Code |
| UX-38 | Theme dreistufig | ✅ | System → Dunkel → Hell → System | E2E |
| UX-39 | Favicon | ✅ | Bestehendes SVG-Favicon; keine 404 im Test | Konsole |
| UX-40 | Hilfe/Glossar | ✅ | `/help` mit Workflow, Glossar, Tastatur | E2E/axe |
| UX-41 | Antwort-Ebene | ⏸ | Ohne LLM/Provider bewusst nicht erfunden; das Produkt liefert Evidenz und Zitate | `05_remaining_issues.md` |
| UX-42 | Öffentlicher Korpuskatalog | ◐ | Dashboard-Quellen + Help-Erklärung; Produktverteilung nicht aggregiert | Code |
| UX-43 | Sprechende Job-Titel/Filter | ◐ | Filter umgesetzt; UUID bleibt Identität | Admin-E2E |
| UX-44 | Admin-Dokumente Retry/Pagination | ⏸ | Repository liefert 100 Zeilen; Pagination/Retry wäre Backend-Erweiterung | – |
| UX-45 | Quelltext blättern/suchen | ◐ | Vor-/Zurück-Fenster; Suche im Quelltext nicht umgesetzt | Code |

---

## 3. Bewusst nicht umgesetzte Maßnahmen

| Maßnahme | Begründung |
|---|---|
| UX-24 Query-Hervorhebung | Die Treffer sind vorgerendertes HTML aus dem Ingest. Eine nachträgliche Hervorhebung müsste HTML parsen und die Evidenz verändern. Der Nutzen rechtfertigt das Risiko in dieser Runde nicht. |
| UX-31 Kennzahlenkonsolidierung | Reine Informationsarchitektur; die drei Ansichten sind konsistent und funktionieren. Kein Audit-P0/P1. |
| UX-32, UX-33, UX-44 | Benötigen neue Backend-Daten (effektive Rankingwerte, Eval-Metadaten, Admin-Pagination/Retry) und wären ohne Messung der Wirkung spekulativ. |
| UX-41 Antwortgenerierung | Es gibt kein Modell/keine Credentials im Produkt. Eine Attrappe wäre eine Vertrauenslücke. Die Belegdaten bleiben die Antwort. |
| Download einzelner Backups | Backup ist ein Verzeichnis mit Manifest; ein ZIP-Download wäre ein neuer, sicherheitsrelevanter Pfad. Restore-Anleitung und Verify decken den Betriebsbedarf. |
| Vollständiger Rescan | Der Korpus ist produktiv und darf nicht verändert werden. Parser-Fixes erreichen Altbestand erst mit `--kb.full-rescan=true`; als offener Punkt dokumentiert. |

---

## 4. Wellen und Reihenfolge

1. **Welle 1:** P0-01, P0-02 (Shell + Answerability).
2. **Welle 2:** P1-01…04, P1-06…08 (404, Admin, Filter, Pagination, Titelsuche, Status).
3. **Welle 3:** P1-05 (PDF-Outline, Figuren, Viewer).
4. **Welle 4:** Accessibility/Fokus/Live-Regionen, schwache Treffer, Details.
5. **Welle 5:** Help, Theme, Admin-Bestätigungen, Import/Backup/Settings, Job-Filter.

Nach jeder Welle: zielgerichtete Tests, danach die volle Suite; erst danach die nächste Welle.

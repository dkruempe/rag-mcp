# Status / Systemdiagnose

## 1. Allgemeine Informationen
- **Name:** "Knowledge base is ready" / Status
- **Zweck (beobachtet):** Laufzeitdiagnose für Betreiber: Zustand, Kennzahlen und ein
  vollständiger Schlüssel-Wert-Dump der internen Statuswerte.
- **Erreichbarkeit:** Nav "Status", CTA "System diagnostics" auf dem Dashboard.
- **Erwartete Zielgruppe:** Betreiber/Entwickler, nicht Fachexperten.
- **Tatsächlich beobachtete Funktionalität:**
  - Kopf mit Gesamturteil im H1 ("Knowledge base is ready"), Satz "No action required; Derby and
    Lucene are consistent.", Link "Back to dashboard".
  - Statuszeile "READY" + Zeitstempel + READY-Badge.
  - Acht Kennzahlkarten (Documents, Chunks, Indexed, Embedding, Failed documents,
    Embedding coverage, Queries, p95 latency).
  - Abschnitt "Details" mit **44** Schlüssel-Wert-Paaren.

## 2. Erster Eindruck
- **Verständlichkeit:** Der obere Teil ist vorbildlich: Das Urteil steht im H1, nicht nur in
  einem Badge. Ein Betreiber weiß nach einem Blick, dass alles läuft.
- **Visuelle Hierarchie:** Urteil → Kennzahlen → Details. Korrekt.
- **Orientierung:** Klar; Rückweg zum Dashboard vorhanden.
- **Informationsdichte:** Der Detailbereich ist eine reine Datenhalde – 44 Zeilen, alphabetisch
  sortiert, ohne Gruppierung.
- **Intuitivität:** Für Betreiber akzeptabel; für jeden anderen unverständlich.

## 3. Was funktioniert gut?
- **Urteil im H1** ("Knowledge base is ready") statt nur "Status" – gute Entscheidung.
- **Handlungsaussage** direkt darunter ("No action required; …").
- **Konsistente Kennzahlenkarten** wie auf dem Dashboard; p95-Latenz und Embedding-Coverage
  sind sofort erfassbar.
- **Kein toter Zustand:** Auch bei langsamer Datenlage erscheint ein Zeitstempel.
- **Responsive:** Die einzige öffentliche Seite, die bei 375 px **nicht** überläuft
  (`scrollWidth = 375`, `../shots/25-mobile-status.png`).

## 4. Was funktioniert nicht?
- **Rohdump als "Details":** 44 Schlüssel ohne Erklärung, Gruppierung oder Formatierung:
  `build_dirty true`, `ann_recall_ci_high 0`, `scheduler_last_started_at` (leer),
  `dedup_factor 1.001`, `ingest_schedule_cron` (leer), `next_run` (leer),
  `chunks_by_kind [object Object]`, `corpus_fingerprint 97313:6243:…` (64 Hex-Zeichen).
- **Renderingfehler:** `chunks_by_kind` wird als **`[object Object]`** angezeigt – ein sichtbarer
  Programmierfehler in der Oberfläche (`../shots/16-status.png`).
- **Rohdatenformate:** Zeitstempel als ISO-Strings (`2026-12-08T18:59:42.804125742Z`),
  Boolesche Werte als `true/false`, Zahlen ohne Tausendertrennung (`97313`), Deckungsgrad als
  `1` statt `100 %` – während die Karten darüber deutsche Formate nutzen (`6.243`).
- **Doppelte Informationen:** Dieselben Werte erscheinen als Karte **und** als Detailzeile
  (`documents`, `chunks`, `indexed_chunks`, `failed_documents`, `embedding_model` …).
- **Leere Schlüssel ohne Kennzeichnung:** `scheduler_last_started_at`, `next_run`,
  `last_ingest_error`, `ingest_schedule_cron` haben keinen Wert – keine "–"-Darstellung, keine
  Erklärung.
- **Semantik unklar:** `ann_recall not_checked` mit `ann_recall_ci_low 0` und
  `ann_recall_samples 0` – was heißt "nicht geprüft" für die Qualität?
- **Keine Filter/Suche/Copy** in der Detailtabelle.

## 5. Unklare Funktionalität
- **"build_dirty true"** – ist die Installation veraltet? Handlungsbedarf? Kein Hinweis.
- **"derby up"** – nur ein Wert, keine Version/Verbindungsinfo.
- **"lucene_segments 10"** – gut oder schlecht?
- **"dedup_factor 1.001"** – Bedeutung vollständig unklar.
- **"corpus_fingerprint"** – nützlich für Vergleiche, aber ohne Kontext (wofür?).
- **"ann_recall"** – eine Qualitätskennzahl ohne Skala.

## 6. Workflow-Analyse
- **Einstieg:** Dashboard → "System diagnostics" oder Nav "Status".
- **Erwarteter nächster Schritt:** Prüfen, ob Handlungsbedarf besteht; bei Problemen Details
  lesen.
- **Tatsächlicher Ablauf:** Kopf lesen (Urteil) → Kennzahlen scannen → Details überfliegen →
  zurück.
- **Unnötige Schritte:** Scrollen durch 44 ungruppierte Zeilen.
- **Fehlende Schritte:** Gruppierung (Build, Datenbank, Index, Scheduler, Qualität), Filter
  "nur Auffälligkeiten", Kopieren einzelner Werte, Download als JSON.
- **Abbruchmöglichkeiten:** "Back to dashboard", Nav.
- **Feedback und Ergebnis:** Statisch; kein Auto-Refresh beobachtet (Zeitstempel bleibt stehen,
  bis die Seite neu geladen wird).

## 7. UX/UI-Probleme
1. **`[object Object]`** – sichtbarer Fehler.
2. **Keine Gruppierung** der Details.
3. **Formatmix** (ISO-Zeitstempel vs. deutsche Kartenformate).
4. **Leere Werte** ohne Platzhalter.
5. **Redundanz** zwischen Karten und Details.
6. **Keine Hervorhebung von Auffälligkeiten** (z. B. `build_dirty`, `ann_recall not_checked`).
7. **Mobile**: einzige responsive Seite – gut, aber die lange Liste bleibt mühsam.

## 8. Ungenutzte Potenziale
- **Ampel pro Bereich** (Build, DB, Index, Scheduler, Qualität) statt einer Liste.
- **"Nur Abweichungen anzeigen"** als Standard für Betreiber.
- **Handlungsempfehlungen** direkt an Auffälligkeiten ("build_dirty: Neustart mit neuem Build").
- **Verlauf:** p95/p50 über Zeit, letzte Doctor-Läufe.
- **Copy/Export** der Diagnose für Support-Tickets.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| `chunks_by_kind [object Object]` | Darstellungsfehler | Objekt als Liste/Badges rendern | Korrektheit | P1 |
| 44 ungruppierte Zeilen | unlesbar | Gruppen "Build/Datenbank/Index/Scheduler/Qualität" mit Überschriften | Scanbarkeit | P2 |
| ISO-Zeitstempel, `1` statt `100 %` | Formatmix | einheitlich lokalisierte Formate | Lesbarkeit | P2 |
| leere Werte | unklar | "–" und ggf. "nicht konfiguriert" | Klarheit | P3 |
| `build_dirty`, `ann_recall not_checked` | keine Handlungsableitung | Warn-Badge + Empfehlung | Betriebssicherheit | P2 |
| keine Filter | langes Scrollen | "Nur Auffälligkeiten" | Effizienz | P3 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 8/10 | Alle Werte werden geliefert; ein Wert wird falsch gerendert. |
| Verständlichkeit | 5/10 | Oberer Teil exzellent, Detailbereich nur für Entwickler deutbar. |
| Usability | 6/10 | Schnell erfasst, aber 44 Zeilen ohne Gruppierung/Filter. |
| Visuelles Design | 7/10 | Klarer Kopf, saubere Karten; Detailbereich wirkt wie ein Debug-Output. |
| Fehlerbehandlung | 8/10 | Urteil und Handlungsempfehlung im Klartext; ein Renderfehler. |
| **Gesamtqualität** | **6,6/10** | Gute Diagnose-Spitze, unfertiger Detailbereich. |

## 11. Offene Fragen
- Ist `[object Object]` ein reiner Darstellungsfehler oder fehlt die Aufschlüsselung ganz?
- Soll die Seite automatisch aktualisieren?
- Für wen ist `build_dirty` gedacht – und welche Aktion folgt daraus?

## 12. Screenshots und Belege
- `../shots/16-status.png` – Gesamtansicht inkl. `[object Object]`.
- `../shots/25-mobile-status.png` – 375 px, einzige responsive öffentliche Seite.

# Admin-Jobs und Job-Detail

## 1. Allgemeine Informationen
- **Name:** "Jobs" / Job-Detail
- **Zweck (beobachtet):** Ingestion-, Index-, Backup- und Evaluations-Jobs starten, beobachten,
  wiederholen und Details einsehen.
- **Erreichbarkeit:** `/admin/jobs`, Sidebar "Jobs", "All jobs" (Übersicht/Dashboard),
  `/admin/jobs/{uuid}`.
- **Erwartete Zielgruppe:** Betreiber.
- **Tatsächlich beobachtete Funktionalität:**
  - Tabelle "Admin jobs": Type, UUID (als Link), Status, Progress, Started, Message, Action.
  - 7 Zeilen, alle Typ "OPTIMIZE", Status COMPLETED/FAILED, Fortschritt "30/30 (100 %)".
  - Fehlermeldung eines Jobs im Klartext ("Baseline fails the policy gates: table term rate
    0.000 < 0.80").
  - Job-Detail: Job-ID als H1, "Started by admin", Status (Finished/FAILED), CREATED/STARTED/
    FINISHED, PROGRESS (0 %, 0/0 items), RATE, ETA, Fehlertext, "Run again",
    "Stored job parameters", Hinweisbox "Job failed" mit Handlungsempfehlung.

## 2. Erster Eindruck
- **Verständlichkeit:** Liste und Detail sind strukturell klar; die Inhalte sind jedoch stark
  technisch (UUIDs, Policy-Gates).
- **Visuelle Hierarchie:** Tabelle mit 7 Spalten; die UUID ist das visuell zweitwichtigste
  Element – eigentlich eine interne ID.
- **Orientierung:** "All jobs" im Detail, Sidebar aktiv.
- **Informationsdichte:** In der Liste angemessen, im Detail gut portioniert (Kennzahlen als
  Blöcke).
- **Intuitivität:** "Details" pro Zeile ist selbsterklärend; die UUIDs erschweren das
  Wiedererkennen.

## 3. Was funktioniert gut?
- **Job-Detail ist vollständig:** Zeitstempel (erstellt/gestartet/beendet), Fortschritt, Rate,
  ETA und Fehlertext an einer Stelle (`../shots/43-admin-job-detail.png`).
- **Fehler wird erklärt, nicht versteckt:** Der Grund steht in der Liste **und** im Detail.
- **"Stored job parameters"** als aufklappbarer Bereich – gute Trennung von Ergebnis und
  technischem Input.
- **"Run again"** ist der naheliegende nächste Schritt und direkt sichtbar.
- **Handlungsempfehlung** im Fehlerfall ("Open the detail and KB_HOME/logs/kb.log, fix the cause,
  then run it again. Do not restart serve while an index or embedding step is still active.").
- **Statusbadges** (COMPLETED/FAILED) sind farblich unterscheidbar.

## 4. Was funktioniert nicht?
- **Nur 7 Jobs sichtbar, alle vom Typ OPTIMIZE**, keine Pagination, kein Filter, keine Suche.
  Die auf dem Dashboard gezeigten Ingest-Runs (7605, 7505, …) fehlen vollständig. Ein Betreiber,
  der einen fehlgeschlagenen **Ingest** sucht, findet ihn hier nicht.
- **UUIDs als primäre Identifikation** ("1a829ae5-f7ad-4fd0-8123-9724f0dd01c9"), umbrochen über
  drei Zeilen. Menschen erkennen Jobs an Zweck, Quelle und Zeit – nicht an UUIDs.
- **Kein Job-Typ-Filter** und keine Statusfilter (nur FAILED ist farblich auffällig).
- **PROGRESS "0 % / 0 / 0 items"** bei einem fehlgeschlagenen Job – inkonsistent zu "30/30" in
  der Liste, ohne Erklärung.
- **"ETA –" und "RATE –"** ohne Bedeutungserklärung.
- **Handlungsempfehlung verweist auf eine Logdatei** (`KB_HOME/logs/kb.log`) – im Browser nicht
  erreichbar.
- **"Stored job parameters ×"** – das × sieht wie ein Schließen-Symbol aus, ist aber vermutlich
  ein Aufklapp-Indikator; unklar.

## 5. Unklare Funktionalität
- **Policy-Gates:** "table term rate 0.000 < 0.80" ist ohne Kenntnis der Policy nicht
  interpretierbar.
- **"Started by admin"** – gibt es andere Auslöser (Scheduler, CLI)?
- **"Run again"**: mit denselben Parametern? Wird das angezeigt?
- **Warum fehlen Ingest-Jobs?** Sind das andere Job-Objekte (Batch vs. Admin-Job)?

## 6. Workflow-Analyse
- **Einstieg:** Sidebar "Jobs" oder "All jobs".
- **Erwarteter nächster Schritt:** Fehlgeschlagenen Job finden → Ursache lesen → erneut starten.
- **Tatsächlicher Ablauf:** Liste (7 Zeilen) → "Details" → Ursache → "Run again".
- **Unnötige Schritte:** Keine Filter bedeutet: bei mehr Jobs müsste man suchen/scrollen.
- **Fehlende Schritte:** Filter nach Typ/Status/Quelle/Zeitraum; Suche; Verlinkung zu den
  betroffenen Dokumenten.
- **Abbruchmöglichkeiten:** Zurück zur Liste; laufende Jobs nicht abbrechbar (kein Stop sichtbar).
- **Feedback und Ergebnis:** Status und Fehler sind eindeutig; Fortschritt bei laufenden Jobs
  nicht beobachtet (kein Job gestartet).

## 7. UX/UI-Probleme
1. **UUID-Dominanz** statt sprechender Job-Bezeichnung.
2. **Fehlende Filter/Pagination.**
3. **Unvollständige Job-Historie** (nur ein Typ).
4. **Inkonsistente Fortschrittsangaben** (30/30 vs. 0/0).
5. **Log-Datei als einzige Fehlerdiagnose.**
6. **Alphabetisch wirkende Spaltenreihenfolge** (Type, Status, Progress, Started, Message,
   Action) – "Started" sollte vor "Progress" stehen.

## 8. Ungenutzte Potenziale
- **Job-Liste als Timeline** mit Quelle, Dauer, Ergebnis und direktem Fehler-Snippet.
- **Filter "nur fehlgeschlagene"** als Standard-Ansicht für Betreiber.
- **Job-Verknüpfung** zu betroffenen Dokumenten/Chunks.
- **Wiederholen mit geänderten Parametern** (z. B. andere Quelle) aus dem Detail.
- **Benachrichtigung** bei fehlgeschlagenen Jobs (Badge in der Sidebar).

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| nur 7 OPTIMIZE-Jobs, keine Ingest-Runs | Historie unvollständig | alle Job-Typen in einer Liste, Filter nach Typ | Auffindbarkeit | P1 |
| UUID als Titel | schwer wiedererkennbar | sprechender Titel ("Ingest spring-boot-docs, 8.12. 19:59"), UUID sekundär | Orientierung | P2 |
| keine Filter/Pagination | Skalierung fehlt | Status-/Typ-/Zeitfilter + "mehr laden" | Effizienz | P1 |
| 0/0 items vs. 30/30 | Inkonsistenz | Fortschritt einheitlich berechnen/anzeigen | Vertrauen | P2 |
| Logdatei-Verweis | nicht handlungsfähig | Fehler-Snippet + "Details kopieren" | Selbsthilfe | P1 |
| "×" bei Stored job parameters | missverständlich | Chevron/„Anzeigen" | Klarheit | P3 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 6/10 | Detailseite funktioniert vollständig; Liste ist unvollständig und ungefiltert. |
| Verständlichkeit | 6/10 | Klare Struktur, technische Sprache und UUIDs erschweren die Einordnung. |
| Usability | 5/10 | Ohne Filter/Pagination nicht skalierbar; kein Stop für laufende Jobs. |
| Visuelles Design | 7/10 | Aufgeräumte Tabelle, gute Statusfarben; UUID-Umbruch hässlich. |
| Fehlerbehandlung | 7/10 | Fehler wird erklärt, aber die Behebung verweist auf Serverlogs. |
| **Gesamtqualität** | **6,2/10** | Gute Detailtiefe, schwache Übersicht. |

## 11. Offene Fragen
- Warum erscheinen Ingest-Runs nicht in dieser Liste?
- Gibt es eine Job-Historie jenseits der 7 Einträge (API/CLI)?
- Ist "Run again" idempotent?

## 12. Screenshots und Belege
- `../shots/41-admin-jobs.png` – Job-Liste.
- `../shots/43-admin-job-detail.png` – Detail eines fehlgeschlagenen Jobs.

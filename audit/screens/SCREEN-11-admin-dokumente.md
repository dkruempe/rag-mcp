# Admin-Dokumente

## 1. Allgemeine Informationen
- **Name:** "Documents" (Admin)
- **Zweck (beobachtet):** Dokumente aktivieren/deaktivieren und ihren Ingest-Status einsehen.
- **Erreichbarkeit:** `/admin/documents`, Sidebar "Documents".
- **Erwartete Zielgruppe:** Betreiber.
- **Tatsächlich beobachtete Funktionalität:**
  - Suchfeld, Statusfilter (All statuses, ACTIVE, DISABLED, FAILED, PENDING, DELETED),
    Button "Apply".
  - Tabelle: Document (Titel + Pfad), Product, Status, Source, Updated, Action (Disable).
  - Standardansicht zeigt ACTIVE-Dokumente (u. a. Spring-Boot-How-to-Seiten) und endet mit
    "100 documents shown (limit 100)".

## 2. Erster Eindruck
- **Verständlichkeit:** Klar; Suchfeld **und** Statusfilter an einer Stelle – genau das, was in
  der öffentlichen Dokumentliste fehlt.
- **Visuelle Hierarchie:** Filterzeile → Tabelle. Gut.
- **Orientierung:** Sidebar aktiv; Kontext "Admin · Documents".
- **Informationsdichte:** Angemessen.
- **Intuitivität:** "Disable" pro Zeile ist eindeutig – die Folgen sind es nicht.

## 3. Was funktioniert gut?
- **Suche + Statusfilter** sind vorhanden und werden explizit angewendet ("Apply").
- **Das Anzeigelimit wird offen kommuniziert** ("100 documents shown (limit 100)") – ehrlicher
  als eine stillschweigend abgeschnittene Liste.
- **Statuswerte sind vollständig** (inkl. FAILED, PENDING, DELETED) – der Betreiber sieht alle
  Zustände, nicht nur die aktiven.
- **Pfad unter dem Titel** erleichtert die Identifikation.
- **Updated-Spalte** zeigt Aktualität.

## 4. Was funktioniert nicht?
- **"Disable" ohne sichtbare Konsequenz** (Wird das Dokument aus Suche/Index entfernt? Bleibt es
  im Korpus?). Keine Bestätigung, keine Folgenbeschreibung.
- **Kein Weg über die ersten 100 Zeilen hinaus:** Die Tabelle endet mit "100 documents shown
  (limit 100)" und bietet kein Blättern; ohne passende Suche sind die übrigen Dokumente nicht
  erreichbar.
- **Sortierung fehlt** (Updated wäre wichtig).
- **Suche ohne Trefferzahl** – der Nutzer weiß nicht, wie viele Treffer es gibt.
- **Statusfilter erst nach "Apply" wirksam**, während die öffentliche Liste sofort filtert –
  wieder zwei Modelle.

## 5. Unklare Funktionalität
- **"DELETED"** als Status: Was bedeutet er (Soft-Delete, wiederherstellbar)?
- **"FAILED"**: Was ist zu tun? Gibt es einen Retry?
- **"Updated"** – Ingest-Zeit oder Dateiänderung?

## 6. Workflow-Analyse
- **Einstieg:** Sidebar "Documents".
- **Erwarteter nächster Schritt:** Problemdokument finden (FAILED) → behandeln.
- **Tatsächlicher Ablauf:** Status filtern → "Apply" → Zeile prüfen → "Disable".
- **Unnötige Schritte:** "Apply" nach jeder Filteränderung.
- **Fehlende Schritte:** Retry für FAILED, Detailansicht pro Dokument, Massenaktion.
- **Abbruchmöglichkeiten:** Filter zurücksetzen.
- **Feedback und Ergebnis:** Nicht ausgeführt (keine Mutation); daher unbekannt.

## 7. UX/UI-Probleme
1. **Gefährliche Aktion "Disable"** ohne Sicherung.
2. **Kein Blättern jenseits der ersten 100 Treffer.**
3. **Keine Sortierung.**
4. **Kein Retry für fehlgeschlagene Dokumente.**
5. **Zwei Filter-Bedienmodelle** (Apply vs. sofort).

## 8. Ungenutzte Potenziale
- **Fehlerdetails pro Dokument** ("Warum FAILED?").
- **Massen-Retry** für FAILED.
- **"Zuletzt geändert" als Standardsortierung.**
- **Vorschau** des Chunkings ("So wird das Dokument zerlegt").

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| Disable ohne Folgen | Risiko | Bestätigungsdialog mit Auswirkung | Sicherheit | P1 |
| Limit 100 ohne Blättern | Rest nicht erreichbar | Trefferzahl + Blättern oder "mehr laden" | Vollständigkeit | P2 |
| kein Retry | Fehler bleiben | Aktion "Erneut versuchen" | Betrieb | P2 |
| kein Fehlerdetail | Ursache unklar | Detailseite je Dokument | Diagnose | P2 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 7/10 | Suche und Statusfilter vorhanden; kein Blättern über 100 hinaus, kein Retry. |
| Verständlichkeit | 7/10 | Klare Tabelle; Statusbedeutungen offen. |
| Usability | 6/10 | Ohne Blättern/Sortierung und ohne Absicherung. |
| Visuelles Design | 7/10 | Aufgeräumt, konsistent mit dem Admin-Design. |
| Fehlerbehandlung | 5/10 | Kein Retry, keine Fehlerdetails, keine Bestätigung. |
| **Gesamtqualität** | **6,5/10** | Zweckmäßig und ehrlich beim Limit, aber unvollständig für den Betrieb. |

## 11. Offene Fragen
- Wie erreicht man Dokument 101 ff.?
- Was passiert mit einem deaktivierten Dokument im Index?
- Gibt es eine Dokument-Detailseite im Admin?

## 12. Screenshots und Belege
- `../shots/50-admin-documents.png` – Admin-Dokumentliste mit Suche und Statusfilter.

# Admin-Übersicht ("Operations")

## 1. Allgemeine Informationen
- **Name:** Admin → Overview / "Operations"
- **Zweck (beobachtet):** Einstieg in die Administration: Laufzeitstatus, Kennzahlen, Job starten,
  letzte Jobs und Quellen.
- **Erreichbarkeit:** `/admin` (nach Login), Sidebar "Overview".
- **Erwartete Zielgruppe:** Betreiber.
- **Tatsächlich beobachtete Funktionalität:**
  - Sidebar mit vier Gruppen (Operate/Data/Quality/System), Login-Info, "Sign out",
    "Back to knowledge base".
  - Kopf "Operations" mit zwei Aktionen: "Add a source", "Evaluation Lab".
  - Statuskarte mit "Stats 35 s old" (Tooltip vorhanden).
  - Sechs Kennzahlkarten (Documents, Chunks, Indexed, Embedding, Failed, Coverage).
  - Panel "Start a job": Operation (8 Optionen), Source (22 Quellen), "Full rescan" (Checkbox
    mit Erklärung), Button "Start job".
  - Panel "Active and recent jobs" mit Link "All jobs".
  - Tabelle "Sources" (22 Zeilen) mit "Manage sources".

## 2. Erster Eindruck
- **Verständlichkeit:** Die Zweckzeile ist präzise. Die Struktur (Status → Job → Verlauf →
  Quellen) entspricht dem Arbeitsablauf eines Betreibers.
- **Visuelle Hierarchie:** Klar; Sidebar links, Inhalt rechts. Auf Desktop gut.
- **Orientierung:** Sidebar markiert die aktive Seite; "Back to knowledge base" ist vorhanden.
- **Informationsdichte:** Hoch, aber in sinnvolle Blöcke geteilt.
- **Intuitivität:** "Start a job" ist selbsterklärend, sobald man die Optionen kennt.

## 3. Was funktioniert gut?
- **Kontextabhängiges Formular:** Bei "Create a backup" verschwindet das Source-Feld; bei
  "Ingest a source" bleibt es. Keine irrelevanten Eingaben (`../shots/52-admin-start-job-backup.png`).
- **Erklärung statt Annahme:** "Full rescan – Re-parse and re-chunk instead of reusing stored
  bytes." erklärt die teuerste Option korrekt.
- **Sicherheits-/Betriebshinweis** in der Sidebar ("Mutating actions are audited and run one at a
  time.") und im Job-Panel ("Running jobs block other mutating jobs.").
- **Statusfrische transparent** ("Stats 35 s old" mit Tooltip).
- **Klare Gruppierung** der Sidebar nach Aufgabe, nicht nach Technik.
- **Sticky Sidebar** auf dem Desktop: Beim Scrollen durch die lange Quellentabelle bleibt die
  Navigation sichtbar.
- **Konsistente Kennzahlen** mit dem öffentlichen Dashboard.

## 4. Was funktioniert nicht?
- **"Add a source" und "Evaluation Lab"** stehen als zwei gleichrangige Buttons im Kopf; "Add a
  source" ist eine Datenänderung, "Evaluation Lab" eine Navigation. Sie wirken wie ein
  Aktionspaar, obwohl sie unterschiedliche Dinge tun.
- **Job-Verlauf ist abgeschnitten:** Das Panel zeigt nur die letzten OPTIMIZE-Jobs (7 Zeilen) und
  keinen Ingest-Lauf – obwohl das Dashboard "Recent ingestion runs" mit anderen IDs (7605, 7505 …)
  zeigt. Zwei verschiedene Job-Begriffe ohne Erklärung.
- **"Sources"-Tabelle ohne Sortierung** (wie auf dem Dashboard).
- **Mobile:** Die Sidebar nimmt den gesamten ersten Bildschirm ein; der Inhalt beginnt erst
  darunter (`../shots/53-admin-mobile.png`). Kein einklappbares Menü.
- **"Coverage 100,0 %"** doppelt (Karte + Kennzahl im Status-Header).
- **Sidebar ist auf dem Desktop sticky** (positiv), auf dem Telefon nimmt sie jedoch den
  gesamten ersten Bildschirm ein, bevor der Inhalt beginnt.

## 5. Unklare Funktionalität
- **"Chunks" vs. "Indexed"** beide 97.313 – wie auf dem Dashboard ohne Erklärung.
- **Job-Typen** ("OPTIMIZE", künftig "INGEST"?) erscheinen als Versalien-Monospace; ein
  Legendentext fehlt.
- **"Stats 35 s old"**: Wird das automatisch aktualisiert? (Tooltip deutet auf Cache.)
- **"Coverage"** – Embedding-Coverage oder Index-Coverage? Nur im Tooltip/Detail erkennbar.

## 6. Workflow-Analyse
- **Einstieg:** Login → automatisch auf dieser Seite.
- **Erwarteter nächster Schritt:** Job starten oder Quellen verwalten.
- **Tatsächlicher Ablauf:** Operation wählen → Quelle wählen → ggf. Full rescan → Start job →
  Verlauf beobachten.
- **Unnötige Schritte:** Für einen Ingest einer bestimmten Quelle muss man erst "Ingest a source"
  wählen, dann die Quelle – das ist korrekt, aber die Quelle ist bei anderen Operationen
  irrelevant und bleibt zunächst sichtbar.
- **Fehlende Schritte:** Kein Bestätigungsdialog vor dem Start (nicht geprüft, ob einer
  erscheint – der Button war nicht ausgeführt). Kein Hinweis auf die erwartete Laufzeit.
- **Abbruchmöglichkeiten:** Navigation; laufende Jobs sind nicht abbrechbar (kein Stop-Button
  sichtbar).
- **Feedback und Ergebnis:** Nach dem Start existiert vermutlich ein Job-Detail (nicht ausgeführt).

## 7. UX/UI-Probleme
1. **Sidebar auf Mobile sehr lang** (Desktop: sticky, gut).
2. **Zwei Job-Begriffe** (Admin-Jobs vs. Ingestion-Runs) ohne verbindende Erklärung.
3. **Gleichrangige Buttons** für Navigation und Datenänderung.
4. **Doppelte Kennzahlen.**
5. **Keine Laufzeit-Erwartung** vor dem Start eines teuren Jobs.
6. **Tabellen ohne Filter/Sortierung.**

## 8. Ungenutzte Potenziale
- **Job-Vorlagen:** "Ingest einer Quelle mit Test → Preview → Ingest" als geführter Ablauf.
- **Status "läuft gerade"** prominent im Kopf, wenn ein Job aktiv ist.
- **Letzte Fehler als Handlungskarte** ("1 Job fehlgeschlagen – Ursache ansehen").
- **Quellen-Gesundheit** (Alter, 0-Dokumente-Quellen) direkt auf der Übersicht.
- **Suche über Quellen** und Jobs.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| zwei Job-Begriffe | Verwirrung | "Recent runs" vereinheitlichen (Admin-Job und Ingest-Run in einer Liste mit Typ) | Verständnis | P1 |
| Sidebar mobil überlang | Navigation | einklappbar auf Mobile | Bedienbarkeit | P2 |
| "Add a source" neben "Evaluation Lab" | unklare Priorität | Aktionen gruppieren ("Daten", "Qualität") | Klarheit | P3 |
| keine Laufzeitschätzung | Überraschung | "Dauer bisher ca. X min" je Quelle/Operation | Planbarkeit | P2 |
| doppelte Coverage-Kennzahl | Redundanz | eine Stelle | Klarheit | P3 |
| kein Stop für laufende Jobs | Kontrollverlust | Abbrechen anbieten (falls technisch möglich) | Betrieb | P2 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 7/10 | Formular und Verweise funktionieren; Job-Historie unvollständig/inkonsistent. |
| Verständlichkeit | 7/10 | Gute Zweckzeile und Gruppierung; zwei Job-Begriffe und doppelte Kennzahlen. |
| Usability | 6/10 | Klarer Ablauf und sticky Sidebar auf Desktop; mobil lange Seite, keine Laufzeiten. |
| Visuelles Design | 8/10 | Sauberes Admin-Layout, gute Typografie; mobil unhandlich. |
| Fehlerbehandlung | 6/10 | Betriebshinweise vorhanden; kein sichtbarer Umgang mit laufenden/fehlgeschlagenen Jobs. |
| **Gesamtqualität** | **6,8/10** | Solide Kommandozentrale mit Aufräumbedarf bei Begriffen und Navigation. |

## 11. Offene Fragen
- Erscheint beim "Start job" eine Bestätigung?
- Werden laufende Jobs automatisch aktualisiert?
- Warum sind Ingest-Runs nicht in der Job-Liste?

## 12. Screenshots und Belege
- `../shots/39-admin-dashboard.png` – Übersicht mit Job-Panel und Tabellen.
- `../shots/52-admin-start-job-backup.png` – Operation "Create a backup" ohne Source-Feld.
- `../shots/53-admin-mobile.png` – 375 px: Sidebar dominiert den Bildschirm.

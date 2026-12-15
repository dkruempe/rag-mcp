# Admin-Backups

## 1. Allgemeine Informationen
- **Name:** "Backups"
- **Zweck (beobachtet):** Konsistente Online-Kopien der Datenbank anzeigen und erstellen;
  Wiederherstellung erfolgt außerhalb der UI (CLI/Container).
- **Erreichbarkeit:** `/admin/backups`, Sidebar "Backups".
- **Erwartete Zielgruppe:** Betreiber.
- **Tatsächlich beobachtete Funktionalität:**
  - Button "Create backup".
  - Tabelle: Name, Modified, Size, State (VALID), Action ("Verify").
  - Zwei Backups: `kb-2026-11-10-211229` (896,4 MiB) und `kb-2026-10-25T192530Z`
    (505,7 MiB).
  - Erklärsatz: "Consistent online database copies under KB_HOME/backup. Restore is a
    CLI/container action."

## 2. Erster Eindruck
- **Verständlichkeit:** Sehr klar; der wichtigste Satz (Restore nur per CLI) steht ganz oben.
- **Visuelle Hierarchie:** Aktion → Tabelle. Gut.
- **Orientierung:** Sidebar aktiv.
- **Informationsdichte:** Niedrig, angemessen.
- **Intuitivität:** "Verify" ist selbsterklärend; "Create backup" ebenfalls.

## 3. Was funktioniert gut?
- **Ehrliche Erwartung:** Es wird nicht suggeriert, dass man hier wiederherstellen kann.
- **Größe und Zeitpunkt** sind sichtbar; der State "VALID" gibt Sicherheit.
- **Namensschema** mit Zeitstempel ist sortierbar (allerdings in zwei Formaten: `2026-11-10-211229`
  vs. `2026-10-25T192530Z`).
- **Aktion "Verify"** direkt pro Backup.

## 4. Was funktioniert nicht?
- **Zwei Namensformate** für dasselbe Objekt – inkonsistent.
- **Keine Aufbewahrungsinformation** (wie viele Backups werden behalten? Wann wird gelöscht?).
- **Kein "Herunterladen"/Export** aus der UI (falls für Off-Site-Backup nötig).
- **Kein Hinweis auf die Dauer** von "Create backup" (896 MiB deuten auf Minuten).
- **Kein Zustand "IN PROGRESS"** erklärt (nur VALID vorhanden).
- **Restore-Verweis ohne konkreten Befehl** – der Nutzer muss die Dokumentation kennen.

## 5. Unklare Funktionalität
- **State-Werte:** Welche außer VALID gibt es (CORRUPT, PARTIAL)?
- **"Verify"**: Prüft es Checksummen, Restaurierbarkeit oder beides? Wie lange dauert es?
- **Aufbewahrung:** unklar.

## 6. Workflow-Analyse
- **Einstieg:** Sidebar "Backups".
- **Erwarteter nächster Schritt:** Backup erstellen oder ein vorhandenes prüfen.
- **Tatsächlicher Ablauf:** Button klicken → Job läuft (vermutlich) → Liste aktualisiert.
- **Unnötige Schritte:** keine.
- **Fehlende Schritte:** Download, Aufbewahrungsregel, Restore-Anleitung.
- **Abbruchmöglichkeiten:** keine nötig.
- **Feedback und Ergebnis:** Nicht ausgeführt (keine Mutation), daher unbekannt.

## 7. UX/UI-Probleme
1. **Namensformate inkonsistent.**
2. **Keine Aufbewahrungs-/Löschinformation.**
3. **Restore-Verweis ohne Handlungsanleitung.**
4. **Keine Fortschrittsanzeige** für laufende Backups (nicht beobachtet).

## 8. Ungenutzte Potenziale
- **Backup-Kalender/Zeitachse** mit Alter und Größe.
- **"Verify"-Ergebnis mit Details** (Checksummen, Dauer).
- **Download-Link** für Off-Site-Sicherung.
- **Aufbewahrungsregel konfigurierbar** (mit Vorschau, was gelöscht würde).

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| zwei Namensformate | Inkonsistenz | ein Schema (`YYYY-MM-DDTHHMMSSZ`) | Sortierbarkeit | P3 |
| keine Aufbewahrung | Planungsunsicherheit | "Behältnis: 7 Backups / 30 Tage" anzeigen | Betriebssicherheit | P2 |
| Restore ohne Befehl | Hürde | aufklappbare Restore-Anleitung | Selbsthilfe | P2 |
| kein Download | Off-Site fehlt | Download-Button | Disaster Recovery | P2 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 8/10 | Anzeige und Aktionen sind vorhanden und verständlich. |
| Verständlichkeit | 8/10 | Klarer Erklärsatz, eindeutige Spalten. |
| Usability | 7/10 | Einfach; Aufbewahrung/Download fehlen. |
| Visuelles Design | 8/10 | Ruhig und aufgeräumt. |
| Fehlerbehandlung | 6/10 | Keine Zustände außer VALID erklärt; Verify-Ergebnis nicht geprüft. |
| **Gesamtqualität** | **7,4/10** | Solide, aber ohne Aufbewahrungs- und Restore-Komfort. |

## 11. Offene Fragen
- Wie viele Backups werden aufbewahrt?
- Was prüft "Verify" genau?
- Ist ein Download aus der UI vorgesehen?

## 12. Screenshots und Belege
- `../shots/48-admin-backups.png` – Backup-Liste mit zwei Einträgen.

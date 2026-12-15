# Admin-Import

## 1. Allgemeine Informationen
- **Name:** "Import"
- **Zweck (beobachtet):** Ein Backup-Bundle hochladen, das Manifest prüfen und für den nächsten
  Neustart vormerken.
- **Erreichbarkeit:** `/admin/import`, Sidebar "Import".
- **Erwartete Zielgruppe:** Betreiber.
- **Tatsächlich beobachtete Funktionalität:**
  - Erklärsatz "Upload a backup bundle, review the manifest, then mark it pending for the next
    restart."
  - Upload-Bereich mit Hinweis "Maximum size 4.0 GiB." und Button "Upload".
  - Zustand "No uploaded imports".

## 2. Erster Eindruck
- **Verständlichkeit:** Der Ablauf ist in einem Satz erklärt – gut. Was ein "Backup bundle" ist,
  wird nicht gesagt.
- **Visuelle Hierarchie:** Ein Block, eine Aktion. Sehr reduziert.
- **Orientierung:** Sidebar aktiv.
- **Informationsdichte:** Sehr niedrig; die Seite wirkt wie ein Platzhalter.
- **Intuitivität:** "Upload" ohne Dateiauswahl-/Drag-and-drop-Hinweis; nicht klar, welche Datei
  erwartet wird (Archiv? `.tar.gz`? Manifest?).

## 3. Was funktioniert gut?
- **Größenlimit wird genannt** (4,0 GiB) – transparent.
- **Zwei-Stufen-Prinzip** (hochladen → prüfen → für Neustart vormerken) ist erklärt und
  verhindert versehentliches Überschreiben.
- **Leerzustand** vorhanden ("No uploaded imports").
- **Begriff "pending for the next restart"** macht klar, dass nichts sofort passiert.

## 4. Was funktioniert nicht?
- **Keine Angabe des erwarteten Formats** (Dateiendung, Struktur, ob das Manifest im Archiv
  liegen muss).
- **Kein Link zur Backup-Seite**, obwohl das Bundle dort erzeugt wird.
- **Kein Hinweis auf Konsequenzen** beim Vormerken (überschreibt den aktuellen Stand? Wird ein
  Pre-Restore-Backup erstellt?).
- **Kein Fortschritt/keine Validierung** sichtbar (nicht ausgeführt).
- **Sehr viel Leerraum** – die Seite könnte Anleitung, Formatbeispiel und Warnhinweise tragen.

## 5. Unklare Funktionalität
- **"manifest"** – was wird geprüft und was passiert bei Abweichung?
- **"mark it pending"** – wo? Nach dem Upload automatisch oder per Klick?
- **Restart** – Neustart des Servers oder der Anwendung?

## 6. Workflow-Analyse
- **Einstieg:** Sidebar "Import".
- **Erwarteter nächster Schritt:** Bundle auswählen → hochladen → Manifest prüfen → vormerken.
- **Tatsächlicher Ablauf:** Nicht ausgeführt (Upload verändert Daten). Nur Startzustand
  beobachtet.
- **Unnötige Schritte:** unbekannt.
- **Fehlende Schritte:** Format-/Größenhinweis vor dem Upload, Ergebnisanzeige, Rückweg.
- **Abbruchmöglichkeiten:** unbekannt.
- **Feedback und Ergebnis:** unbekannt (nicht getestet).

## 7. UX/UI-Probleme
1. **Zu wenig Kontext** für eine potenziell riskante Operation.
2. **Kein Dateiformat-Hinweis.**
3. **Kein Warnhinweis** zu Datenverlust/Überschreiben.
4. **Keine Verknüpfung** mit Backups.

## 8. Ungenutzte Potenziale
- **Drag-and-drop mit Dateinamen-/Größenprüfung** vor dem Upload.
- **Manifest-Vorschau** (Quelle, Datum, Dokumentanzahl, Checksumme).
- **Explizite Bestätigung** mit "Was passiert beim Neustart".
- **Import-Historie** (was wurde wann importiert).

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| kein Formathinweis | falsche Datei | erwartetes Format + Beispiel nennen | Fehlversuche | P2 |
| keine Warnung | Datenverlust möglich | Warnblock + Bestätigung | Sicherheit | P1 |
| kein Link zu Backups | Kontext fehlt | Querverweis "Backup erstellen" | Workflow | P3 |
| keine Manifest-Vorschau | blindes Vormerken | Vorschau vor dem Bestätigen | Kontrolle | P2 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | – | Nicht ausgeführt (keine Mutation). Nur Startzustand bewertet, daher keine Note. |
| Verständlichkeit | 6/10 | Ablauf in einem Satz, Details fehlen. |
| Usability | 5/10 | Ohne Formathinweis/Warnung für eine riskante Aktion zu dünn. |
| Visuelles Design | 6/10 | Aufgeräumt, aber leer. |
| Fehlerbehandlung | – | Nicht beobachtbar. |
| **Gesamtqualität** | **5,7/10** | Funktional vermutlich ausreichend, kommunikativ zu dünn. |

## 11. Offene Fragen
- Welches Format erwartet der Upload?
- Wird vor dem Import automatisch ein Pre-Restore-Backup erstellt?
- Was passiert bei ungültigem Manifest?

## 12. Screenshots und Belege
- `../shots/49-admin-import.png` – Startzustand "No uploaded imports".

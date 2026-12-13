# Fehler- und Systemseiten

## 1. Allgemeine Informationen
- **Name:** Unbekannte Route, deaktivierte Administration, unbekanntes Dokument
- **Zweck (beobachtet):** Reaktion der Anwendung auf nicht auflösbare Adressen bzw. nicht
  verfügbare Bereiche.
- **Erreichbarkeit:** z. B. `/does-not-exist`, `/admin` (Administration deaktiviert),
  `/document/999999`.
- **Erwartete Zielgruppe:** Jeder Nutzer, der sich vertippt oder einen veralteten Link öffnet.
- **Tatsächlich beobachtete Funktionalität:** Drei völlig unterschiedliche Verhaltensweisen.

## 2. Erster Eindruck
- **Unbekanntes Dokument:** vorbildlich ("Document unavailable – Unknown document" mit
  "Back to documents") im normalen App-Rahmen.
- **Deaktivierte Administration:** nackte Textseite ohne Navigation.
- **Unbekannte Route:** **rohe JSON-Antwort** im Browser, ohne Titel, ohne Navigation, ohne
  Gestaltung.

## 3. Was funktioniert gut?
- **Unbekanntes Dokument** (`/document/999999`) wird im App-Layout erklärt, mit Rückweg.
- **Deaktivierte Administration** nennt den Grund und die nötige Umgebungsvariable – technisch
  korrekt.
- **Kein Stacktrace, keine internen Pfade** in diesen drei Zuständen (die JSON-Antwort ist
  immerhin minimal).

## 4. Was funktioniert nicht?
- **Unbekannte Route liefert JSON statt einer 404-Seite:**
  `{"error":"not_found","message":"Resource not found."}` – der Browser zeigt es als reinen
  Text (inklusive "Quelltextformatierung"-Leiste des Browsers). Kein Titel, kein Logo, kein
  Zurück-Link. Für einen Nutzer sieht das wie ein kaputter Server aus
  (`../shots/18-404.png`).
- **Deaktivierte Administration ohne App-Rahmen:** Die Seite zeigt nur
  "Admin console is disabled / Set KB_ADMIN_ENABLED=true and a password to enable
  administration." Ein Endanwender kann mit einer Umgebungsvariable nichts anfangen und findet
  keinen Weg zurück (`../shots/17-admin.png`).
- **Inkonsistenz:** Dasselbe Produkt behandelt drei Fehlerfälle mit drei verschiedenen
  Gestaltungsniveaus.

## 5. Unklare Funktionalität
- **Statuscodes:** Die unbekannte Route antwortet mit HTTP 404 (in der Browser-Konsole
  sichtbar), liefert im Body aber JSON statt HTML. Für Monitoring korrekt, für Menschen
  unbrauchbar.
- **Deaktivierte Administration:** Ist `/admin` absichtlich öffentlich sichtbar, oder sollte es
  wie eine unbekannte Route wirken?

## 6. Workflow-Analyse
- **Einstieg:** Tippfehler in der URL, veralteter Link, Lesezeichen.
- **Erwarteter nächster Schritt:** Zurück zur Anwendung finden.
- **Tatsächlicher Ablauf:** Bei JSON: Browser-Zurück oder URL editieren. Bei deaktiviertem
  Admin: keine Navigation, nur Browser-Zurück.
- **Unnötige Schritte:** manuelles Editieren der URL.
- **Fehlende Schritte:** "Zur Startseite", "Zur Suche", Suche direkt auf der Fehlerseite.
- **Abbruchmöglichkeiten:** nur Browser.
- **Feedback und Ergebnis:** Bei JSON keine Erklärung; bei Admin eine technische Anweisung.

## 7. UX/UI-Probleme
1. **Rohe JSON-Antwort** als Nutzeroberfläche.
2. **Fehlender App-Rahmen** bei beiden Systemseiten.
3. **Technische Anweisung** (ENV-Variable) für Endnutzer.
4. **Keine Suche/Weiterleitung** auf der Fehlerseite.
5. **Kein Favicon** (separater 404, siehe SCREEN-20) – jede Seite erzeugt eine Konsolenfehler.

## 8. Ungenutzte Potenziale
- **404-Seite im App-Design** mit Suchfeld und Linkliste ("Suche", "Dokumente", "Status").
- **"Meinten Sie …?"** bei ähnlichen Dokument-URLs.
- **Admin-deaktiviert-Seite mit Erklärung für beide Zielgruppen** ("Diese Installation bietet
  keine Administration. Zur Wissensdatenbank →").
- **Kontakt-/Support-Hinweis** bei wiederholten Fehlern.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| unbekannte Route → JSON | sieht wie Defekt aus | gestaltete 404-Seite im App-Rahmen mit Navigation/Suche | Vertrauen, Orientierung | P1 |
| deaktivierter Admin ohne Rahmen | Sackgasse | App-Rahmen + Erklärung + Rückweg | Orientierung | P1 |
| ENV-Hinweis für Endnutzer | nicht ausführbar | zielgruppengerechte Formulierung, technischer Hinweis eingeklappt | Verständlichkeit | P2 |
| kein Favicon | Konsolenfehler | Favicon bereitstellen | Sauberkeit | P3 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 5/10 | Ein Fehlerfall ist vorbildlich, zwei sind unbrauchbar bzw. sackgassenartig. |
| Verständlichkeit | 4/10 | JSON und ENV-Anweisung erklären einem Nutzer nichts. |
| Usability | 4/10 | Kein Weg zurück außer Browser-Zurück. |
| Visuelles Design | 3/10 | Zwei von drei Seiten haben kein Design. |
| Fehlerbehandlung | 5/10 | Kein Absturz, aber keine hilfreiche Führung. |
| **Gesamtqualität** | **4,2/10** | Der schwächste Bereich der Anwendung – genau dort, wo Nutzer Orientierung brauchen. |

## 11. Offene Fragen
- Soll `/admin` bei deaktivierter Administration überhaupt antworten?
- Gibt es eine zentrale 404-Behandlung für alle nicht auflösbaren Routen?
- Ist die JSON-Antwort auch für API-Clients gedacht (dann fehlt die UI-Variante)?

## 12. Screenshots und Belege

![Unbekannte Route als rohes JSON](../shots/18-404.png)

- `../shots/18-404.png` – rohe JSON-Antwort für `/does-not-exist`.
- `../shots/17-admin.png` – "Admin console is disabled".
- `../shots/19-document-missing.png` – vorbildlicher Fall "Unknown document".

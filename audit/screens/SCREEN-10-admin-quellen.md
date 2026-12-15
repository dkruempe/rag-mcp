# Admin-Quellen und Quellen-Editor

## 1. Allgemeine Informationen
- **Name:** "Sources" / "Add a source" / "Edit {name}"
- **Zweck (beobachtet):** Ingest-Quellen auflisten, anlegen, bearbeiten, testen, ingestieren und
  deaktivieren.
- **Erreichbarkeit:** `/admin/sources`, `/admin/sources/{id}`, `/admin/sources/new`,
  "Manage sources"/"Add source".
- **Erwartete Zielgruppe:** Betreiber mit Kenntnis der Quelltypen.
- **Tatsächlich beobachtete Funktionalität:**
  - Tabelle: Name (Link), Pfad/URL, Kind, License, Status, Docs, Last sync, Aktionen
    (Edit, Ingest, Disable).
  - 22 Quellen, keine Suche/Sortierung/Pagination.
  - Formular (Neu/Bearbeiten): Kind (8 Typen), Name, Base URI/path, License tag, Product,
    Version, Language (Default "en"), Recursive, Enabled, Include glob, Exclude glob,
    "Raw JSON configuration" (aufklappbar), "Save source".
  - Im Bearbeiten-Modus zusätzlich: "Test source", "Start ingest", "Full rescan".
  - Hilfetexte ("Leave a field empty to keep the connector default", "A full rescan bypasses the
    SHA-256 skip …").
  - Pflichtfelder: Name, License tag.

## 2. Erster Eindruck
- **Verständlichkeit:** Für Betreiber gut: Die Tabelle zeigt genau die Attribute, die man zum
  Bewerten einer Quelle braucht. Das Formular erklärt seine Felder.
- **Visuelle Hierarchie:** Tabelle dicht, aber lesbar; Formular in zwei Blöcke (Basis- und
  kind-spezifische Felder) geteilt.
- **Orientierung:** "Back to sources" im Formular; Sidebar aktiv.
- **Informationsdichte:** Hoch, aber sinnvoll; das Raw-JSON ist eingeklappt.
- **Intuitivität:** Die wichtigste Unsicherheit bleibt: Was passiert beim Speichern, Testen oder
  Ingestieren, und was davon ist gefährlich?

## 3. Was funktioniert gut?
- **Klare Trennung** zwischen Basis- und kind-spezifischen Feldern inkl. Erklärsatz.
- **Raw JSON als Ausweg** für unbekannte Keys, ohne das Formular zu verlassen ("Unknown keys are
  preserved and stay editable in the raw JSON").
- **Sicherheitsrelevante Hinweise** ("Name and kind are immutable after creation", "A full
  rescan bypasses the SHA-256 skip … it is slower and more expensive").
- **Aktionen pro Zeile** (Edit/Ingest/Disable) sind konsistent angeordnet.
- **Statusspalte** (ENABLED) und Dokumentanzahl je Quelle.
- **Formular-Felder sind per Label verknüpft** (Klick auf Label fokussiert das Feld).

## 4. Was funktioniert nicht?
- **Keine Suche/Sortierung** bei 22 Quellen; mit Wachstum wird die Tabelle unübersichtlich.
- **"Base URI / path" ist kein Pflichtfeld**, obwohl eine Quelle ohne Pfad/URL keinen Sinn ergibt.
  (Nicht abgesendet – nur Feldattribute geprüft.)
- **Kein Hinweis auf die Auswirkung von "Disable"**: Werden Dokumente entfernt? Bleiben sie
  suchbar? Keine Bestätigung sichtbar.
- **Kein Hinweis auf die Auswirkung von "Ingest"**: vollständig oder inkrementell? Wie lange?
  (Der Hilfetext betrifft nur "Full rescan".)
- **"Include glob"/"Exclude glob"** erscheinen auch für Typen, bei denen sie irrelevant wirken
  (z. B. GIT_REPO) – unklar, ob sie dort greifen.
- **Verschachtelte Formularlogik**: "Full rescan" ist im Bearbeiten-Modus eine separate Aktion,
  in der Job-Übersicht eine Checkbox – zwei Orte für dieselbe Entscheidung.
- **Keine Validierungsrückmeldung sichtbar** für ungültige Pfade/URLs (nicht abgesendet, daher
  offen).
- **Kein "Duplizieren"**, obwohl mehrere Quellen denselben Typ haben (z. B. drei
  Home-Assistant-Repos, drei Maven-Quellen).

## 5. Unklare Funktionalität
- **Kind-Werte** (`PDF_DIR`, `HTML_DIR`, `DOC_DIR`, `GIT_REPO`, `CONFLUENCE`, `PUBLIC_WEB`,
  `SITE_CRAWL`, `IBM_DOCS`) sind technische Bezeichner; eine Kurzbeschreibung je Typ fehlt.
- **"Product" vs. "Version" vs. "Name"** – wie wirken sie auf Suche/Filter? (Beobachtung: Produkt
  erscheint als Filter im öffentlichen UI.)
- **"License tag"** ist Pflicht, aber die zulässigen Werte sind nicht als Liste angeboten
  (Freitext).
- **"Recursive"** – für welche Typen relevant?
- **"Full rescan"** im Bearbeiten-Modus hat keinen Erklärtext direkt daneben (nur unten im Block).

## 6. Workflow-Analyse
- **Einstieg:** Sidebar "Sources" oder "Add a source".
- **Erwarteter nächster Schritt:** Quelle prüfen → testen → ingestieren.
- **Tatsächlicher Ablauf:** Zeile "Edit" → Parameter anpassen → "Save source" → "Test source" →
  "Start ingest".
- **Unnötige Schritte:** Für einen Test muss man erst speichern? (Nicht geprüft; die Buttons
  stehen im Bearbeiten-Formular.)
- **Fehlende Schritte:** Geführter Ablauf "Test → Preview → Ingest" wird im Hilfetext erwähnt
  ("The wizard on the sources page tests, previews and starts an ingest in one flow"), im UI aber
  nicht als Wizard erkennbar.
- **Abbruchmöglichkeiten:** "Back to sources" ohne Speichern.
- **Feedback und Ergebnis:** Kein Erfolgs-/Fehlerfeedback beim Speichern beobachtet (nicht
  ausgeführt).

## 7. UX/UI-Probleme
1. **Tabellen ohne Suche/Sortierung.**
2. **Aktionen ohne Risikokennzeichnung** (Disable/Ingest sehen wie normale Links aus).
3. **Kein "Duplizieren".**
4. **Kind-spezifische Felder nicht dynamisch** (Globs bei allen Typen).
5. **Zwei Orte für "Full rescan".**
6. **Freitext für Lizenz** statt Auswahl.
7. **Formularfelder ohne `name`-Attribut** (Autofill/Testbarkeit erschwert; aus DOM-Sicht
   beobachtet).

## 8. Ungenutzte Potenziale
- **Quellen-Gesundheit** (letzte Sync, 0 Dokumente, Fehlerquote) als Ampel.
- **"Quelle testen" mit Vorschau** der erkannten Dokumente vor dem Ingest.
- **Vorlagen** je Typ ("GitHub-Repo", "IBM-PDF-Ordner") mit sinnvollen Defaults.
- **Massenaktionen** (mehrere Quellen synchronisieren) – nur wenn betrieblich gewünscht.
- **Suchfeld** und Filter "nur veraltete".

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| keine Suche/Sortierung | 22+ Quellen | Suchfeld + Sortierung nach Last sync | Übersicht | P2 |
| Disable/Ingest ohne Warnung | Risiko | Bestätigung mit Folgenbeschreibung | Sicherheit | P1 |
| Base URI optional | unbrauchbare Quelle möglich | Pflichtfeld je Typ erzwingen | Datenqualität | P2 |
| Kind ohne Beschreibung | Auswahl unsicher | Kurztext je Typ | Verständlichkeit | P2 |
| keine Duplizieren-Funktion | repetitive Anlage | "Als Kopie anlegen" | Effizienz | P3 |
| Full rescan an zwei Orten | Inkonsistenz | ein Ort, ein Dialog | Klarheit | P3 |
| Lizenz als Freitext | Tippfehler | Auswahlliste + "eigene" | Konsistenz | P2 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 7/10 | Liste, Formular und Aktionen sind vollständig; Validierung und Schutz vor Fehlbedienung unklar. |
| Verständlichkeit | 7/10 | Gute Hilfetexte; technische Typen und Feldwirkungen bleiben teils offen. |
| Usability | 6/10 | Ohne Suche/Sortierung und ohne Duplizieren mühsam; gefährliche Aktionen unauffällig. |
| Visuelles Design | 7/10 | Klar strukturiertes Formular; Tabelle dicht. |
| Fehlerbehandlung | 6/10 | Kein beobachtetes Feedback beim Speichern; keine Validierungsmeldungen sichtbar. |
| **Gesamtqualität** | **6,6/10** | Leistungsfähige Quellenverwaltung mit fehlender Absicherung und Skalierung. |

## 11. Offene Fragen
- Was passiert beim Deaktivieren einer Quelle mit ihren Dokumenten?
- Gibt es einen Wizard "Test → Preview → Ingest" als eigene Maske?
- Welche Lizenzwerte sind zulässig?

## 12. Screenshots und Belege
- `../shots/42-admin-sources.png` – Quellentabelle.
- `../shots/51-admin-source-new.png` – Formular "Add a source".
- `../shots/59-admin-source-edit.png` – Formular "Edit clean-code" mit Test/Ingest.

# Evaluation Lab

## 1. Allgemeine Informationen
- **Name:** "Evaluation Lab"
- **Zweck (beobachtet):** Vorhandene Eval-Sets ausführen, Kennzahlen vergleichen und die
  Abdeckung je Produkt prüfen.
- **Erreichbarkeit:** `/admin/evals`, Sidebar "Evaluation Lab", Button auf der Admin-Übersicht.
- **Erwartete Zielgruppe:** Qualitätsverantwortliche/Betreiber mit Retrieval-Kenntnissen.
- **Tatsächlich beobachtete Funktionalität:**
  - Kopf mit Aktionen "Ranking settings", "New eval set".
  - Panel "Start a job": Operation "Run an evaluation", Eval-Set (37 Dateien), Mode
    (Hybrid/Keyword/Vector), Top K (10), Checkbox "Diagnostics", Button "Start job".
  - "Coverage by product": Tabelle mit Produkt, aktiven Dokumenten, Fragen, Eval-Sets,
    Aktion "Use in launcher" (18 Zeilen inkl. "all products (unscoped)").
  - "Editable sets": "No editable set in KB_HOME/eval yet" + "New set".
  - "Recent runs": Leerzustand "No evaluation runs yet. Start an evaluation above." +
    "Compare selected".

## 2. Erster Eindruck
- **Verständlichkeit:** Für Experten nachvollziehbar; für neue Betreiber eine Wand aus
  Dateinamen.
- **Visuelle Hierarchie:** Kopf → Job → Coverage → Sets → Runs. Der Job-Start steht vor der
  Information, welche Sets sinnvoll sind – die Reihenfolge ist umgekehrt zum Denken ("Was will
  ich messen?").
- **Orientierung:** Klar; "Use in launcher" verbindet Coverage und Job-Panel.
- **Informationsdichte:** Hoch; 37 Einträge in einem Select ohne Beschreibung.
- **Intuitivität:** "questions-ibm-table-fresh12.yaml" ist ohne Kenntnis der Set-Historie nicht
  deutbar.

## 3. Was funktioniert gut?
- **Coverage-Tabelle** ist der Star der Seite: Produkt, Dokumente, Fragen und Sets auf einen
  Blick; sie zeigt sofort, wo Testabdeckung fehlt.
- **"Use in launcher"** verbindet Tabelle und Formular – ein Klick statt Suchen.
- **Verknüpfung zu "Ranking settings"** an der Stelle, wo man sie braucht.
- **Klare Leerzustände** ("No evaluation runs yet").
- **"Compare selected"** deutet einen sinnvollen Vergleichsworkflow an.
- **Mode/Top K/Diagnostics** sind die richtigen Stellschrauben.

## 4. Was funktioniert nicht?
- **37 Eval-Sets als reine Dateinamen** ohne Beschreibung, Zweck, Fragenzahl oder letztes
  Ergebnis. Die Auswahl ist Ratespiel.
- **Kein Hinweis, welches Set zum gewählten Produkt passt**, obwohl die Coverage-Tabelle das
  weiß.
- **"Editable sets: No editable set"** widerspricht scheinbar den 37 wählbaren Sets – der
  Unterschied (eingebaut vs. editierbar) ist nicht erklärt.
- **Keine Ergebnis-Historie** (leer), daher kein Vergleich; "Compare selected" ist ohne Läufe
  wirkungslos.
- **Keine Erklärung der Metriken** (MRR? Recall? Precision?) – die Seite nennt keine einzige.
- **"Top K 10"** hat Grenzen (1–20), kommuniziert sie aber nicht; eine Eingabe außerhalb wird
  erst beim Absenden geprüft (wie im Suchfilter, siehe SCREEN-02).

## 5. Unklare Funktionalität
- **"Diagnostics"** – welche Zusatzdaten erzeugt das?
- **Set-Namen** wie `questions-ibm-table-intent-negative.yaml` – Negativtests? Holdout?
- **"Coverage"** – Fragen pro Produkt oder Fragen, die das Produkt beantworten kann?
- **"all products (unscoped)"** als eigene Zeile: ein Set oder eine Kategorie?

## 6. Workflow-Analyse
- **Einstieg:** Admin-Übersicht oder Sidebar.
- **Erwarteter nächster Schritt:** Set wählen → starten → Ergebnis vergleichen.
- **Tatsächlicher Ablauf:** Der Nutzer muss zuerst verstehen, welches Set relevant ist – dafür
  gibt es keine Hilfe außer der Coverage-Tabelle.
- **Unnötige Schritte:** Set-Namen suchen und zuordnen.
- **Fehlende Schritte:** Ergebnisansicht, Metrik-Erklärung, Vergleich, Export.
- **Abbruchmöglichkeiten:** Job abbrechen nicht sichtbar.
- **Feedback und Ergebnis:** Nicht ausgeführt (kein Job gestartet); Leerzustand dokumentiert.

## 7. UX/UI-Probleme
1. **Select mit 37 Dateinamen** ohne Suche/Gruppierung.
2. **Keine Metrik-Erklärung.**
3. **Reihenfolge** (Job vor Coverage) erschwert den Einstieg.
4. **"Editable sets"** als verwirrender Widerspruch.
5. **Tabelle mit 18 Zeilen** ohne Filter/Sortierung.
6. **"Use in launcher"** als Link je Zeile – gute Idee, aber visuell schwach (kleiner Textlink).

## 8. Ungenutzte Potenziale
- **Set-Bibliothek mit Karten** (Zweck, Fragenzahl, letzte Metriken, Empfehlung).
- **"Empfohlenes Set für Produkt X"** direkt aus der Coverage-Tabelle.
- **Ergebnis-Dashboard** mit Trend je Set.
- **Vergleich zweier Läufe** (Delta je Metrik) – der Button ist da, die Daten fehlen.
- **Ein-Klick-Neu-Lauf** eines Sets aus der Historie.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| 37 Dateinamen im Select | Auswahl unmöglich | Sets gruppieren (Produkt), Beschreibung + Fragenzahl anzeigen | Bedienbarkeit | P1 |
| keine Metrik-Erklärung | Ergebnisse nicht deutbar | Metrik-Glossar + Tooltip | Verständnis | P2 |
| "Editable sets" leer | Widerspruch | "Eingebaute Sets (37) – nicht editierbar" erklären | Klarheit | P2 |
| Job-Panel vor Coverage | falscher Einstieg | Coverage zuerst, Job-Start kontextuell | Führung | P3 |
| keine Historie | kein Vergleich | Läufe persistieren und listen | Qualitätsmanagement | P1 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 6/10 | Formular und Coverage funktionieren; Ergebnisse/Vergleich nicht beobachtbar. |
| Verständlichkeit | 5/10 | Dateinamen und fehlende Metrikerklärung überfordern Neueinsteiger. |
| Usability | 5/10 | 37 ungruppierte Optionen, keine Suche. |
| Visuelles Design | 7/10 | Klar strukturiert, gute Tabelle. |
| Fehlerbehandlung | 5/10 | Leerzustände gut; kein Umgang mit fehlgeschlagenen Läufen sichtbar. |
| **Gesamtqualität** | **5,8/10** | Mächtiges Werkzeug mit schwacher Führung. |

## 11. Offene Fragen
- Welche Metriken liefert ein Lauf?
- Was bedeutet "Diagnostics"?
- Warum ist kein Set editierbar, obwohl "New set" angeboten wird?

## 12. Screenshots und Belege
- `../shots/44-admin-evals.png` – Evaluation Lab mit Coverage-Tabelle und Job-Panel.

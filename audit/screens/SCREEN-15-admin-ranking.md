# Ranking-Profile

## 1. Allgemeine Informationen
- **Name:** "Ranking" / Inline-Editor "Ranking profile: {produkt}"
- **Zweck (beobachtet):** Ranking-Einstellungen je Produkt einsehen und bearbeiten; DB-Profile
  überschreiben YAML/globale Vorgaben, leere Felder erben.
- **Erreichbarkeit:** `/admin/ranking`, Sidebar "Ranking", "Ranking settings" im Evaluation Lab.
- **Erwartete Zielgruppe:** Qualitätsverantwortliche.
- **Tatsächlich beobachtete Funktionalität:**
  - Erklärsatz: "Per-product ranking settings, saved in Derby and applied without a restart.
    No DB row keeps the YAML/global defaults."
  - Hinweis: "A DB profile overrides matching fields of the YAML profile; missing fields inherit."
  - Tabelle: Product, Docs, Eval questions, Source (GLOBAL/YAML), Rev (–), Updated (–),
    Action (Edit, Reset).
  - "Edit" öffnet **inline** unter der Tabelle ein Formular mit u. a.:
    Query and fusion (BM25 operator, RRF BM25 weight, RRF vector weight, Max chunks per
    document), Ranking phases (Table branch, Table branch weight, Table boost, Heading token
    rerank, Heading vector boost, MMR lambda), Cross-encoder (an/aus, top N, Passage rerank),
    Post-fusion boosts (Document authority, Navigation penalty, Appendix penalty), Anchors,
    Canonical rules.
  - Jedes Feld hat "Inherit (default/built-in)" plus explizite Werte; "Reset" ist deaktiviert,
    solange kein Override existiert; "Cancel"/"Save profile".

## 2. Erster Eindruck
- **Verständlichkeit:** Die Modellbeschreibung (Override/Inherit) ist präzise, aber
  Implementierungssprache. Der Editor ist überraschend gut strukturiert.
- **Visuelle Hierarchie:** Erklärung → Tabelle → Editor. Gut.
- **Orientierung:** Sidebar aktiv; der Editor ist klar dem Produkt zugeordnet ("Ranking profile:
  cics").
- **Informationsdichte:** Tabelle niedrig, Editor hoch (ca. 20 Felder), aber gruppiert.
- **Intuitivität:** "Empty means inherit from YAML/global. Explicit values become DB overrides."
  ist der entscheidende Satz – er steht im Editor, nicht in der Tabelle.

## 3. Was funktioniert gut?
- **Transparenz der Herkunft** (Source = GLOBAL/YAML/DB) ist selten und wertvoll.
- **"applied without a restart"** beantwortet die wichtigste Betreiberfrage sofort.
- **"Reset" ist deaktiviert**, wenn nichts zu setzen ist – vorbildliche Fehlerprävention
  (`../shots/45-admin-ranking.png`).
- **Inline-Editor statt Seitenwechsel:** Kontext bleibt erhalten.
- **Feldgruppen** (Query/Fusion, Phasen, Cross-encoder, Boosts, Anchors, Canonical rules) machen
  ~20 Parameter beherrschbar.
- **"Inherit"-Option** an jedem Feld: Vererbung ist explizit statt implizit.
- **Eval-Fragen pro Produkt** sichtbar – verbindet Ranking und Qualität.
- **Cancel/Save** als klarer Abschluss.

## 4. Was funktioniert nicht?
- **Effektive Werte bleiben unsichtbar:** Der Editor zeigt nur, ob ein Override existiert (leer =
  erben), nicht **welcher** Wert geerbt wird (z. B. tatsächliches BM25-Gewicht, MMR-Lambda).
  Der Nutzer muss in Settings/Quellkonfiguration wechseln.
- **"Rev –" und "Updated –"** bei allen Zeilen: unklar, ob überhaupt DB-Profile existieren.
- **Kein "Messen"-Einstieg** pro Produkt; der Weg führt immer über das Evaluation Lab.
- **Kein Vergleich** zwischen Produkten (welches hat Rerank aktiv?).
- **"BM25 operator"** als Auswahl AND/OR/Inherit – die Auswirkung auf Ergebnisse wird nicht
  erklärt.
- **"MMR lambda (1 = diversity off)"** ist die einzige Stelle mit einer Erklärung; andere
  Parameter (Table boost, Heading vector boost, Navigation penalty) bleiben undokumentiert.

## 5. Unklare Funktionalität
- **"GLOBAL" vs. "YAML"** – zwei Fallback-Ebenen, deren Unterschied nicht erklärt wird.
- **"Rev"** – Revision wovon?
- **"Reset"** – auf YAML oder global? (Bei GLOBAL ohnehin deaktiviert.)
- **"Anchors"/"Canonical rules"**: "Add anchor"/"Add rule" – Format und Wirkung unklar.
- **"Document authority boost"** – woher kommt die Autorität?

## 6. Workflow-Analyse
- **Einstieg:** Sidebar "Ranking" oder Link aus dem Evaluation Lab.
- **Erwarteter nächster Schritt:** Produkt wählen → Werte prüfen → anpassen → messen.
- **Tatsächlicher Ablauf:** Zeile "Edit" → Inline-Formular → "Save profile" → Wechsel ins
  Evaluation Lab zum Messen.
- **Unnötige Schritte:** Wechsel zwischen Ranking und Evaluation Lab für jede Änderung.
- **Fehlende Schritte:** "Messen"-Link je Zeile, Anzeige der geerbten Werte, Änderungshistorie.
- **Abbruchmöglichkeiten:** "Cancel", "×" am Editor, Seitenwechsel.
- **Feedback und Ergebnis:** Nicht ausgeführt (Speichern mutierend); das Formular selbst ist
  vollständig bedienbar.

## 7. UX/UI-Probleme
1. **Geerbte Werte nicht sichtbar** (nur "Inherit").
2. **Kein "Messen"-Einstieg** pro Produkt.
3. **Fachbegriffe ohne Glossar** (Table boost, MMR, Authority).
4. **Keine Filter/Sortierung** (17 Zeilen, überschaubar, aber wachsend).
5. **Kein Hinweis auf Audit-Trail**, obwohl Änderungen auditiert werden (laut Sidebar).

## 8. Ungenutzte Potenziale
- **Effektive Werte einblenden** ("geerbt: 1.0") neben "Inherit".
- **"Vorher/Nachher messen"** als geführter Ablauf.
- **Änderungshistorie** (wer/wann/was).
- **Export/Import** von Profilen.
- **"Auf Standard zurücksetzen"** mit Vorschau der Folgen.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| geerbte Werte unsichtbar | Blindflug | "Inherit (aktuell: 1.0)" anzeigen | Transparenz | P1 |
| kein Mess-Link | Medienbruch | "Im Evaluation Lab messen" je Zeile | Workflow | P2 |
| GLOBAL/YAML unerklärt | Verwirrung | Tooltip zur Vererbung | Verständnis | P3 |
| Boosts ohne Erklärung | Fehlkonfiguration | Kurzbeschreibung/Tooltip | Sicherheit | P2 |
| keine Historie | Nachvollziehbarkeit | Audit-Log-Link | Betrieb | P2 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 8/10 | Übersicht, Inline-Editor, Vererbung und deaktivierter Reset funktionieren sauber. |
| Verständlichkeit | 6/10 | Präzise, aber implementierungsnah; geerbte Werte fehlen. |
| Usability | 7/10 | Guter Inline-Fluss; kein Mess-Link, viele Fachfelder. |
| Visuelles Design | 8/10 | Klar gruppiert, konsistent, angenehm kompakt. |
| Fehlerbehandlung | 8/10 | Reset nur bei Override, Cancel vorhanden, Vererbung explizit. |
| **Gesamtqualität** | **7,4/10** | Bessere Maske als der erste Eindruck vermuten ließ; es fehlt die Sicht auf geerbte Werte. |

## 11. Offene Fragen
- Welche konkreten Werte gelten geerbt?
- Existieren bereits DB-Profile (Rev/Updated überall "–")?
- Wie werden Änderungen auditiert und wo sind sie einsehbar?

## 12. Screenshots und Belege
- `../shots/45-admin-ranking.png` – Produkttabelle mit deaktiviertem Reset.
- `../shots/61-admin-ranking-edit.png` – Inline-Editor mit "Inherit"-Feldern und Gruppen.

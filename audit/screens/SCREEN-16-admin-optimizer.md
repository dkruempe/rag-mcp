# Ranking-Optimizer

## 1. Allgemeine Informationen
- **Name:** "Ranking optimizer"
- **Zweck (beobachtet):** Begrenzte, deterministische Optimierung eines Produkts gegen eine
  Richtlinie ("Policy"); Anwendung nur nach Bestätigung.
- **Erreichbarkeit:** `/admin/optimizer`, Sidebar "Optimizer".
- **Erwartete Zielgruppe:** Qualitätsverantwortliche mit Methodenkenntnis.
- **Tatsächlich beobachtete Funktionalität:**
  - Erklärsatz "Bounded, deterministic optimization of one product against a structured policy.
    Nothing is applied without confirmation."
  - Panel "Start a run": Product (leer, "Choose a product"), Eval set (37 Dateien), Policy
    (`default (built-in)`, `real-cics-bounded`), Mode (Hybrid/Keyword), Top K,
    "Start optimization".
  - Hinweis "Only products with enough questions per split are usable." und
    "Select an eval set first." neben dem leeren Produktfeld.
  - Tabelle "Optimizer policies": Name, Source (BUILT-IN/DB), Rev, Updated, Action "Edit JSON".
  - Abschnitt "History": Erklärsatz "Each run keeps its policy, baseline and candidate metrics."
    plus Tabelle "Optimizer runs" (Run-UUID, Product, Status COMPLETED/FAILED, Created, Link
    "Details") mit 7 Läufen, alle Produkt `cics`.

## 2. Erster Eindruck
- **Verständlichkeit:** Das Sicherheitsversprechen ("Nothing is applied without confirmation")
  ist stark. Der Rest ist Methodenjargon.
- **Visuelle Hierarchie:** Formular → Policies → History. Sinnvoll.
- **Orientierung:** Sidebar aktiv; jeder Lauf hat einen Detail-Link.
- **Informationsdichte:** Hoch, aber in Blöcken.
- **Intuitivität:** "Product" ist zunächst leer und mit "Select an eval set first." kommentiert –
  die Reihenfolge ist unklar (erst Set, dann Produkt?).

## 3. Was funktioniert gut?
- **Explizite Sicherheitszusage** und "nur mit Bestätigung".
- **Policy-Trennung** in eingebaute und DB-Policies mit Quelle und Revision.
- **Hinweis auf Voraussetzungen** ("enough questions per split").
- **"Edit JSON"** für Profis – kein verstecktes Verhalten.
- **History-Tabelle** mit Produkt, Status und Detail-Link je Lauf; ein fehlgeschlagener Lauf ist
  sofort sichtbar (`../shots/46-admin-optimizer.png`).
- **Mode/Top K** wie im Evaluation Lab – konsistente Bedienung.

## 4. Was funktioniert nicht?
- **Reihenfolge der Eingaben unklar:** Das Produktfeld sagt "Select an eval set first", steht aber
  **vor** dem Set-Feld.
- **Keine Erklärung, was optimiert wird** (welche Parameter, welcher Spielraum, welches Ziel).
- **Keine Laufzeit-/Kostenschätzung** ("30/30" aus der Historie deutet auf 30 Schritte).
- **"Policy" ohne Inhalt:** Die Richtlinienwerte sind nur über "Edit JSON" sichtbar.
- **History nur für `cics`** – ob andere Produkte je optimiert wurden, ist nicht erkennbar
  (kein Produktfilter, 7 Zeilen).
- **Fehlgeschlagener Lauf** ("Baseline fails the policy gates") zeigt, dass Gates möglich sind –
  hier fehlt eine Erklärung der Gates.

## 5. Unklare Funktionalität
- **"bounded, deterministic"** – welche Grenzen?
- **"splits"** – Train/Validate? Wie groß?
- **"Baseline"** – welcher Ausgangspunkt?
- **"Edit JSON"** – Schema unbekannt.
- **"Details"** eines Laufs – Inhalt nicht geprüft (kein Lauf geöffnet).

## 6. Workflow-Analyse
- **Einstieg:** Sidebar "Optimizer".
- **Erwarteter nächster Schritt:** Produkt + Set wählen → starten → Ergebnis prüfen → anwenden.
- **Tatsächlicher Ablauf:** Nicht ausgeführt (Optimierung ist langlaufend/mutierend).
- **Unnötige Schritte:** Set-Liste mit 37 Dateinamen.
- **Fehlende Schritte:** Ergebnis-/Anwenden-Schritt, Rückweg zum Ranking.
- **Abbruchmöglichkeiten:** Kein Stop sichtbar.
- **Feedback und Ergebnis:** Nicht beobachtet; die History zeigt aber Ergebnisstatus je Lauf.

## 7. UX/UI-Probleme
1. **Formularreihenfolge widerspricht dem Hinweis.**
2. **37 Dateinamen ohne Beschreibung** (wie im Evaluation Lab).
3. **Policy-Inhalte nur im JSON.**
4. **Keine Zieldefinition** ("Was ist besser?").
5. **Keine Fortschritts-/Abbruchmöglichkeit** für laufende Optimierungen.

## 8. Ungenutzte Potenziale
- **Geführter Ablauf:** Produkt → Set (vorausgewählt) → Ziel → Lauf → Vergleich → Anwenden.
- **Policy-Vorschau in Klartext.**
- **Ergebnisvergleich** (Baseline vs. optimiert) mit Delta je Metrik.
- **"Anwenden"-Schritt mit Bestätigung** explizit zeigen.
- **Filter nach Produkt** in der History.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| Feldreihenfolge vs. Hinweis | Verwirrung | Set zuerst, Produkt danach (gefiltert nach Set) | Klarheit | P2 |
| Policy nur als JSON | Intransparenz | Klartext-Zusammenfassung der Policy | Verständnis | P2 |
| kein Ergebnis-/Anwenden-Schritt | Vertrauen | Vorschau + explizite Bestätigung | Kontrolle | P1 |
| keine Zieldefinition | unklar | "Ziel: MRR ↑ bei p95 ≤ X ms" anzeigen | Nachvollziehbarkeit | P2 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 6/10 | Formular, Policies und History sind vollständig; Ergebnis-/Anwenden-Schritt nicht auffindbar. |
| Verständlichkeit | 5/10 | Methodenjargon, unklare Reihenfolge. |
| Usability | 6/10 | History mit Details hilft; 37 Options ohne Führung. |
| Visuelles Design | 7/10 | Konsistent, ruhig. |
| Fehlerbehandlung | – | Lauf nicht ausgeführt; Fehlerstatus in der History sichtbar. |
| **Gesamtqualität** | **6,0/10** | Expertenwerkzeug mit guter History, aber ohne Führung durch den Optimierungszyklus. |

## 11. Offene Fragen
- Welche Parameter optimiert der Lauf?
- Was bedeutet "Policy Gate" genau?
- Wie wird ein Ergebnis angewendet und rückgängig gemacht?

## 12. Screenshots und Belege
- `../shots/46-admin-optimizer.png` – Formular, Policies und History-Tabelle.

# Admin-Settings

## 1. Allgemeine Informationen
- **Name:** "Settings"
- **Zweck (beobachtet):** Read-only-Anzeige der zur Laufzeit aufgelösten Konfiguration
  (Datenbank, Index, Embedding, Admin, MCP, Ranking).
- **Erreichbarkeit:** `/admin/settings`, Sidebar "System → Settings".
- **Erwartete Zielgruppe:** Betreiber.
- **Tatsächlich beobachtete Funktionalität:**
  - Erklärsatz "Read-only runtime configuration resolved at startup."
  - Schlüssel-Wert-Liste: Version 0.2.0, Database URL, Index path, Embedding model,
    Admin enabled, MCP path, MCP transport, Cross-encoder rerank, Rerank products,
    RRF BM25 weight, RRF vector weight, Table boost, Table boost products, Table branch.
  - Hinweisbox "Change configuration outside the UI" mit Begründung ("This page never accepts
    secrets").

## 2. Erster Eindruck
- **Verständlichkeit:** Für Betreiber sehr nützlich: Man sieht, was tatsächlich gilt.
- **Visuelle Hierarchie:** Kopf → Liste → Hinweis. Gut.
- **Orientierung:** Sidebar aktiv.
- **Informationsdichte:** Angemessen, 14 Einträge.
- **Intuitivität:** Warum eine read-only-Seite? Der Hinweis erklärt es.

## 3. Was funktioniert gut?
- **Transparenz ohne Editiergefahr:** Keine Secrets, keine Fehlkonfiguration per Klick.
- **Klare Trennung** von Betriebs- und Ranking-Einstellungen.
- **Sicherheitsaussage** ("never accepts secrets") ist explizit.
- **Version** ist sichtbar (0.2.0) – hilfreich für Support.
- **"Änderung nur außerhalb der UI"** verhindert falsche Erwartungen.

## 4. Was funktioniert nicht?
- **Absoluter Pfad** (`jdbc:derby:./data/derby/kb;create=true`, `./data/lucene`) ist relativ –
  aber ohne Kontext, welches Home gilt.
- **"Rerank products: spring-batch"** – unklar, ob das eine Liste ist und ob weitere Produkte
  hinzugefügt werden können.
- **"Table boost 0", "Table boost products all", "Table branch enabled"** – reine
  Implementierungsparameter ohne Erklärung.
- **"RRF BM25 weight 1 / RRF vector weight 1"** – ohne Skala/Bedeutung.
- **Kein Kopieren einzelner Werte** und kein Export.
- **Keine Verknüpfung** zu den Stellen, an denen die Werte wirken (Ranking-Seite).

## 5. Unklare Funktionalität
- **"MCP transport streamable-http"** – für Betreiber okay, für Fachexperten nicht.
- **"Admin enabled yes"** – erklärt nicht, woher der Wert kommt (Umgebungsvariable).
- **"Table branch enabled"** – was ist ein Table Branch?

## 6. Workflow-Analyse
- **Einstieg:** Sidebar "Settings".
- **Erwarteter nächster Schritt:** Wert prüfen; bei Bedarf extern ändern und neu starten.
- **Tatsächlicher Ablauf:** Lesen, ggf. notieren, extern ändern.
- **Unnötige Schritte:** manuelles Abschreiben (kein Copy).
- **Fehlende Schritte:** Anzeige der Quelle je Wert (YAML/ENV/Default), Copy, Export.
- **Abbruchmöglichkeiten:** keine Aktion.
- **Feedback und Ergebnis:** Statisch.

## 7. UX/UI-Probleme
1. **Ranking-Parameter ohne Erklärung.**
2. **Keine Quellenangabe** je Einstellung.
3. **Kein Copy/Export.**
4. **Lange Liste ohne Gruppierung** (Betrieb vs. Ranking ist immerhin getrennt).
5. **Relative Pfade ohne Basis.**

## 8. Ungenutzte Potenziale
- **"Woher kommt dieser Wert?"** (ENV/YAML/Default) je Zeile.
- **Direktlinks** zu Ranking/Evaluation für die Ranking-Parameter.
- **Diagnose-Verknüpfung** ("weicht vom Standard ab").
- **Konfigurations-Export** als Kopiervorlage.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| Ranking-Parameter unerklärt | unverständlich | Kurzbeschreibung/Tooltip je Wert | Verständnis | P2 |
| keine Quelle je Wert | unklar | Badge "ENV/YAML/Default" | Betriebssicherheit | P2 |
| kein Copy | manuell | Copy-Button je Zeile | Komfort | P3 |
| relative Pfade | unklar | Basis (KB_HOME) anzeigen | Klarheit | P3 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 8/10 | Zeigt die wirksame Konfiguration vollständig und sicher. |
| Verständlichkeit | 6/10 | Betriebswerte klar, Ranking-Parameter kryptisch. |
| Usability | 7/10 | Einfach; Copy/Quelle fehlen. |
| Visuelles Design | 7/10 | Ruhige Liste, gute Hinweisbox. |
| Fehlerbehandlung | 8/10 | Keine Fehlbedienung möglich. |
| **Gesamtqualität** | **7,2/10** | Ehrliche, sichere Transparenzseite mit Erklärungsbedarf. |

## 11. Offene Fragen
- Woher stammt jeder Wert (ENV/YAML/Default)?
- Ist "Rerank products" erweiterbar?
- Welches KB_HOME gilt für die relativen Pfade?

## 12. Screenshots und Belege
- `../shots/47-admin-settings.png` – Konfigurationsliste mit Hinweisbox.

# 08 – Abschlussbewertung

**Datum:** 2026-12-13 · **Basis:** HEAD `2b92c9c`, Korpus 97.313 Chunks / 6.243 Dokumente
**Gesamtbewertung:** **7,7 / 10**
**Realistische Bandbreite:** 7,4–7,9 (Stressfall ~7,3; Best-Case ~7,9)
**Vorherige Bewertung:** 8,4/10 – **nicht vergleichbar** (andere Dimensionen, andere
Gewichte, UI-fokussiert). Die 8,4 wird nicht übernommen und nicht als Regression
interpretiert.

---

## 1. Dimensionsnoten

| Dimension | Gewicht | Note | Begründung (Evidenz) |
|---|---:|---:|---|
| **Retrieval-Qualität** | 20 % | **7,8** | Gescoped exzellent (IBM 0,969/0,852; Deutsch 0,971/0,707; Mixed 0,900/0,800), Tabellen-Branch, Zitate. Abzug: unscoped 0,728/0,546; Mehrprodukt-False-Negatives; Db2-Plattform; Answerability-False-Positives; Negativset veraltet; kein Support-Wert. |
| **MCP & Agent Experience** | 20 % | **7,6** | Sauberer Handshake, 6 Tools, Hints, Pagination, Deep-Links, Wiederholbarkeit, echte OpenCode-Nutzung. Abzug: 3,3k Token Schema + 3,3k/Suche; Text+Structured-Redundanz; fehlendes `answerability_status`; Fehlerhülle; Sektionslücken; kein Backpressure. |
| **Datenqualität** | 15 % | **7,4** | READY, Coverage 1,0, 0 failed, 0 orphans, ANN 1,0, Chunking-Invarianten, Seiten/Quellzeilen. Abzug: 164 Duplikatgruppen/360 Dokumente; 63 Parser-Artefakte; 3 leere Quellen; db2-zos nur 1 Dokument; kein aktuelles Vollbackup; Retention nicht implementiert. |
| **Performance & Ressourcen** | 15 % | **7,2** | Single-User p95 143 ms, Cache 15,8 ms bei Wiederholung, Start 12–21 s. Abzug: 8 Clients 911 ms/13,6 qps; 2,6–3,1 GB RSS; Health 2,9–4,9 s; Doctor 163 s; Shutdown Minuten. |
| **Zuverlässigkeit** | 15 % | **7,7** | DB/Lucene konsistent, atomarer Rebuild, Keyword-Fallback, ONNX-Guardrails, strukturierte Fehler (überwiegend), keine stillen Fallbacks. Abzug: kein verifizierbares Backup; Health-Timeout; Shutdown-Drain; Eval-Drift; Retention-Lücke. |
| **Architektur & Wartbarkeit** | 10 % | **8,5** | Klare Schichten, 1.904 Tests, PMD, Docs-Gates, ADRs, keine unnötigen Runtime-Abhängigkeiten, abgeleiteter Index, erweiterbare Parser/Connectoren, Stage-Timings. Abzug: große Klassen (`KbToolCatalog` 2.201, `Answerability` 1.005, `LuceneSearchIndex` 1.432 Zeilen), viele Produkt-Sonderfälle, Doku-Drift. |
| **Produkt-UX** | 5 % | **8,3** | 375 px ohne Overflow, axe 0 Violations auf 6 Routen, 11 frische E2E-Tests, 0 Konsolenfehler, ehrliche Negativzustände, konsistente visuelle Sprache. Abzug: positiver Answerability-Banner bei falscher Evidenz; keine Synthese/Vorschläge/Historie/Dokumentsuche; getrennte Job-Historie. |

### Gewichtete Gesamtnote

```
0,20·7,8 = 1,560
0,20·7,6 = 1,520
0,15·7,4 = 1,110
0,15·7,2 = 1,080
0,15·7,7 = 1,155
0,10·8,5 = 0,850
0,05·8,3 = 0,415
────────────────────
Summe      = 7,690  → 7,7 / 10
```

### Sensitivität

| Szenario | Annahmen | Ergebnis |
|---|---|---:|
| **Zentral** | gemischte Nutzung, Default-Pfad, heutige Daten | **7,7** |
| **Best Case** | Agent setzt immer `product`, interaktive Nutzung, keine Fan-out-Last, Backup vorhanden | **7,9** |
| **Stressfall** | unscoped Agent, veraltete Negativmessung, kein Backup, 8-Client-Last | **~7,3** |

Die Bandbreite ist bewusst groß, weil der Unterschied zwischen „gescoped“ und
„ungescoped“ allein 0,8 Notenpunkte in der Retrieval-Dimension ausmacht.

---

## 2. Verhältnis zur bisherigen 8,4/10

Die 8,4 war der **ungewichtete Mittelwert zehn UI-naher Dimensionen** nach einer
UX-/QA-Runde (Funktionalität, Verständlichkeit, Usability, Responsive, Visuelles,
Retrieval nur auf IBM, Answerability, Accessibility, Performance-Stichprobe,
Fehlerbehandlung). Diese Runde:

- gewichtet **Retrieval und MCP mit je 20 %**, Daten/Performance/Zuverlässigkeit mit je
  15 %, Architektur 10 %, UX nur 5 %;
- misst den **Default-Pfad** (unscoped) und **Mehrprodukt/Deutsch**;
- prüft **MCP-Vertrag, Token, Health, Speicher, Backup**;
- validiert das **Negativset** gegen den gewachsenen Korpus.

Ergebnis: Die UI ist weiterhin ~8,4 wert; die **agenten- und retrievalzentrische**
Sicht ist 7,7. Das ist keine Verschlechterung der Produktqualität, sondern eine
andere, härtere Linse. Wer die alte Linse anlegt, kommt weiterhin auf ~8,3–8,5.

---

## 3. Noch offene Risiken

| Risiko | Schwere | Wahrscheinlichkeit | Wirkung | Gegenmaßnahme |
|---|---|---|---|---|
| Ungefilterter Default bleibt | hoch | hoch | falsche/fehlende Belege | W1-1, `product`-Hinweis, `effective_product` |
| Answerability-False-Positives | hoch | mittel | Vertrauensverlust | W0-3, Support-Metrik, Banner nur bei Support |
| Negativset bleibt ungültig | hoch | hoch (heute) | falsche FPR/TPR | W0-3 |
| Kein aktuelles Vollbackup | hoch | mittel | Datenverlust | W0-4 |
| Health-Timeout/Shutdown | mittel | mittel | Container-Restart, SIGKILL | W0-5, W4-1 |
| Db2-zos-Korpus zu klein | hoch | hoch | falsche Antworten | W1-2 |
| Duplikate/Altbestand | mittel | hoch | Rauschen, Zahlen | W1-5, Rescan |
| Token-Kosten | mittel | hoch | Kontextverbrauch | W0-2 |
| LLM-Halluzination (falls W3) | hoch | mittel | Vertrauensverlust | Verifier, opt-in, Evaluation |
| Overfitting der Per-Produkt-Sets | mittel | hoch | falsche Qualitätsaussage | Holdout, W1-6 |

---

## 4. Die sechs Fragen

### 1. Wie gut ist RAG-MCP technisch tatsächlich?

**7,7/10.** Der Kern ist besser als der Durchschnitt: belegtes Retrieval, exzellente
IBM/Spring-Ergebnisse, saubere Architektur, hohe Testdisziplin. Die Schwächen liegen
an den Rändern: ungefilterter Default, Mehrprodukt/Plattform, Answerability-Semantik,
Datenhygiene, Betriebsreserven. Es ist kein „fertiges Enterprise-Produkt“, aber ein
**sehr gutes lokales Evidenzwerkzeug** mit klarer Weiterentwicklungsperspektive.

### 2. Wie gut funktioniert es für autonome Coding Agents?

**Gut für Lookup und Verifikation, schwach für Recherche über mehrere Dokumente.**
Ein Agent kann zuverlässig: eine Passage finden, sie mit `chunk_id` erneut öffnen,
Zitationen weitergeben, paginieren, Fehler unterscheiden. Er kann **nicht**
zuverlässig: ungefiltert suchen (0,728/0,546), Mehrprodukt-Fragen beantworten,
Widersprüche erkennen, mit kleinem Kontext arbeiten (3,3k Token Schema + 3,3k/Suche).
Der Handshake und die reale OpenCode-Nutzung sind bewiesen; die Vertragslücken
(`answerability_status`, Fehlerhülle, Sektionen, effektives Produkt) sind reparierbar.
**Note: B− für Lookup, D für Mehrprodukt-Recherche.**

### 3. Wo liegt der größte ungenutzte Mehrwert?

In der **vorhandenen strukturierten Evidenz**. Das System hat bereits Chunks,
Sektionen, Produkte, Versionen, Seiten, Zeilen, Scores, Herkunft. Es nutzt sie nur
linear als Trefferliste. Der nächste Mehrwert ist die **Verdichtung**: Cluster,
Teilantworten, Konflikte, Sektionen, Follow-ups – deterministisch, ohne LLM. Danach
die **optionale Synthese** mit Zitat-Verifier. Nicht der nächste UI-Screen.

### 4. Welche drei Entwicklungen bringen den größten qualitativen Sprung?

1. **Vertrauen:** Answerability in Coverage + Support trennen, Negativset erneuern,
   unscoped Default und Plattform/Mehrprodukt lösen.
2. **Agenten-Vertrag:** Token-Effizienz, konsistente Felder/Fehler, Sektionen,
   effektives Produkt, Backpressure.
3. **Optionale Synthese + Query-Planer:** belegte Antworten, die ohne Provider
   weiterhin reine Evidenz bleiben.

### 5. Welche Funktionen sollten bewusst nicht implementiert werden?

Multi-Tenant/Cluster, externe Vector-DB, verpflichtendes Cloud-LLM, Chat-First-UI,
OCR, vollständiger Web-Crawler, automatische Antwort ohne Zitat, Auto-Tuning ohne
Holdout, UI-Frameworkwechsel. Diese würden die Stärken verwässern, ohne die
Zielgruppe zu bedienen.

### 6. Was sollte der nächste konkrete Implementierungsauftrag sein?

**W0 „Trust & Contract“ (2 Wochen):** MCP-Vertrag konsolidieren, Antwortformat
entschlacken, Negativset/Support validieren, Backup/Verify herstellen,
Health/Shutdown absichern, Doku-Wahrheit. Danach **W1-1 (unscoped/Auto-Scope)** und
**W1-3 (Deutsch)** als Quick Wins, **W1-2 (Db2-Plattform)** und **W1-4
(Mehrprodukt)** als Kern. Details: `07_implementation_roadmap.md`.

---

## 5. Empfehlung für den nächsten Entwicklungszyklus

**Richtung:** Vom „sehr guten Retrieval-Werkzeug“ zur **vertrauenswürdigen
Evidenzschicht für Agenten**. Nicht mehr Features, sondern weniger falsche
Sicherheit; nicht mehr UI, sondern weniger Kontextverbrauch; nicht mehr Modelle,
sondern bessere Daten und Verträge.

**Reihenfolge:**

1. **W0** (2 Wochen) – Vertrag, Backup, Messung, Health.
2. **W1** (3 Wochen) – unscoped, Plattform, Deutsch, Mehrprodukt, Duplikate, Holdout.
3. **W2** (4–5 Wochen) – Planer, Multi-Query, Cluster, Konflikte, Follow-ups.
4. **W3** (5–6 Wochen) – optionale Synthese mit Verifier.
5. **W4** (laufend) – Limits, Retention, Doctor, PDF, Job-View.

**Erfolgskriterien nach W1:** IBM unscoped ≥ 0,90/0,75; „Tabelle ist gesperrt“
unscoped korrekt oder klar ambig; „Spring Batch → Db2“ mit zwei Teilbelegen; 0
in-corpus-Negativprobes; `answerability_status` in jedem Response; aktuelles,
verifiziertes Vollbackup; `/live` < 100 ms unter Last.

**Nicht Erfolgskriterien:** mehr Tests, mehr Tools, mehr UI-Flächen. Die vorhandenen
1.904 Tests sind kein Qualitätsbeweis; sie sind die Eintrittskarte.

---

## 6. Grenzen dieser Bewertung

- Kein echter Screenreader, kein Firefox/WebKit, kein 200-%-Zoom in dieser Runde.
- Kein vollständiger Rescan, kein mutierender Betriebstest gegen `./data`.
- Kein Soak-/Leak-Test, kein Heap-Dump; Speicheraussagen sind Arbeitswerte.
- Support@1/@5 ist konzeptionell empfohlen, aber noch nicht produktweit gemessen.
- Die Per-Produkt-Metriken stammen aus kleinen, kuratierten Sets; sie sind ein
  Signal, kein Beweis für Generalisierung.
- Ein Teil der Evidenz ist datiert (Eval-Report, Duplicate-Report, Vor-Audit); wo
  möglich, wurde sie in dieser Sitzung reproduziert. Nicht reproduzierte Punkte sind
  als `NOT_TESTED` markiert.

**Fazit:** RAG-MCP ist technisch und konzeptionell auf einem guten Weg. Der größte
Hebel ist nicht ein neues Feature, sondern die **Ehrlichkeit und Konsistenz der
Aussage**, was das System belegt – und die **Kosten**, die ein Agent dafür zahlt.

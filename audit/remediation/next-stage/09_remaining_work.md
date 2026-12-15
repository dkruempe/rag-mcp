# 09 — Verbleibende Arbeit und Fortsetzungsstand

## Erledigt in diesem Auftrag

- W1-3 (Deutsch), W1-6 (Holdout), W2-1 (Planer), W3-1/W3-2 (Provider/Verifier),
  W4-1 (429), W4-3 (Doctor), W0-Nachbesserungen (Backup-Alter, `/live`/`/ready`).
- W1-1/W1-2/W1-4/W1-5/W2-2/W2-3/W2-4/W2-5/W4-6 als PARTIAL mit Code+Tests.
- Boilerplate-Liste erweitert; `DuplicateReport` bleibt nicht-destruktiv.

## Offene IDs und konkreter nächster Schritt

| ID | Nächster Schritt (konkret) | Blockade |
|---|---|---|
| W1-1 | Produkt-DF-Statistik aus dem Index je Produkt vorberechnen (Term → docFreq je Produkt), im Planer als Prior verwenden, auf dem Holdout messen. Ziel: IBM unscoped ≥ 0,90/0,75 ohne Mixed-Verlust. | keine technische; Messzeit |
| W1-2 | z/OS-Korpus entscheiden (Admin/Commands ingestieren) oder `db2-zos` im UI/Agenten sichtbar als „Codes only“ labeln. | Produkt-/Lizenzentscheidung |
| W1-4 | Evidenzaggregation aus W2-2 in den Kern heben; Teilantworten mit eigenem `support` und `comparison`-Struktur. | W2-2 |
| W1-5 | `duplicate-report` um einen Review-Plan (keep/drop/disable) erweitern; danach Backup + Rescan in `kb-work-home`. | Freigabe für Korpusänderung |
| W2-2 | 2–4 Query-Varianten (Original, Identifier, deutsch, je Produkt) + RRF-Merge mit `matched_variant`; Property-Test für stabile Cluster. | keine |
| W2-3 | Wertkonflikte Stufe 2 (gleiche Entität, unterschiedliche Zahl/Code) auf dem Holdout evaluieren; nur Marker, kein Urteil. | Evaluationsset |
| W2-4 | Follow-up-Vorschläge aus `plan.ambiguities` und fehlenden Entitäten in `suggestions` vereinheitlichen; keine Historie ohne Datenschutzentscheidung. | keine |
| W2-5 | „Mehr aus diesem Dokument/Abschnitt“ über `also_in` und Nachbarsektionen im Reader/Agenten. | keine |
| W3-3/W3-4 | Ollama mit einem geprüften Modell starten, 50 Antworten manuell prüfen, Citation-Precision/Unsupported messen; erst bei ≥ 90 %/≤ 5 % `kb_answer` freigeben. | lokale Ollama-Instanz |
| W4-2 | Retention-Service mit Dry-Run, Grace-Period, Leer-Tabellen-Guard und Restore-Drill; Schema unverändert. | keins, aber sorgfältige Tests |
| W4-4 | Schema-Migration `document.page_count`/Outline-Tabelle, Ingest-Extraktion, Test-PDF, Rescan-Plan. | Wartungsfenster/Rescan |
| W4-5 | Read-only Aggregat aus `admin_job` + Batch-Executions, ein API-Endpunkt, dann UI. | keine |
| W4-6 | Dashboard-API um Backup-Alter/Verify/Health/letzte fehlgeschlagene Jobs; 7-Tage-Warnung; Playwright-Test. | keine |

## Aktueller Änderungsstand

- Neue Pakete: `io.github.dkruempe.kb.answer`, `QueryPlanner`,
  `McpConcurrencyFilter`, `HealthEndpoints`, Holdout-Dateien/Skripte.
- Neue Tests: `QueryPlannerTest`, `AnswerVerifierTest`, `McpConcurrencyFilterTest`,
  `HoldoutFreezeTest`, erweiterte Contract-/Service-Tests.
- `mvn -B -ntp verify`: **1943 Tests, 0 Failures, 12 skipped, PMD grün**.
- Docs-Gates grün; Testzahl in README/AGENTS auf 1943 aktualisiert.

## Bekannte Blockaden

1. **Keine lokale Ollama-Instanz** → W3-Synthese bleibt deaktiviert; keine
   erfundenen Qualitätszahlen.
2. **Kein Produktiv-Rescan/keine Retention-Löschung** ohne Freigabe; alle
   mutierenden Drills gehören in `kb-work-home`.
3. **`db2-zos` ist Codes-only**; die Korpusentscheidung ist offen.
4. **W1-1-Ziel** ist mit den getesteten Hebeln nicht erreicht; der nächste
   Schritt ist die Produkt-DF-Statistik, nicht weitere Regexe.

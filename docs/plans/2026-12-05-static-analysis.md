---
status: active
updated: 2026-12-05
supersedes: []
---

# Statische Analyse: PMD als Standard-Gate

Ziel: Coding-Standards prüfbar machen — zuerst Korrektheit, Robustheit und
Ressourcenverhalten, nicht Formatierung. Reviews sollen über Architektur reden, nicht über
Dinge, die ein Werkzeug findet.

## Ausgangslage

- Die CI prüft Tests, Doku-Struktur und -Anker, Eval-Fixtures, Testzahl, Shell-Skripte,
  Workflows und den Image-Build. CodeQL läuft, findet aber nur Sicherheitsmuster.
- Es gibt keine Regelprüfung des Java-Codes. Stilfragen hängen vollständig am Review.
- Der Code ist gewachsen (Batch, Lucene, MCP, Web, Ingest) und enthält viel
  Ressourcen-Handling (Dateien, Zip, HTTP, JDBC), wo Standardregeln echten Nutzen haben.

## Entscheidung

1. **PMD 7** (über `maven-pmd-plugin`) mit einem kuratierten Regelsatz in
   `config/pmd/ruleset.xml`. Kein „alles an": jede Kategorie wird bewusst gewählt.
2. **Bindung an `verify`.** Damit schlägt der Verstoß lokal und im CI-`build`-Job fehl,
   nicht erst im Review. Kein separater Job nötig, `build` bleibt der Pflicht-Check.
3. **Gate auf Priorität 1–2** (`failurePriority=2`). Das sind Fehler- und
   Robustheitsregeln. Priorität 3–5 wird zunächst nur berichtet und schrittweise
   hochgezogen.
4. **Suppression nur mit Begründung** in `config/pmd/suppressions.xml`, nie inline ohne
   Kommentar. Jede Suppression nennt Regel und Grund.

## W1 Regelsatz

| Kategorie | Aufnahme | Begründung |
|---|---|---|
| `errorprone` | vollständig | Doppelte Gleichheit, leere Catches, `System.exit`, fehlerhafte `equals`/`clone` |
| `bestpractices` | vollständig | Unbenutzte Variablen/Imports, Ressourcen, `StringBuffer`, Array-`toString` |
| `multithreading` | vollständig | Der Code hat Thread-Pools, Executors und Listener |
| `performance` | ausgewählte Regeln | Nur klare Fälle (`StringInstantiation`, `ConsecutiveLiteralAppends`) |
| `design` | ausgewählte Regeln | `CyclomaticComplexity`/`NPathComplexity` mit realistischen Schwellen, `CognitiveComplexity` |
| `codestyle` | **nicht** | Formatierung ist kein Gate; 4-Leerzeichen/100 Spalten bleiben Review-Sache |

Der Regelsatz nennt jede Ausnahme mit einem Kommentar, damit die nächste Änderung nicht
rät.

## W2 Inventar und Abarbeitung

1. `mvn -B -ntp pmd:check` laufen lassen, Befunde nach Regel zählen.
2. Mechanische Befunde direkt beheben (unbenutzte Importe/Variablen, `StringBuffer`,
   fehlende `@Override`, `CloseResource`).
3. Architekturbedingte Befunde (z. B. bewusst langlebige Mapper, statische Builder)
   begründet supprimieren.
4. Verbleibende Befunde der Priorität 3+ als Backlog in diesem Plan notieren, nicht
   blockieren.

**Ergebnis 2026-12-05:** Erster Lauf 240 Befunde, alle Priorität 1–2. Nach Triage:

| Regel | Anzahl | Behandlung |
|---|---|---|
| `GuardLogStatement` | 153 | ausgeschlossen (SLF4J-Parameterlogging; als engere Regel im Backlog) |
| `SystemPrintln` | 38 | ausgeschlossen (CLI-Ausgabe ist der Zweck dieser Klassen) |
| `AvoidUsingVolatile` | 38 | ausgeschlossen (`volatile` bewusst für Sichtbarkeit) |
| `ReturnEmptyCollectionRatherThanNull` | 4 | inline `// NOPMD` mit Grund (Null ist Vertrag: Lookup fehlgeschlagen, nicht paginiert, nicht vorhanden, singuläre Matrix) |
| `ImplicitFunctionalInterface` | 3 | `@FunctionalInterface` ergänzt |
| `AvoidBranchingStatementAsLastInLoop` | 3 | ausgeschlossen (Early Return im Suchloop ist die klarste Form) |
| `MoreThanOneLogger` | 1 | `@SuppressWarnings("PMD.MoreThanOneLogger")` — Audit-Logger bewusst getrennt |

Stand: `pmd:check` meldet 0 Befunde, `mvn -B -ntp verify` grün. Backlog: eine engere
`GuardLogStatement`-Variante (nur teure Argumente) und die Regeln der Priorität 3–5, die
erst nach leerem Backlog ins Gate wandern.

## W3 Integration

- `pom.xml`: Plugin mit fester Version, Regelsatz, `targetJdk=21`, `failurePriority=2`,
  `printFailingErrors`, Analyse-Cache.
- `CONTRIBUTING.md`: PMD in der Prüftabelle.
- `docs/DEVELOPMENT.md`: Abschnitt „Static analysis" mit lokalem Aufruf und der
  Suppression-Regel.
- `AGENTS.md`: Regel im Build-/Testabschnitt.
- `CHANGELOG.md`: Eintrag unter „Added".

## W4 Ausblick

Weitere Werkzeuge erst, wenn PMD stabil grün ist und der Regelsatz nicht mehr wöchentlich
angefasst wird:

- **Checkstyle** nur für Struktur (Importsortierung, Whitespace) — optional, weil es
  viele bestehende Zeilen berührt.
- **SpotBugs** für Bytecode-Muster (Null-Checks, Ressourcen) — eigener Plan, weil die
  Trefferquote und die Suppressionsmenge erst gemessen werden müssen.
- **Error Prone** nur, wenn der Compiler-Hook in einer eigenen CI-Stufe messbar bleibt.

Kriterium für jedes weitere Werkzeug: ein Lauf unter einer Minute, null Bauchschmerzen im
Regelsatz, und die Befunde passen in einen Satz.

## Abnahme

- `mvn -B -ntp verify` grün inklusive PMD; CI-`build`-Job grün.
- Keine Suppression ohne Begründung; Regelsatz und Suppressionsdatei sind kommentiert.
- Doku und CHANGELOG aktualisiert.

## Nicht im Scope

- Formatierung (Checkstyle), SpotBugs, Error Prone.
- Testquellen (`includeTests=false`): Testcode darf pragmatisch bleiben.
- Neue Regeln, die nur Stilfragen betreffen.

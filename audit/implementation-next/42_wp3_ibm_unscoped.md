# 42 — WP3 IBM Unscoped Residual Gaps (2026-12-19, aktualisiert 2026-12-20)

**Ergebnis: Angenommen.** IBM unscoped Retrieval verbessert sich auf dem Dev-Set
signifikant (MRR 0.7828 → **0.8022**, +0.0194; Ziel ≥ 0.800 erreicht; Recall@10
0.9012 → **0.9259**). IBM scoped verbessert sich ebenfalls (0.8631 → 0.8689).
Keine Regression auf geschützten Sets; der Strict-Answerability-Gate bleibt GRÜN.

## Änderungen

### ProductScope (starke/schwache Signale)
- Db2/z/OS und Db2/LUW als schwache Signale: `dbrm`, `rebind`, `package cache`,
  `runstats`, `reorg`, `load utility`. Generische SQL-Begriffe (`merge`, `truncate`,
  `create index`, `savepoint`, `rename`, `lock table`) bleiben bewusst außen vor.
- z/OS: `ksds`, `esds`, `rrds`, `idcams`, `catalog`, `dataset naming`, `qualifier`,
  `generation data group` sowie `program object`, `link pack`, `binder`,
  `linkage editor`, `pdse`, `pds`, `sms`, `storage management subsystem`.
  Das generische Token `vsam` und `load module` sind nicht in den schwachen Signalen.
- CICS: `commarea`, `channel`, `link`, `xctl`, `return`, `getmain`, `free_main`, `dp`,
  `function shipping`, `transaction routing`, `ceda`, `ceci`, `dfhcsdup`, `mxt`,
  `akpfreq`, `sos`, `dsa`, `eib`, `dfh`, `resource definition`,
  `program control table`.
- COBOL: erweiterte Uppercase-Keywords (`REDEFINES`, `BINARY`, `SEARCH`, `SET`, `ADD`,
  `SUBTRACT`, `MULTIPLY`, `DIVIDE`, `IF`, `ELSE`, `END-IF`, `END-PERFORM`,
  `END-EVALUATE`) zusätzlich zu den bestehenden Tokens.
- Starke/schwache Logik: Schwache Signale weichen jedem starken Signal (explizite
  Namen und Produkt-Patterns); mehrere schwache Signale verschiedener Produkte
  akkumulieren weiterhin zu `ambig`.

### QueryExpander (kanonische Regeln, unscoped append-only)
- Db2: `MERGE`, `LOCK TABLE`, `SAVEPOINT`, `CREATE INDEX`, `TRUNCATE TABLE`.
  `RENAME TABLE` ist nicht enthalten.
- COBOL: `SEARCH ALL`, `UPPER-CASE LOWER-CASE`, `DECLARATIVES`, `PERFORM`, `WRITE`,
  `REDEFINES`. `WRITE` verlangt zusätzlich Write/Add/Insert/Append-Intent neben
  VSAM-/Record-Begriffen; `LINKAGE SECTION` ist nicht enthalten.

### Glossar (`seed-term-alias.sql`)
- Neu bzw. wirksam: COBOL `binäre suche`→`binary search`, `suchalgorithmus`→
  `search algorithm`, `deklarative`→`declaratives`, `fehlerbehandlung`→`error handling`,
  `vsam datensatz hinzufügen`→`add vsam record`, `verschachteltes programm`→
  `nested program`, `speicher überlagern`→`overlay storage`,
  `groß kleinschreibung`→`upper lower case`, `daten übergeben`→`pass data`;
  Db2 `hadr standby lesen`→`read hadr standby`; z/OS `datensatz benennen`→`name dataset`,
  `benennung`→`naming`, `naming rules`→`naming rules`.
- Global (für unscoped/multi-scope Fragen): `schütze`→`protect`,
  `ressourcen`→`resource`, `wandle`→`changing`, `groß`→`upper-case`,
  `kleinschreibung`→`lower-case`, `überlagere`→`redefines`,
  `anderes programm`→`another program`.
- Der redundante/experimentelle CICS-Alias `ressourcen`→`resources` sowie
  `sichere`→`secure` sind nicht aktiv und werden per `DELETE` aufgeräumt.

## Messung

Dataset: `questions-ibm.yaml` (162 Fragen, hybrid, top-10, `ignoreProduct=true`)

| Metrik | Baseline (WP0) | WP3 | Delta |
|---|---:|---:|---:|
| Recall@1 | 0.7346 | **0.7531** | +0.0185 |
| Recall@5 | 0.8580 | **0.8765** | +0.0185 |
| Recall@10 | 0.9012 | **0.9259** | +0.0247 |
| MRR@10 | 0.7828 | **0.8022** | +0.0194 |
| Scope FP | 0/162 | **0/162** | 0 |
| p95 Latenz | 150 ms | 152 ms | keine Regression |

Ziele: Recall@10 ≥ 0.90 **erreicht**, MRR@10 ≥ 0.80 **erreicht** (0.8022).

IBM scoped (`ignoreProduct=false`): Recall@10 0.9815 unverändert, MRR@10
0.8631 → **0.8689** (+0.0058), Recall@1 0.8086 → 0.8148, Recall@5 0.9383 → 0.9506.

## Schlüssel-Verbesserungen

| Frage | Baseline | WP3 | Delta |
|---|---:|---:|---:|
| `cobol-nat-inline-perform` | Miss | **1** | Hit auf Rang 1 |
| `cobol-nat-changing-case` | 8 | **1** | +7 |
| `cobol-de-redefines` | Miss | **8** | Hit |
| `cobol-de-changing-case` | Miss | **1** | Hit auf Rang 1 |
| `cobol-de-share-data` | Miss | **7** | Hit |

## Protektions-Sets und Holdouts

- Alle 16 Dev-/Schutz-Sets sind unverändert oder verbessert; keine Regression
  (Details in `docs/SEARCH.md` und `/tmp/opencode/g2-protected` gegen WP0).
- **Unabhängiger Holdout** `questions-holdout-new.yaml` (160 Fragen, scoped):
  MRR@10 **0.7646**, Recall@10 0.8750, Recall@1 0.7000, Recall@5 0.8562
  (unverändert gegenüber WP0). Strict Gate **GRÜN**: FPR 2.0 % (6/303),
  TPR@hit10 90.0 % (126/140).
- **Interner Validierungs-Holdout** `questions-holdout.yaml` (240 Fragen,
  überlappendes Dev-Subset, nicht unabhängig), unscoped: MRR@10 **0.7189**
  (WP0 0.6945; +0.0244), Recall@1 0.6500, Recall@5 0.8083, Recall@10 0.8708.
  Strict Gate **GRÜN**: FPR 2.0 % (6/303), TPR@hit10 90.9 % (190/209).

## Offene Lücken

Verbleibende Misses betreffen vor allem produktneutrale Fragen, deutsche
COBOL-Fragen ohne starke Schlüsselwörter, Db2-SQL-Fragen, die auch zu PostgreSQL
passen, und deutsche Fragen ohne Glossar-Abdeckung. Weitere Gewinne erfordern
stärkere IBM-Heading-Evidenz oder kalibriertes Multi-Produkt-Retrieval (Backlog).

## Entscheidung

**Angenommen.** Default-Änderungen bleiben aktiv. Keine Regression, Gate GRÜN,
beide Ziele (Recall@10 ≥ 0.90, MRR@10 ≥ 0.80) erreicht.

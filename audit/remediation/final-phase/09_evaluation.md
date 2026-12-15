# 09 — Evaluation und Qualitätsgates

## Holdout-Schutz

| Prüfung | Ergebnis |
|---|---|
| Datei | `src/main/resources/eval/holdout/questions-holdout.yaml` (240 Fragen) |
| Manifest | `holdout.sha256` (`a7b26905…27e57a`) |
| Gate | `scripts/check-holdout.sh` → OK |
| Test | `HoldoutFreezeTest` (SHA-256, 240 Fragen, Produktverteilung) |
| Optimizer | nutzt den Holdout nicht (`build-holdout.py`, Seed `20261214`, getrennt von Tune/Validate) |
| Änderung | keine; der Holdout wurde nur lesend für die finale Bestätigung verwendet |

Die Produktverteilung hat bekannte Datenlücken (`db2` 6, `db2-zos` 3, `spring-boot` 6
Fragen statt 15), weil der kuratierte Quellbestand nicht mehr hergibt. Das ist im Test
und im Bericht festgehalten, nicht kaschiert.

## Verwendete Datensätze

- **Entwicklung/Validierung:** IBM 162, Mixed 20, Spring Boot 33, Spring Batch 23,
  IBM chunking 29, Deutsch 35, Cross-product 8.
- **Bestätigung:** Holdout 240, einmalig nach dem Einfrieren der Schwellen.
- **Scoped-Bestandsschutz:** IBM 162 scoped bleibt 0,969/0,852 (unverändert; ein
  explizites Produkt überspringt die Evidenzschicht).

Jede Messung nennt den Fingerprint
`97313:6243:24178:a20a203e…ff464a`; Zahlen über verschiedene Korpora sind nicht
vergleichbar.

## Metriken (unscoped hybrid, top-10)

| Set | Recall@10 | MRR@10 |
|---|---:|---:|
| Holdout aus | 0,700 | 0,524 |
| **Holdout ein** | **0,758** | **0,603** |
| IBM 162 aus → ein | 0,747 → 0,784 | 0,565 → 0,626 |
| Mixed 20 aus → ein | 0,900 → 0,950 | 0,800 → 0,850 |
| Spring Boot aus → ein | 0,818 → 0,879 | 0,656 → 0,712 |
| Spring Batch aus → ein | 0,826 → 0,957 | 0,743 → 0,922 |
| IBM chunking aus → ein | 0,862 → 0,862 | 0,759 → 0,776 |
| Deutsch aus → ein | 0,657 → 0,657 | 0,493 → 0,493 |
| Cross-product aus → ein | 0,750 → 0,750 | 0,363 → 0,363 |

## Holdout-Stratifizierung (Produkt)

| Produkt | n | aus R/M | ein R/M |
|---|---:|---|---|
| cics | 15 | 0,933/0,781 | 0,933/0,781 |
| clean-code | 15 | 0,467/0,467 | 0,600/0,600 |
| cobol | 15 | 0,533/0,342 | 0,667/0,583 |
| db2 | 6 | 0,333/0,200 | 0,333/0,200 |
| db2-luw | 15 | 0,533/0,489 | 0,533/0,533 |
| db2-zos | 3 | 0,667/0,667 | 0,667/0,667 |
| docker | 15 | 0,867/0,619 | 0,867/0,683 |
| gradle | 15 | 0,800/0,491 | 0,800/0,491 |
| home-assistant | 15 | 0,600/0,442 | 0,733/0,575 |
| junit | 15 | 0,733/0,521 | 0,733/0,521 |
| kubernetes | 15 | 0,800/0,592 | 1,000/0,730 |
| maven | 15 | 0,867/0,478 | 0,933/0,594 |
| postgresql | 15 | 0,200/0,167 | 0,200/0,167 |
| spring-batch | 15 | 0,933/0,761 | 0,933/0,836 |
| spring-boot | 6 | 0,333/0,333 | 0,333/0,333 |
| typescript | 15 | 0,800/0,624 | 0,933/0,813 |
| zos | 15 | 0,867/0,639 | 0,933/0,706 |
| ohne Produkt-Metadaten | 15 | 0,867/0,621 | 0,933/0,688 |

Kein Segment verliert; neun verbessern sich. Die schwachen Segmente (postgresql 0,20,
db2 0,33, spring-boot 0,33) sind Datenlücken bzw. Fragen ohne eindeutiges Ziel und
bleiben offen; das Ziel 0,90/0,75 für **IBM unscoped** ist mit 0,784/0,626 noch nicht
erreicht (siehe 11 und 13).

## Produktzuordnung und Ambiguität

Opt-in-Audit über 288 produktneutrale Fragen (Holdout + IBM): 109 `CLEAR`
Entscheidungen, davon 106 korrekt (**97,2 %**; ohne die zwei Fragen ohne Gold-Produkt
106/107 ≈ 99 %). 105 Fragen bleiben bewusst `AMBIGUOUS`, 60 `WEAK`, 14 `NONE`; 0
Konflikte. Die hohe Enthaltungsrate ist das Designziel: lieber unscoped als geraten.

## Answerability

Unverändert aus der Vorrunde: 303 Probes, FPR 2,31 % (CI 1,12–4,69 %), TPR 93,63 %
(88,67–96,5 %), Support@1 0,926 / @5 0,936. Diese Runde hat die Gate-Logik nicht
verändert.

## Kosten

| Messung | vorher | nachher |
|---|---:|---:|
| IBM unscoped p95 | 160 ms | 137 ms |
| Mixed unscoped p95 | 230 ms | 223 ms |
| Holdout p95 | 131 ms | 133 ms |
| Tool-Surface | 6 Tools | 6 Tools (unverändert) |

Der Produkt-Evidenz-Layer kostet einen Posting-Count pro Term/Produkt, gecacht pro
Index-Generation; der gemessene p95-Zuwachs liegt im Rauschen.

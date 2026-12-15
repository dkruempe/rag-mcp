# 04 — Kennzahlen- und Reportintegrität

**Prüfgegenstand:** Retrieval-, Answerability- und Produktzuordnungszahlen der
Abschlussberichte; Nenner, Konfidenzintervalle, Korpus-Fingerprints, Fixture-Versionen
und Holdout-Integrität.

## 1. Produktzuordnung: korrekte Nenner

Der bisherige Satz „109 CLEAR-Entscheidungen, 97,2 % korrekt, 106/107 ohne zwei Fragen
ohne Gold-Produkt“ war **nicht falsch gerechnet, aber schlecht beschriftet**:

- 109 `CLEAR`-Entscheidungen insgesamt.
- Davon 106 korrekt → **106/109 = 97,25 %**. Das ist die Genauigkeit über alle
  Entscheidungen, inklusive der zwei Fragen, deren Gold-Datensatz selbst kein Produkt
  trägt. Diese zwei können von der Evidenz nicht „richtig“ zugeordnet werden; sie als
  Fehler zu zählen ist konservativ, aber nicht die entscheidungsbezogene Precision.
- Auf den Fragen **mit** Gold-Produkt: 109 − 2 = 107 Entscheidungen, davon 106 korrekt
  → **106/107 = 99,07 %**.
- Die einzige echte Fehlzuordnung mit Gold-Produkt war `de-free-properties`
  (`postgresql` statt `spring-boot`).

Nach der Analyzer-Korrektur dieser Runde:

| Kennzahl | Wert |
|---|---:|
| betrachtete produktneutrale Fragen | 288 |
| `CLEAR`-Entscheidungen | **112** |
| korrekt insgesamt | **109** |
| Genauigkeit insgesamt | **109/112 = 97,32 %** |
| Fragen mit Gold-Produkt | **110** |
| korrekt auf Gold-Produkt | **109** |
| Genauigkeit gelabelt | **109/110 = 99,09 %** |
| Fragen ohne Gold-Produkt | 2 |
| `AMBIGUOUS` / `WEAK` / `NONE` / `CONFLICT` | 105 / 57 / 14 / 0 |
| neue Fehlzuordnungen | **0** |

**Regel für künftige Reports:** Die Gesamtgenauigkeit und die gelabelte Genauigkeit
müssen getrennt ausgewiesen werden. Fragen ohne Gold-Produkt gehören in den
Gesamt-, aber nicht in den Precision-Nenner der gelabelten Entscheidungen.

## 2. Answerability: Konfidenzintervalle

Frischer Lauf dieser Runde auf demselben Fingerprint, 162 IBM-Goldfragen + 303
Negativ-Probes, `strict`-Gate:

| Kennzahl | Wert | 95-%-Wilson-Intervall |
|---|---:|---:|
| Negativ-Probes | 303 | – |
| abgelehnt | 298 | – |
| False-Positive-Rate | **1,65 %** (5/303) | **0,71 % – 3,80 %** |
| Positives mit Treffer | 157 | – |
| davon answerable | 147 | – |
| True-Positive-Rate | **93,63 %** (147/157) | **88,67 % – 96,50 %** |
| Support@1 (Proxy) | 0,9259 | – |
| Support@5 (Proxy) | 0,9363 | – |

Der ältere Referenzlauf meldete FPR **2,31 %** (CI 1,12–4,69 %) bei gleicher TPR. Beide
Läufe nutzen denselben Korpus-Fingerprint und dieselben 303 Probes; der Unterschied ist
damit ein aktueller Messwert, aber **kein isolierter A/B-Nachweis** einer einzelnen
Ursache. Ein separater Baseline-Lauf mit dem alten Jar wurde in dieser Runde nicht
wiederholt. Beide Werte bleiben dokumentiert; es wird nicht der bessere Wert allein
zitiert. Die Probes sind keine
unabhängige Zweitannotation; das Review-Paket mit 100 Fragen und der offene κ-Punkt
bleiben bestehen.

## 3. Recall/MRR und Nenner

| Set | Fragen | gültig | Recall@10 | MRR@10 |
|---|---:|---:|---:|---:|
| Holdout 240 | 240 | 240 | 0,7583 (182/240) | 0,6029 |
| IBM 162 unscoped | 162 | 162 | 0,7901 (128/162) | 0,6320 |
| IBM 162 scoped | 162 | 162 | 0,9691 (157/162) | 0,8523 |
| Mixed 20 | 20 | 20 | 0,9500 | 0,8500 |
| Spring Boot 33 | 33 | 33 | 0,8788 | 0,6969 |
| Spring Batch 23 | 23 | 23 | 0,9565 | 0,9217 |
| IBM chunking 29 | 29 | 29 | 0,8621 | 0,7759 |
| Deutsch 35 | 35 | 35 | 0,6571 | 0,4927 |
| Cross-product 8 | 8 | 8 | 0,7500 | 0,3628 |

- Recall@10 ist `Treffer in top-10 / gültige Fragen`; MRR@10 ist der Mittelwert von
  `1/rank` mit 0 für Misses. Die Nenner sind oben explizit genannt.
- Nicht vergleichbar sind die p95-Werte aus verschiedenen Läufen (ONNX-Warmup, Cache,
  Reranker, Last); sie werden nicht als Verbesserung/Regression interpretiert.
- Die frühere Aussage „1943 Tests / 12 skipped“ und spätere „2020 / 13 skipped“ waren
  unterschiedliche Stände; der finale Stand dieser Runde ist **2037 Tests, 0 Failures,
  13 skipped**.

## 4. Korpus- und Fixture-Identität

| Objekt | Wert |
|---|---|
| Korpus-Fingerprint (alle Eval-Reports) | `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a` |
| Holdout-Datei | `questions-holdout.yaml` |
| Holdout-SHA-256 | `a7b26905ee359854ef7ecdfebf35de5ed1ba542587814415f9868ca57827e57a` |
| Holdout-Test | `HoldoutFreezeTest`, 240 Fragen, `check-holdout.sh` OK |
| IBM-Eval-Datei-SHA | `0362f90b…e5ebc5` |
| Answer-Review-Set | `questions-answer-review.yaml`, 50 Fragen, SHA `4d20f742…27932ad` |
| Eval-Fixtures | `scripts/check-eval-fixtures.sh` → 39 YAML-Sets identisch in `main`/`test` |

Der Holdout wurde nicht zum Tuning verwendet. Er wurde nach dem Einfrieren der
Parameter einmal bestätigend gemessen; das Ergebnis ist exakt die Referenz
**0,758/0,603** mit identischem Fingerprint und identischer Eval-Datei-SHA.

## 5. Gemeldete vs. tatsächliche Grenzen

| Behauptung | Prüfung |
|---|---|
| „109 CLEAR, 97,2 %, 106/107 ohne zwei Fragen ohne Gold“ | Rechnerisch korrekt; die 97,2 % sind der Gesamt-, nicht der gelabelte Nenner. Korrigiert dokumentiert. |
| „Answerability FPR 2,31 % / TPR 93,63 %“ | TPR reproduziert. FPR im aktuellen Lauf 1,65 %; beide Läufe auf 303 Probes. Nicht als unveränderte Zahl weitergeführt. |
| „Holdout 0,758/0,603“ | Exakt reproduziert, SHA/Fingerprint unverändert. |
| „Kein Segment verliert“ nach Produktprior | Für den Produktprior-Lauf korrekt; die spätere Analyzer-Korrektur hat eine einzelne Spring-Boot-Rangposition gekostet. Wird in `03` getrennt ausgewiesen. |
| „Payload 5.917 Zeichen / 6 Tools“ | MCP-Contract-Gate ist in `08` erneut ausgeführt; die Tool-Anzahl bleibt 6. |

## 6. Bewertung

Die Zahlen sind nach Korrektur der Nenner und mit expliziten CIs nachvollziehbar. Die
wichtigste methodische Korrektur ist die Trennung von Gesamt- und gelabelter
Produktzuordnungsgenauigkeit. Die wichtigste inhaltliche Korrektur ist die
Holdout-Disziplin: Der Holdout bestätigt den Produktprior-Stand, nicht die spätere
Identifier-Korrektur; beide werden getrennt berichtet.

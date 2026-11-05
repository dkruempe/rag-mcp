---
status: active
updated: 2026-11-05
supersedes: []
---

# Plan: strict answerability gate (2026-11-05)

**Bezug:** [Dokumentations-Hub](../README.md) · [SEARCH.md](../SEARCH.md) ·
[Answerability-Plan 2026-10-30](2026-10-30-answerability.md) ·
[Entscheidung 2026-10-31](../decisions/2026-10-31-answerability.md)

## Ziel

Falsche `answerable=true`-Urteile entfernen, ohne echte Antworten zu verlieren
und ohne einen zweiten Retrieval-Pfad, ein Modell oder einen Cross-Encoder im
Antwortpfad. Das Gate muss auf einem 4-Core-Xeon von 2013 mit 32 GB RAM im
Millisekundenbereich bleiben.

Erreichtes Ziel auf dem gepaarten Regressionsset:

| Gate | FPR | TPR |
|---|---:|---:|
| `v1` | 30,0 % | 90,6 % |
| `mixed` (bisheriger Default) | 16,0 % | 90,6 % |
| **`strict` (neuer Default)** | **1,3 %** | **90,6 %** |
| `v2` | 8,0 % | 75,5 % |
| `calibrated` @0,9091 | 0,7 % | 33,3 % |

300 verifizierte Negativ-Sonden + 159 IBM-Goldfragen mit Treffer in Top 10,
Hybrid, gleicher Lauf. `strict` senkt die False Positives von 48 auf 4 und
behält jeden echten Treffer. Spring Boot (33 Fragen) und Spring Batch (22
Fragen) bleiben ebenfalls bei ihrer bisherigen TPR (26/33 und 20/22).

## Idee

Die Coverage-Gates beantworten die falsche Frage. Bei einem Near-Miss wie
`spring.jpa.ddl-auto` matcht die Passage über
`spring.jpa.hibernate.ddl-auto` fast jedes Wort. Nicht die Prosa ist das
Problem, sondern die **genannte Entität**: Sie fehlt. `strict` prüft deshalb
zusätzlich, ob die technische Entität der Frage in der Evidenz vorkommt.

Erkannte Entitäten (nur query-seitig, kein Indexzugriff):

- dotted key / Pfad: `spring.config.import`, `logging.group` (auch als Präfix
  eines Kind-Keys `logging.group.web`);
- Underscore-Identifier: `DB2_PARALLEL_SCAN_LEVEL`, `MON_GET_LOCKS`;
- Zuweisung: `DISP=HOLD`, `sysplex=filesys`;
- Kommando-Phrase: `EXEC CICS DELETE FILE`, `TSO RECOVER DATASET`;
- lowerCamelCase: `passwordEncoder`, `maxLifetimeMs`;
- Produkt-/Eigenname: `Helidon`, `InnoDB` (nicht bei deutschen Fragen);
- Code: `COMP-7`, `SQLCODE -803`;
- qualifizierte Nummer: `SMF record type 512`.

Zusätzlich gilt: ein **technisch geformtes** Query-Token, das im ganzen Korpus
nicht vorkommt (z. B. `CHAP`), kann kein Bestandteil einer belegten Antwort
sein. Reine Prosa-Wörter sind ausgenommen, weil der Body-Term-Statistik
Bindestriche nicht splittet und sonst gültige Antworten wie
`pseudo-conversational` verlöre.

Kommando-Evidenz darf über die reine Phrase hinaus auch die Option ohne
`EXEC CICS`-Präfix nennen: Die CICS-Doku hat eine Überschrift `RETURN
IMMEDIATE` und Prosa über "the immediate option on the RETURN command". Genau
dieser Fall würde sonst als False Negative verloren gehen.

Deutsche Fragen überspringen die Eigennamen- und Vokabularprüfung, weil die
Evidenz englisch ist. Die harten Identifier-Regeln bleiben aktiv.

## Kosten

Kein zusätzlicher Retrieval-Aufruf, kein Modell, kein Cross-Encoder. Pro Query
nur:

- ein paar reguläre Ausdrücke und Substring-Checks über die Top-5-Bodies und
  Top-10-Snippets (wenige KB);
- die bereits für `v2`/`calibrated` vorhandene Lucene-Termstatistik (eine
  Lookup pro Query-Token), um technische OOV-Token zu erkennen.

Damit bleibt das Gate auf dem Zielserver im einstelligen Millisekundenbereich;
die p95 der Eval-Läufe wird von der Suche dominiert (IBM 97 ms, Spring Boot
93 ms, Spring Batch 170 ms).

## Rest-False-Positives

Vier Sonden bleiben `answerable=true`:

| Sonde | Grund |
|---|---|
| `nm-sb-15` | `spring.mvc.view.prefix` steht in der Evidenz; die Sonde ist nach dem Spring-Ingest wahrscheinlich stale |
| `off-en-47` | `InnoDB` steht in der Evidenz (MySQL-Vergleich); Anker ist nicht mehr korpusfremd |
| `off-en-90` | `surface code` ist reine Prosa; die OOV-Regel greift bewusst nicht |
| `nm-zos-09` | `JCL SCHEDULE` ist ein Upper-Case-Keyword ohne erkannte Kommando-Form |

Vor dem nächsten Default-Freeze müssen diese vier Sonden mit
`-Dkb.verify.probes=true` revalidiert, relabelt oder retired werden. Sie sind
kein Grund, die Präzisionsregeln zu lockern.

## Verifikation

```bash
mvn -B -ntp test

KB_HOME=/home/dominik/rag-mcp/data java -Xmx3g -jar target/kb.jar \
  --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid \
  --kb.eval.negatives=src/main/resources/eval/answerability-negatives.yaml

KB_HOME=/home/dominik/rag-mcp/data java -Xmx3g -jar target/kb.jar \
  --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/questions.yaml \
  --kb.eval.mode=hybrid \
  --kb.eval.negatives=src/main/resources/eval/answerability-negatives.yaml
```

Die Ausgabe `Answerability: negatives … rejected … positives … answerable`
zeigt das aktive Gate; `answerability_method=term_coverage_strict` steht pro
Treffer im strukturierten Suchergebnis.

## Offen

- Frischer Holdout nach [Answerability 2026-10-30](2026-10-30-answerability.md);
  die 300 Sonden sind Regressionsschutz, kein unabhängiges Testset.
- Shadow-Lauf mit `strict` gegen `mixed` auf echten Queries, bevor der Default
  als endgültig gilt. Der Default ist bewusst schon umgestellt, weil `strict`
  auf allen drei gemessenen Goldsets dieselbe TPR hält und die FPR um 14,7 pp
  senkt.
- Revalidierung der vier Rest-Sonden.

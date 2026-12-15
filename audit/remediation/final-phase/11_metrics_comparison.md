# 11 — Metrikvergleich vorher/nachher

Korpus unverändert: 6.243 Dokumente / 97.313 Chunks, Fingerprint
`97313:6243:24178:a20a203e…ff464a`. Alle Zeilen sind in dieser Sitzung gemessen.

## Retrieval – Default-Pfad

| Set | vorher | nachher | Delta |
|---|---|---|---|
| IBM 162 scoped | 0,969 / 0,852 | 0,969 / 0,852 | 0 / 0 (Bestandsschutz) |
| IBM 162 unscoped | 0,747 / 0,565 | **0,784 / 0,626** | +0,037 / +0,061 |
| Mixed 20 unscoped | 0,900 / 0,800 | **0,950 / 0,850** | +0,050 / +0,050 |
| Spring Boot 33 unscoped | 0,818 / 0,656 | **0,879 / 0,712** | +0,061 / +0,056 |
| Spring Batch 23 unscoped | 0,826 / 0,743 | **0,957 / 0,922** | +0,131 / +0,179 |
| IBM chunking 29 unscoped | 0,862 / 0,759 | 0,862 / **0,776** | 0 / +0,017 |
| Deutsch 35 unscoped | 0,657 / 0,493 | 0,657 / 0,493 | 0 / 0 |
| Cross-product 8 unscoped | 0,750 / 0,363 | 0,750 / 0,363 | 0 / 0 |
| **Holdout 240 unscoped** | 0,700 / 0,524 | **0,758 / 0,603** | +0,058 / +0,079 |

Das ursprüngliche Ziel „IBM unscoped ≥ 0,90 / 0,75“ ist **nicht** erreicht. Belegt:
Der verbleibende Abstand liegt bei Fragen ohne Produkt- und ohne seltene
Fachterm-Evidenz sowie bei Korpuslücken (postgresql 0,20, db2 0,33 im Holdout); ein
höherer Prior würde die gemessenen Mixed-/Deutsch-Sets verschlechtern. Die
Bewertungsgrundlage wurde nicht verändert.

## Multi-Query (opt-in, Default aus)

| Set | Single | Multi-Query |
|---|---|---|
| IBM 162 | 0,747 / 0,565 | 0,735 / 0,550 |
| Spring Boot 33 | 0,818 / 0,656 | 0,818 / 0,624 |
| Spring Batch 23 | 0,826 / 0,743 | 0,826 / 0,743 |
| IBM chunking 29 | 0,862 / 0,759 | 0,862 / 0,759 |
| Deutsch 35 | 0,657 / 0,493 | 0,657 / 0,474 |
| Mixed 20 | 0,900 / 0,800 | 0,900 / 0,805 |

## Vertrag und Kosten

| Metrik | vorher | nachher |
|---|---|---|
| MCP-Tools | 6 | 6 (unverändert) |
| `tools/list` | 5.917 Zeichen | 5.917 (Contract-Gate grün) |
| IBM unscoped p95 | 160 ms | 137 ms |
| Mixed unscoped p95 | 230 ms | 223 ms |
| Holdout p95 | 131 ms | 133 ms |
| Lucene-Chunks (Simulationskopie) | 97.313 | 97.306 nach 1 Duplikat-Drop |

## Korpus und Betrieb

| Metrik | Wert |
|---|---|
| Titel-Duplikatgruppen | 93 / 299 Dokumente / 2.927 First-Chunk-Paare |
| exakte Content-Duplikate | 1 Gruppe (1 Dokument, 7 Chunks) |
| Retention-Kandidaten (Dry-Run) | 0 von 132.964 Log-Zeilen; 0 Raw-Dateien; 6.095 Pfade geschützt |
| Backup-Warnschwelle | 7 Tage (konfigurierbar über `BackupStatus`) |
| Schema | 10 → 11 (additiv) |
| Produktzuordnung (nur CLEAR-Entscheidungen) | **106/109 = 97,2 %** korrekt; 105 ambiguous, 60 weak, 14 none |
| Tests | 1943 → 2020 (+77), 0 Failures |

## Bewertung

Die Produkt-Evidenz ist der einzige Default-Hebel mit durchgängig positivem, auf dem
Holdout bestätigtem Effekt. Multi-Query, Wertkonflikte und Retention sind implementiert
und getestet, aber bewusst nicht als Default aktiviert, weil die Messung keinen
belastbaren Vorteil zeigt (Multi-Query) oder es sich um einen mutierenden Betriebslauf
handelt (Retention).

# 01 — W1-1: Evidenzbasierte Produktpriorisierung

**Finding:** W1-1 (RET-01, RET-15) — der unscoped Pfad lag bei 0,747/0,565, weil 111 von
162 IBM-Fragen kein Produkt nennen und der Kandidatenkopf kein Produktsignal ist.

## Technisches Problem

Ein Mehrheitsprior auf den Kandidatenkopf bevorzugt das größte Produkt
(`home-assistant` mit 3.696 Dokumenten gegen `db2-zos` mit einem). Regexe auf Produktnamen
helfen nur, wenn der Name in der Frage steht. Gesucht war ein Signal aus dem Korpus
selbst, das ohne Volltextscan pro Anfrage auskommt.

## Lösung

`search/ProductEvidence` + `SearchIndex.productTermStats`:

- Pro Query-Inhaltsterm wird die **Document Frequency je Produkt** exakt über eine
  Filter-Posting-Intersection (`body`-Term ∧ `product`-Term) gezählt. Jeder Chunk trägt
  genau ein Produkt, die Produktzählungen partitionieren also die globale DF.
- Bewertung je Produkt: gewichtetes Mittel aus `ln(1 + Lift)` mit globaler IDF als
  Gewicht; Lift ist das geglättete Verhältnis der Within-Product-Rate zur Korpusrate
  (Pseudo-Dokumente `smoothing-docs=20` dämpfen Ein-Dokument-Produkte). Normalisiert auf
  den besten Wert; Korpusgröße ist kein Vorteil.
- Entscheidung: `CLEAR` nur bei Score ≥ 0,20, Coverage ≥ 0,45 und Margin ≥ 1,6 gegen den
  Zweiten. `WEAK`, `AMBIGUOUS` und `CONFLICT` scopen nicht. Ein explizit genanntes
  Produkt wird nie überschrieben; eine statistische Abweichung wird als Konflikt
  gemeldet. Die beiden Db2-Plattformen verschmelzen zum `db2`-Alias, wenn die gemeinsame
  Evidenz stärker ist.
- Kosten: ein Posting-Intersection-Count pro Term und Produkt, gecacht pro
  Lucene-Generation (max. 4.096 Terme). Ingest/`rebuild-index` erhöhen die Generation und
  invalidieren den Cache; fehlende Statistiken führen zu `NONE` und unscoped, nie zu
  einem Fehler.

Integration: `SearchService.resolveAutoScope` nutzt die Entscheidung nur, wenn die Query
kein Produkt nennt; `diagnostics=true` in `kb_search` liefert die Entscheidung samt
Top-5-Scores. Konfiguration: `kb.search.product-evidence-*`; **Default jetzt `true`**.

## Messung (identischer Fingerprint, hybrid, top-10, `ignore-product=true`)

| Set | aus | ein | Delta |
|---|---|---|---|
| **Holdout 240** | 0,700 / 0,524 | **0,758 / 0,603** | **+0,058 / +0,079** |
| IBM 162 | 0,747 / 0,565 | **0,784 / 0,626** | +0,037 / +0,061 |
| Mixed 20 | 0,900 / 0,800 | **0,950 / 0,850** | +0,050 / +0,050 |
| Spring Boot 33 | 0,818 / 0,656 | **0,879 / 0,712** | +0,061 / +0,056 |
| Spring Batch 23 | 0,826 / 0,743 | **0,957 / 0,922** | +0,131 / +0,179 |
| IBM chunking 29 | 0,862 / 0,759 | 0,862 / **0,776** | 0 / +0,017 |
| Deutsch 35 | 0,657 / 0,493 | 0,657 / 0,493 | 0 / 0 |
| Cross-product 8 | 0,750 / 0,363 | 0,750 / 0,363 | 0 / 0 |

Holdout-Stratifizierung: 9 Produktsegmente verbessern sich, 8 bleiben gleich, **kein
Segment verliert** Recall oder MRR. Die Entscheidungsregel („Recall und MRR ≥ Baseline,
kein Produktsegment schlechter“) war vor dem Holdout-Lauf festgelegt; danach wurden keine
Schwellen mehr geändert.

## Produktzuordnungsgenauigkeit (opt-in Audit)

`ProductEvidenceAuditTest` (`-Dkb.audit.product-evidence=true`) über 288
produktneutrale Fragen aus Holdout + IBM:

| Kennzahl | Wert |
|---|---:|
| Entscheidungen (`CLEAR`) | 109 / 288 (37,8 %) |
| davon korrekt | **106 / 109 = 97,2 %** |
| Ambiguität (unscoped) | 105 (36,5 %) |
| schwach (unscoped) | 60 (20,8 %) |
| keine Evidenz (unscoped) | 14 (4,9 %) |
| Konflikt | 0 |

Zwei der drei „Fehler“ sind Fragen ohne Gold-Produkt (`product: null`); die einzige echte
Fehlzuordnung ist `spring-boot` → `postgresql`. Auf den Entscheidungen, die das System
trifft, liegt die Genauigkeit damit bei ~99 % (106/107).

## Grenzen

- Der Holdout-Messlauf nutzt `questions-holdout.yaml` unverändert (SHA-256-Gate grün).
- `db2-zos` mit einem Dokument kann durch Glättung nur bei echter Code-Evidenz gewinnen;
  generische z/OS-Fragen bleiben unscoped.
- Die Statistik lebt im Lucene-Index; ein Index ohne Produktfeld (Test-Doubles) liefert
  `UNAVAILABLE` und der bisherige Pfad bleibt.

## Status: **PASS**

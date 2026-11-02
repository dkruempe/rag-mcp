---
status: active
updated: 2026-11-01
supersedes: []
---

# Plan: Dokument-Autorität (W7)

**Status:** Design + Flag umgesetzt, Default aus.
**Bezug:** [PLAN-SEARCH-QUALITY-2026-11-01.md](2026-11-01-search-quality.md) · [SEARCH.md](../SEARCH.md) · [../AGENTS.md](../../AGENTS.md)
**Methode:** Design und Code. Keine neuen Messläufe in diesem Dokument; die
Stufen sind eine Hypothese.

## Problem

COBOL verliert Fragen, weil Gold und Top-1 in verschiedenen Handbüchern
liegen: die Language Reference ist die normative Stelle, der Top-1 kommt oft aus
dem Programming Guide. Der Heading-Rerank kann das nicht reparieren, weil er
Sektionen **innerhalb** eines Dokuments vergleicht (Heading-Token und
Heading-Vektor sind pro Dokument normalisiert, siehe [SEARCH.md](../SEARCH.md),
„Fusion und Reranking"). Der Korpus enthält für dieselbe Frage mehrere
legitime, near-duplicate Handbücher; RRF sieht nur Ränge und damit keinen
Unterschied zwischen „Reference" und „Guide".

Belegte Größenordnung aus dem Rerank-Experiment: COBOL-nDCG 0,803
([PLAN-SEARCH-QUALITY-2026-11-01.md](2026-11-01-search-quality.md),
W7). Es ist keine Aussage darüber, wie viel ein Titel-Prior bringt.

## Signale

Titel-Heuristik, case-insensitiv, mit Wortgrenzen:

| Muster im Titel | Level | Bedeutung |
|---|---|---|
| `reference`, `language reference` | 1,0 | normativ |
| `guide`, `programming guide` | 0,8 | erklärend |
| `redbook(s)` | 0,6 | sekundär, tutorial-artig |
| sonst (auch leer) | 0,7 | neutral |

Reihenfolge: Reference vor Guide, damit „Language Reference Guide" als
Reference zählt. Der Multiplikator ist `1 + boost * (level - 0.7)`; bei
`boost <= 0` exakt `1.0`.

Flag: `kb.search.doc-authority-boost` (Default `0.0`,
`KB_SEARCH_DOC_AUTHORITY_BOOST`). Der Boost wirkt nur im Hybrid-Pfad, nach
Fusion und Heading-Rerank, vor MMR. Keyword und Vector behalten ihre
Zweigordnung, weil dort kein Fusionswert existiert. Kein Lucene-Feld, kein
Rebuild, keine Änderung an `SearchHit` oder am MCP-Schema.

Später optional: Quelle (`source_kind`), Dokumenttyp aus dem Katalog oder ein
gepflegtes `authority`-Feld pro Dokument. Beides ist heute nicht Teil des
Pakets.

## Messplan

- Set: `src/main/resources/eval/questions-ibm.yaml` (bzw. das identische
  Test-Set) **gesamt** und das **COBOL-Stratum** (`product=cobol`).
- Gepaart: gleicher Index, gleiche Fragen, gleicher Modus (`hybrid`), nur
  `doc-authority-boost` unterscheidet die Läufe. Erster Lauf `0.0` als
  Baseline.
- Drei Läufe pro Kandidatenwert (z. B. `0.5`, `1.0`, `2.0`), Ausgabe
  `recallAtK`/`mrrAtK` gesamt und für das COBOL-Stratum; zusätzlich p50/p95 der
  Suchlatenz aus dem Eval-Report, damit der Prior nicht über eine
  Latenzdrift „gewinnt".
- Gate: COBOL-MRR **+0,02** gegenüber Baseline, ohne dass IBM gesamt mehr als
  **0,01** MRR verliert. Wird das Gate nicht erreicht, bleibt der Default
  `0.0`.
- Kein Umschalten des Defaults in diesem Paket; ein gemessener Wert wird
  separat entschieden und dokumentiert.

## Grenzen

- Die Stufen sind eine Hypothese, kein Messergebnis. „Reference > Guide >
  Redbook" ist fachlich plausibel, aber nicht belegt.
- Near-Duplicates über Handbücher bleiben legitim. Die Gold-Hygiene akzeptiert
  beide autoritativen Stellen; ein Prior kann eine Frage daher auch
  verschlechtern, wenn das Gold im Guide liegt.
- Der Titel ist ein grobes Signal: Seriennamen, Übersetzungen und
  Sondereditionen können die Heuristik täuschen. Ein Dokumenttitel ohne
  `reference`/`guide`/`redbook` bleibt neutral und wird nicht bestraft.
- Der Prior ersetzt keinen Heading-Rerank und keine Gold-Bereinigung; er
  verschiebt nur die dokumentübergreifende Reihenfolge.
- Keyword-/Vector-Modus sind unverändert; der Effekt ist ausschließlich im
  Hybrid-Ranking sichtbar.
- Rollback ist der Default `0.0`; kein Index- oder Schema-Rollback nötig.

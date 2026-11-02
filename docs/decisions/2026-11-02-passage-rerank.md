---
status: proposed
updated: 2026-11-02
supersedes: []
---

# Entscheidung: Passage-Rerank ausliefern? (2026-11-02)

**Bezug:** [REVIEW-2026-11-01-PASSAGE-RERANK.md](../archive/reviews/2026-11-01-passage-rerank.md) ·
[OPTIMIZATION-LOOP.md](../plans/OPTIMIZATION-LOOP.md) · [SEARCH.md](../SEARCH.md)

## Kurzfassung

Die Kaskade ist qualitativ der stärkste Hebel seit dem Auto-Scope:

| Metrik | Baseline | Kaskade |
|---|---:|---:|
| Top-1-Support (99 Labels) | 20/99 = 0,202 | **50/99 = 0,505** |
| p50 / p95 gesamt | ~70 ms | **279 / 357 ms** |
| Produktionsparität | – | **99/99** mit dem Harness |

Der Support-Gewinn ist real, aber 357 ms p95 sind nicht der richtige Default für
alle Anfragen. Conditional Trigger wurden gemessen und **verworfen**:

- Score-Margin: anti-korreliert mit dem Nutzen (0,02 spart 48 Queries, kostet 16 pp).
- BM25-/Vektor-Uneinigkeit: gleiches Bild; jede Einsparung kostet Support.

## Optionen

| Option | Verhalten | Support | p95 | API-Änderung |
|---|---|---:|---:|---|
| **A. Flag aus** (Status quo) | schnell, Kaskade nur per Server-Config | 0,202 | ~70 ms | nein |
| **B. Global an** | alle Suchen reranken | 0,505 | 357 ms | nein |
| **C. `mode=deep`** (Empfehlung) | Default schnell; Client wählt Tiefe | 0,505 bei deep | ~70 / 357 ms | ja, additiv |
| D. Conditional | nur unsichere Queries | 0,40–0,48 | 340–390 ms | nein |

## Empfehlung

**C. `mode=deep` als opt-in**, Default bleibt `auto`/`hybrid`:

1. `SearchRequest.mode` und MCP-Schema um `deep` erweitern.
2. `deep` löst auf `hybrid` + `PassageReranker` auf (Produkt-Scope optional).
3. Antwort zeigt `requested_mode=deep`, `mode=hybrid` und `passage_reranked=true`
   (neues, additives Feld nur für diesen Modus).
4. Default unverändert; keine Latenzänderung für bestehende Clients.
5. Doku: 357 ms p95, Support 0,505, Modell muss vorhanden sein; sonst Fallback
   auf hybrid.
6. Tests: `deep` ohne Modell fällt auf hybrid zurück; `deep` mit Modell rerankt;
   `auto` bleibt unverändert.

**Warum nicht B:** 357 ms p95 für jede Query ist auf dem 4-Kern-Host zu teuer,
obwohl die Qualität den Preis rechtfertigt. Ein expliziter Modus lässt den
Client entscheiden.

**Warum nicht D:** Beide getesteten Trigger sparen genau die Queries, bei denen
die Kaskade hilft. Ein besserer Trigger bräuchte ein anderes Signal (z. B.
Answerability-Features oder Cross-Encoder-Score-Marge), nicht die Fusion-Ränge.

## Offene Punkte

- `score_raw`/`score_boost` sind unter der Kaskade nicht mehr `score/raw`
  (Sigmoid vs. RRF). Für `deep` entweder `score_kind=passage_rerank` einführen
  oder die Felder bewusst weglassen.
- Der Rerank-Input nutzt die **rohe** Query, nicht die glossary-expandierte;
  deutsche Fragen profitieren daher nicht von der Expansion.
- Support-Labels sind Mensch + Modell-Persona, keine menschliche Adjudikation.
- Produktionsfreigabe und Deployment stehen weiterhin aus.

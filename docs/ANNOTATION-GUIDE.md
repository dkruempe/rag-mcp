# Annotation guide: answerability

One question, one bit:

> **`supported = 1`** if at least one of the **top-5 passages** states the fact
> the question asks for. Paraphrase counts. The exact wording does not.

Everything else is `0`. Leave the cell empty only if you genuinely cannot decide
after reading the evidence; empty rows are excluded from kappa, not counted as 0.

## What counts as 1

- **Paraphrase**: question says "delete all rows", passage says `DELETE FROM t`
  without a `WHERE` clause.
- **Right product, different manual**: the fact is in the Language Reference,
  the question fits the Programming Guide. Product and version must match.
- **Partial but sufficient**: the passage gives the key and its meaning, not
  every edge case.
- **Older wording**: the passage documents the same concept under a former name
  and says so.

## What counts as 0

- **Only the topic matches**: the passage is about locks in general, the
  question asks about `locktimeout` specifically, and the parameter never
  appears.
- **Wrong product or platform**: a Spring question answered from a Db2 manual,
  a Db2 LUW question answered from the z/OS codes book.
- **The entity does not exist**: `EXEC CICS COMMIT`, `SQLCODE -9999`,
  `spring.datasource.maximumPoolSize`. If the corpus never states the asked
  thing, it cannot answer it - even if every surrounding word appears.
- **Inference only**: you could derive the answer from two passages that never
  state it. Count 0; the gate has to be defensible from a citation.
- **Pointer-only**: a passage that says "this section describes …" or only
  announces the topic. Count 0; the fact itself must be stated.
- **One-sided comparison**: the question asks "A vs. B" and the passage only
  describes one side. Count 0 unless that side answers the asked difference.
- **Related value only**: the passage shows a neighbouring status, flag, or
  parameter but not the one the question names. Count 0.

## Worked examples

| Question | Top passage | Label |
|---|---|---|
| "How do I delete every row without dropping the table?" | `Db2 SQL Reference`, section `DELETE` | 1 |
| "How do I delete every row without dropping the table?" | `Db2 Performance Tuning`, section `REORG` | 0 |
| "What does `locktimeout` control?" | `Configuring a Step for Restart` (Spring Batch) | 0 |
| "What does `locktimeout` control?" | `Db2 Configuration Parameters`, `locktimeout` | 1 |
| "How do I issue `EXEC CICS COMMIT`?" | CICS manual explaining `SYNCPOINT` | 0 |
| "How do I issue `EXEC CICS LINK`?" | CICS manual, `EXEC CICS LINK` syntax | 1 |
| "Wie berechne ich Zinseszins?" | z/OS ABCs, chapter on storage | 0 |
| "Wie rufe ich ein verschachteltes COBOL-Programm auf?" | COBOL Programming Guide, `CALL` | 1 |

## Workflow

1. Open `data/eval/pi-label-sheet.csv` (99 rows, shuffled).
2. Fill `supported` with `1` or `0`. Do not look at `answerable_mixed` - it is
   not in the sheet on purpose.
   - Für einen festen Query-Satz erzeugt `--kb.eval.pi-queries=...` zusätzlich
     `pi-evidence.md`: pro Query die fünf gerankten Passagen mit Titel, Heading
     und Snippet. Das ist die eigentliche Label-Grundlage; das CSV enthält nur
     den Top-1-Snippet.
3. Re-run the same query ids against a changed index before annotating again:

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=pi-sample \
  --kb.eval.pi-queries=data/eval/pi-label-sheet.csv \
  --kb.eval.pi-out=data/eval/pi-sample-post.csv
```

   The new CSV keeps the same columns and the same ids; `supported` is empty
   again. Compare the `top5` titles with the old `top5_titles` to see how much
   the evidence moved, and re-label only what changed.
4. Run:

```bash
scripts/pi-kappa.py data/eval/pi-label-sheet.csv data/eval/pi-labels-llm.csv
```

The script prints both `pi` estimates, observed and expected agreement, kappa
and the disagreement ids.

## Decision rule

- **kappa >= 0.7**: the definition is usable. Phase 3 uses the merged labels
  (disagreements adjudicated once) and recomputes `pi` with a Wilson interval.
- **kappa < 0.7**: the task is underspecified. Tighten it (for example "top-1
  only") and re-run before training or switching any default. Do not average the
  two annotators and call it ground truth.

Current state (post-cleanup, 2026-11-01): LLM pass 79/99 = 0.798; human A
**64/99 = 0.646** (Spring Boot 5/9); blind model-persona B **60/99 = 0.606**.
A vs. B agrees on 0.919 of rows with **kappa 0.828** (8 disagreements), so the
definition is stable enough for a working estimate of **0.60–0.65**. B is a
model with a persona, not a human; a true human B is still open. Human vs. LLM
is only kappa 0.535, so do not use the LLM pass as ground truth.

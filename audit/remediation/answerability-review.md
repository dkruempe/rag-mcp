# Answerability review package (100 questions)

**Status:** open — one annotator only. No independent second reviewer was available in
this cycle, so no inter-rater agreement (Cohen's κ) is claimed. This package makes the
review reproducible instead of inventing a second opinion.

## Files

| File | Purpose |
|---|---|
| `answerability-review-100.csv` | 100 deterministic questions (seed `20261213`) across 16 products, with blank `supported_a`/`supported_b` columns |
| `README.md` (this file) | rubric, workflow, κ command |

## Rubric (pre-registered, do not change after labelling starts)

For each row, read the top-5 evidence for the question on the active corpus and answer
one binary question:

> Does at least one of the top-5 passages state the fact the question asks, including
> the named entity, the answer type (value, command, code, procedure) and without a
> contradiction in the same passage?

- `1` = supported: the passage states the asked fact.
- `0` = not supported: no passage states it, only mentions the topic, contradicts
  itself, or answers a different product/version.
- Leave blank when the question or target is ambiguous; record the reason in
  `notes_a`/`notes_b`.

Do **not** look at `answerable`, `confidence` or `answerability_status` while labelling.
The point is to measure the gate, not to agree with it.

## Workflow

1. Start a read-only server against the corpus under test.
2. For each row, search the question (English; set `product` from the CSV when present)
   and read the top-5 hits; use `kb_get_document` when the snippet is not decisive.
3. Fill `supported_a` (reviewer A) and, independently, `supported_b` (reviewer B).
4. Compute agreement:

   ```bash
   python3 scripts/pi-kappa.py A.csv B.csv --list
   ```

   Exit 1 means κ < 0.7; tighten the rubric before using the labels for calibration.

## Open items

- The second annotation column is blank. Do not report κ until a second person labels
  independently.
- `answerability-review-100.csv` is sampled from the existing gold sets, so it measures
  support on known topics, not open-web coverage. Pair it with the 303 negative probes
  for the refusal side.

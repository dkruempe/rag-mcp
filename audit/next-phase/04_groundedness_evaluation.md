# 04 — Answer Groundedness Evaluation

**Date:** 2026-12-24
**Workstream C status:** **BLOCKED — NOT EVALUATED**
**DoD-C:** **NOT SATISFIED** (blocked by missing local answer provider and missing human review)

---

## 1. Status vs. DoD-C

| DoD-C requirement | Status | Note |
|---|---|---|
| Human-reviewed sample of ≥100 answers | **BLOCKED** | no answer provider; no generated answers; no human reviewer |
| Claim-level classification (supported / partially / unsupported / contradicted / N/A) | **NOT DONE** | requires generated answers |
| Citation correctness (document/section/line/page) and precision/completeness | **NOT DONE** | — |
| Automated LLM judge as supplementary signal | **NOT DONE** | no LLM runtime |
| Reproducible measurement of claim-support / contradiction rates | **NOT DONE** | — |

## 2. Blocker evidence (verified 2026-12-24)

- `kb.answer.provider` defaults to `none` (`src/main/resources/application.yml`:
  `provider: ${KB_ANSWER_PROVIDER:none}`) and no provider is configured.
- `command -v ollama` → no ollama binary on `PATH`.
- `curl -sS --max-time 2 http://127.0.0.1:11434/api/tags` → `curl: (7) Failed to
  connect to 127.0.0.1 port 11434`; no listener on port 11434.
- The optional answer mode refuses to run without a reachable provider:
  documented in `docs/ANSWER-SYNTHESIS.md` and `docs/USAGE.md`
  (`--kb.mode=answer-eval` exits 2 without writing a package).

## 3. What already exists (not a groundedness evaluation)

- `docs/ANSWER-SYNTHESIS.md` defines the contract and a **prepared, not yet
  executed** 50-answer review procedure: verifier checks citations/numbers,
  reviewer scores citation_precision / unsupported_claims / complete /
  abstention_ok; gate requires citation precision ≥ 0.90, unsupported claims
  ≤ 0.05, reliable abstention, no critical security finding.
- Review question set: `src/main/resources/eval/questions-answer-review.yaml`
  (50 questions, 10 products, SHA-256
  `4d20f74262aceab9b3a02f7619a01d130f5e02038217dd3095c0b74cc27932ad`).
- Code/tests exist: `AnswerVerifierTest`, `AnswerReviewServiceTest`,
  `AnswerServiceTest`, `OllamaAnswerProviderTest` — but no generated answers
  or claim-level labels were produced.

## 4. Required to unblock

1. Install a local Ollama runtime and pull a CPU-sized model (e.g. `qwen2.5:3b`),
   verify `http://127.0.0.1:11434/api/tags`.
2. Run the prepared 50-answer review package with `KB_ANSWER_PROVIDER=ollama`;
   note the master-prompt target is ≥100 human-reviewed answers, so extend the
   sample population to ≥100 (the prepared set is 50) or document a reviewed
   scope decision.
3. Have an independent human reviewer score each answer for claim-level support
   and citation correctness; automated verifier/LLM scores stay supplementary.
4. Record claim-support, unsupported-claim, contradiction, citation-precision
   and abstention metrics in this file and update `09_final_assessment.md`.

No groundedness claim is made for this phase.

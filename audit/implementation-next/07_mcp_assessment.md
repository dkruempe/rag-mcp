# 07 — MCP and agent experience assessment

## Implemented

- **Tool surface unchanged:** default six tools. `tools/list` payload test remains
  green after trimming the new `format` property description; `kb_get_document` gained
  `format` only with a compact schema.
- **Scope visibility:** `kb_search` root now carries `scope_strategy` and
  `scope_reason` next to `effective_product`/`effective_version`. `plan` carries
  `platforms`, `versions`, `document_types`, `scope_strategy` and the `troubleshoot`
  intent.
- **Partial evidence contract:** `answerability_status=partial_evidence`,
  `answerability_reason=multi_product_partial`, `multi_product_complete=false`,
  `sub_questions_complete`, `missing_sub_questions`, and `content[]` text that agrees
  with structured content. A primary-answerable result with one missing product is no
  longer reported as fully `answerable`.
- **Explicit filter precedence:** `product=...` suppresses automatic multi-product
  sub-questions outside the requested scope.
- **Error robustness:**
  - malformed `doc_id`, `chunk_id`, `section_ordinal`, `max_tokens`, `top_k`, `offset`
    return `invalid_argument` instead of silently reading the whole document or using a
    default;
  - unknown `profile`/`format` values on `kb_get_document` are validated.
- **Follow-ups:** action-aware classification (`set_product` for mismatch/missing
  product hints), merging of generic/specific product hints, priority before the
  six-item cap.
- **Compact document reads:** focused brief reads cap `section_overview` at 20 rows;
  `format=structured` returns a short content summary while structured content carries
  text and citations (default remains `both` for compatibility).
- **Sub-question references:** MCP now returns all three kept references per product
  (was silently capped at two).
- **Platform warning:** no longer duplicated in `content[]` (structured field and one
  suggestion only).
- **Plan/hit spelling:** `id` remains the compact chunk id (documented in `docs/MCP-TOOLS.md`
  as the value to pass as `chunk_id`); a duplicate `chunk_id` alias was evaluated and
  rejected because it pushed the brief 8-hit payload over the 6,500-character budget.

## Measured budgets / tests

- `KbToolCatalogContractTest`: 88 tests green, including default payload ≤6,500 chars,
  tools/list ≤6,000 chars, 6-tool surface, error envelope, annotations, partial
  multi-product behavior, malformed arguments, and structured-only document read.
- `scripts/mcp-contract.sh` live handshake is part of the final check list.

## Open

- `booleanArg` still uses lenient string coercion; only numeric args and enums are
  strictly validated in this round.
- MCP token-count distribution across real agent prompts was not measured in this
  session (JSON budget tests are a proxy; FN-22).
- `kb_answer` remains absent without a real local provider and 50-answer review.

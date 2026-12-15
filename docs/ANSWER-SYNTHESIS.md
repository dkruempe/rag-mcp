---
status: active
updated: 2026-12-14
supersedes: []
---

# Answer synthesis (optional, disabled by default)

**Reference:** [Documentation hub](README.md) · [SEARCH.md](SEARCH.md) · [MCP-TOOLS.md](MCP-TOOLS.md) · [CONFIGURATION.md](CONFIGURATION.md)

The deterministic retrieval path is the product. Answer synthesis is an optional
local add-on: a local model may turn verified evidence into prose, but it may not
invent claims, and it is never enabled by default.

## Contract

| Piece | Behaviour |
|---|---|
| `kb.answer.provider` | `none` (default) or `ollama`. Any other value keeps the tool absent. |
| `kb.answer.endpoint` | `http://127.0.0.1:11434`. No cloud default; a remote endpoint is an explicit operator decision. |
| `kb.answer.model` | Empty until a model is chosen. `kb_answer` is only registered when the provider reports available. |
| `kb_answer` | Returns the answer plus `citations`, `verification` and the evidence it used. Every sentence needs a resolvable `[doc:Lx-Ly]` citation; numbers and identifiers must occur in the cited chunk. A failed check is an explicit abstention. |
| Deterministic path | Unchanged when the provider is `none`: six MCP tools, retrieval-only, no LLM. |

## Environment requirements (measured on this host)

This machine has 4 CPU cores, no NVIDIA GPU (`nvidia-smi` absent) and roughly
10 GB of usable RAM. Docker is installed but the current user cannot access the
daemon socket (`permission denied`), and no Ollama instance is running.

A CPU-only local setup that fits:

```bash
# 1. Install Ollama (one-time, official installer or package)
curl -fsSL https://ollama.com/install.sh | sh

# 2. Pull a small model that fits CPU + 10 GB RAM
ollama pull qwen2.5:3b        # ~2 GB, ~4-8 tok/s on 4 cores
# smaller/faster alternative: ollama pull qwen2.5:1.5b (~1 GB)

# 3. Verify the endpoint
curl -s http://127.0.0.1:11434/api/tags

# 4. Run the review package (50 questions, no cloud)
KB_ANSWER_PROVIDER=ollama KB_ANSWER_MODEL=qwen2.5:3b \
  KB_HOME=./data java -jar target/kb.jar --kb.mode=answer-eval \
  --kb.answer.review-file=eval/questions-answer-review.yaml \
  --kb.answer.review-limit=50
```

The default review input is the 50-question set `questions-answer-review.yaml`
(bundled as a classpath resource and also available under `src/main/resources/eval/`),
sampled across ten product sets and kept separate from the frozen retrieval holdout.
The mode writes `$KB_HOME/eval/answer-review/answer-review.jsonl` (question,
answer, citations, verifier verdict, evidence) and a Markdown scoring sheet with
empty columns for an independent reviewer. Without a configured and reachable
provider (`/api/tags` reachability probe) the mode exits with status 2 and a
message; it never writes an empty "result".

## 50-answer review procedure (prepared, not yet executed)

1. Use the frozen review set `questions-answer-review.yaml` (50 questions, ten
   products, SHA-256 `4d20f74262aceab9b3a02f7619a01d130f5e02038217dd3095c0b74cc27932ad`).
   It is identical in `src/main/resources/eval/` and `src/test/resources/eval/`.
2. Start Ollama locally with a model that fits CPU and RAM (`qwen2.5:3b` is the
   documented default). Verify `curl -s http://127.0.0.1:11434/api/tags`
   returns HTTP 200 and includes the model. Do not expose the endpoint beyond
   loopback.
3. Run `--kb.mode=answer-eval` with `KB_ANSWER_PROVIDER=ollama` and
   `KB_ANSWER_MODEL=<model>`. Generation uses `temperature: 0` and the fixed
   50-question order for reproducibility. The mode exits 2 and writes nothing
   when the provider is missing, unreachable, or not answering `/api/tags`.
4. The package writes `answer-review.jsonl` (question, product, raw answer,
   citations, verifier verdict, evidence) and `answer-review.md` (score sheet).
   A reviewer who is independent of the implementer scores each row without
   looking at `answerable`/verifier columns first:
   - `citation_precision` = resolved and supporting citations / all citations;
   - `unsupported_claims` = count of claims not stated by the cited passage;
   - `complete` (0..1), `abstention_ok` (yes/no), `notes`.
5. Aggregate the scores and archive the filled sheet next to the run. Check
   abstention separately on off-corpus questions and record the exact model,
   endpoint, question-set hash and package hash.

## Quality gate (binding)

`kb_answer` may only be enabled as a default when a reviewer has scored the
package and can show:

- citation precision **≥ 0.90**,
- unsupported claims **≤ 0.05**,
- reliable abstention on questions without evidence,
- no critical security finding (prompt injection, credential or path leak),
- repeatable results for the same questions and model (`temperature: 0`).

The verifier alone is not a quality proof: it checks citations, numbers and
identifiers, not completeness, version correctness or product coverage. A model
must not sign off its own output.

## Current status

`kb.answer.provider=none`. The architecture, verifier and review harness exist and
are tested (`AnswerVerifierTest`, `AnswerServiceTest`, `OllamaAnswerProviderTest`);
the real 50-answer measurement is **blocked** on this host because no local model
runtime is available. Enabling synthesis without that measurement would be an
unproven default.

Measured again on 2026-12-14: `curl -s http://127.0.0.1:11434/api/tags` fails with
connection refused, there is no `ollama` binary on `PATH`, and no listener owns port
11434. A run of `--kb.mode=answer-eval` against an isolated home exits with status 2
(`no reachable answer provider is configured`) and writes no review package, as
specified. The prepared 50-question set remains byte-identical in `main` and `test`
(`questions-answer-review.yaml`, SHA-256 `4d20f742…27932ad`); follow the setup above
on a host with a local Ollama runtime before measuring.

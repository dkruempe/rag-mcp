# KB retrieval evaluation

- Generated: 2026-12-16T19:04:40.441986115Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-junit.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: ignored (product=null, MCP default path)
- Questions: 20 (valid 20, invalid 0)
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Schema: v11, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@10 | 0.700 |
| MRR@10 | 0.512 |
| Recall@10 (strict substring) | 0.700 |
| MRR@10 (strict substring) | 0.512 |
| p50 latency | 81 ms |
| p95 latency | 113 ms |
| warmup (excluded) | 5707 ms |
| Citation resolvable | 100.0% (14/14) |
| Expected terms found | 85.7% (12/14) |
| TableSectionTerm@10 | 0.0% (0/6) |
| TableSection@10 | 16.7% (1/6) |
| TableDocTerm@10 | 0.0% (0/6) |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| en-natural | 19 | 0.684 | 0.486 |
| de-paraphrase | 1 | 1.000 | 1.000 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | junit-annotations | en-natural | 1 | writing-tests/annotations.html | Annotations | 20 ms | Which annotations mark a test method or a lifecycle callback? |
| 2 | junit-assertions | en-natural | 2 | writing-tests/assertions.html | Exception Handling | 203 ms | How do I write assertions for expected values and exceptions? |
| 3 | junit-assertions-de | de-paraphrase | 1 | writing-tests/assertions.html | Assertions | 111 ms | Wie schreibe ich Assertions in JUnit? |
| 4 | junit-lifecycle | en-natural | miss | writing-tests/test-instance-lifecycle.html | Configuration Cache Requirements for your Build Logic | 85 ms | When are test instances created and destroyed? |
| 5 | junit-parameterized | en-natural | miss | writing-tests/parameterized-classes-and-tests.html | Test same object: sameas | 113 ms | How do I run the same test with different arguments? |
| 6 | junit-conditional | en-natural | 4 | writing-tests/conditional-test-execution.html | Do I need to know how to code to use Home Assistant? | 95 ms | How do I disable a test only on certain operating systems? |
| 7 | junit-tags | en-natural | 5 | writing-tests/tagging-and-filtering.html | Tags | 74 ms | How do I tag tests and run only one tag? |
| 8 | junit-nested | en-natural | 1 | writing-tests/nested-tests.html | Nested Tests | 81 ms | How do I group tests in nested classes? |
| 9 | junit-dynamic | en-natural | 1 | writing-tests/dynamic-tests.html | Dynamic Tests | 112 ms | How do I create tests at runtime with dynamic tests? |
| 10 | junit-parallel | en-natural | 1 | writing-tests/parallel-execution.html | Parallel Execution | 78 ms | How do I run tests in parallel? |
| 11 | junit-extensions | en-natural | 7 | extensions/intercepting-invocations.html | Providing Invocation Contexts for Test Templates | 97 ms | How does an extension intercept a test invocation? |
| 12 | junit-migration | en-natural | 1 | migrating-from-junit4.html | Migrating from JUnit 4 | 81 ms | How do I migrate a test suite from JUnit 4? |
| 13 | junit-test-templates-4 | en-natural | miss | writing-tests/test-templates.html | Part 6: Writing a Functional Test | 83 ms | How do I define a test template that runs several times? |
| 14 | junit-repeated-tests | en-natural | 1 | writing-tests/repeated-tests.html | Repeated Tests | 94 ms | How do I run the same test several times with a repeated test? |
| 15 | junit-timeouts | en-natural | miss | writing-tests/timeouts.html | Part 6: Writing a Functional Test | 85 ms | How do I fail a test that runs longer than a timeout? |
| 16 | junit-constructor-injection | en-natural | miss | writing-tests/dependency-injection-for-constructors-and-methods.html | How to Exclude Transitive Dependencies in Gradle | 73 ms | How do I inject dependencies into a test constructor? |
| 17 | junit-assumptions-5 | en-natural | miss | writing-tests/assumptions.html | Configuring Skip Logic | 72 ms | How do I skip a test when an assumption does not hold? |
| 18 | junit-execution-order | en-natural | 1 | writing-tests/test-execution-order.html | Test Execution Order | 76 ms | How do I control the order in which test methods run? |
| 19 | junit-test-interfaces | en-natural | 1 | writing-tests/test-interfaces-and-default-methods.html | Test Interfaces and Default Methods | 79 ms | How do I write default test methods in a test interface? |
| 20 | junit-capture-output | en-natural | 7 | running-tests/capturing-standard-output-error.html | Test Event Reporting API | 78 ms | How do I capture standard output in a test? |

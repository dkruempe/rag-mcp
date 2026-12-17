# KB retrieval evaluation

- Generated: 2026-12-16T18:53:53.420666323Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-typescript.yaml`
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
| Recall@10 | 0.900 |
| MRR@10 | 0.792 |
| Recall@10 (strict substring) | 0.900 |
| MRR@10 (strict substring) | 0.792 |
| p50 latency | 79 ms |
| p95 latency | 112 ms |
| warmup (excluded) | 5756 ms |
| Citation resolvable | 100.0% (18/18) |
| Expected terms found | 94.4% (17/18) |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 1 | 1.000 | 0.500 |
| en-natural | 18 | 0.889 | 0.796 |
| de-paraphrase | 1 | 1.000 | 1.000 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | ts-object-types | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Object Types.md | Object Types | 22 ms | How do I describe the shape of an object with a type or interface? |
| 2 | ts-narrowing | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Narrowing.md | Narrowing | 112 ms | How does narrowing work for union types? |
| 3 | ts-narrowing-de | de-paraphrase | 1 | packages/documentation/copy/en/handbook-v2/Narrowing.md | Narrowing | 85 ms | Wie funktioniert Type Narrowing bei Union-Typen? |
| 4 | ts-generics | en-natural | miss | packages/documentation/copy/en/handbook-v2/More on Functions.md | Generics | 146 ms | How do I write a generic function that keeps the argument type? |
| 5 | ts-classes | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Classes.md | Classes | 84 ms | How do classes and inheritance work in TypeScript? |
| 6 | ts-modules | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Modules.md | Modules | 96 ms | How do I export and import values between modules? |
| 7 | ts-declarations | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Type Declarations.md | Type Declarations | 78 ms | How do I add type declarations for a JavaScript library? |
| 8 | ts-errors | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Understanding Errors.md | Understanding Errors | 96 ms | How do I read a TypeScript compiler error message? |
| 9 | ts-enums | en-natural | miss | packages/documentation/copy/en/reference/Enums.md | clean-code | 99 ms | What are enums and when should I use them? |
| 10 | ts-utility-types | identifier | 2 | packages/documentation/copy/en/reference/Utility Types.md | PostgreSQL: Documentation: 19: CREATE TRANSFORM | 85 ms | How do Partial, Pick and Omit transform a type? |
| 11 | ts-type-inference | en-natural | 1 | packages/documentation/copy/en/reference/Type Inference.md | Type Inference | 64 ms | How does TypeScript infer the type of a variable? |
| 12 | ts-decorators | en-natural | 1 | packages/documentation/copy/en/reference/Decorators.md | Decorators | 76 ms | How do decorators work on classes and methods? |
| 13 | ts-overloads | en-natural | 1 | packages/documentation/copy/en/handbook-v2/More on Functions.md | More on Functions | 50 ms | How do I declare function overloads? |
| 14 | ts-jsx | en-natural | 1 | packages/documentation/copy/en/reference/JSX.md | JSX | 61 ms | How do I use JSX with TypeScript? |
| 15 | ts-migration | en-natural | 1 | packages/documentation/copy/en/get-started/TS for JS Programmers.md | TypeScript for JavaScript Programmers | 87 ms | How do I migrate a JavaScript project to TypeScript? |
| 16 | ts-everyday-union | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Everyday Types.md | Everyday Types | 75 ms | How do I define a union type from several primitive types? |
| 17 | ts-generic-constraints | en-natural | 3 | packages/documentation/copy/en/handbook-v2/Type Manipulation/Generics.md | More on Functions | 79 ms | How do I constrain a generic type parameter with extends? |
| 18 | ts-keyof-operator | en-natural | 2 | packages/documentation/copy/en/handbook-v2/Type Manipulation/Keyof Type Operator.md | The Basics | 48 ms | What does the keyof type operator do? |
| 19 | ts-conditional-infer | en-natural | 2 | packages/documentation/copy/en/handbook-v2/Type Manipulation/Conditional Types.md | Type Inference | 72 ms | How do I infer a type inside a conditional type? |
| 20 | ts-mapped-types-2 | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Type Manipulation/Mapped Types.md | Mapped Types | 100 ms | How do I create a mapped type from the keys of another type? |

# KB retrieval evaluation

- Generated: 2026-12-16T19:04:26.233501177Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-gradle.yaml`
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
| Recall@10 | 0.950 |
| MRR@10 | 0.575 |
| Recall@10 (strict substring) | 0.950 |
| MRR@10 (strict substring) | 0.575 |
| p50 latency | 81 ms |
| p95 latency | 117 ms |
| warmup (excluded) | 5680 ms |
| Citation resolvable | 100.0% (19/19) |
| Expected terms found | 84.2% (16/19) |
| TableSectionTerm@10 | 0.0% (0/6) |
| TableSection@10 | 0.0% (0/6) |
| TableDocTerm@10 | 0.0% (0/6) |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| en-natural | 19 | 0.947 | 0.553 |
| de-paraphrase | 1 | 1.000 | 1.000 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | gradle-wrapper | en-natural | 1 | current/userguide/gradle_wrapper.html | Gradle Wrapper | 22 ms | How do I use the Gradle Wrapper in a project? |
| 2 | gradle-wrapper-de | de-paraphrase | 1 | current/userguide/gradle_wrapper.html | Gradle Wrapper | 117 ms | Wie funktioniert der Gradle Wrapper? |
| 3 | gradle-lifecycle | en-natural | 2 | current/userguide/build_lifecycle.html | Gradle User Manual: Version 9.9.3 | 107 ms | Which phases does the Gradle build lifecycle have? |
| 4 | gradle-tasks | en-natural | 5 | current/userguide/writing_tasks_intermediate.html | CICS TS for z/OS: Developing CICS Applications | 135 ms | How do I define and run a task? |
| 5 | gradle-dependencies | en-natural | 10 | current/userguide/declaring_dependencies.html | Maven Getting Started Guide | 100 ms | How do I declare dependencies for my project? |
| 6 | gradle-testing | en-natural | 1 | current/userguide/java_testing.html | Testing in Java & JVM projects | 73 ms | How do I run unit tests with Gradle? |
| 7 | gradle-multi-project | en-natural | miss | current/userguide/multi_project_builds_intermediate.html | How to Convert a Single-Project Build into a Multi-Project Build in Gradle | 113 ms | How do I structure a build with multiple subprojects? |
| 8 | gradle-configuration-cache | en-natural | 1 | current/userguide/configuration_cache.html | Configuration Cache | 88 ms | How do I enable the configuration cache? |
| 9 | gradle-build-cache | en-natural | 8 | current/userguide/build_cache.html | Incremental build | 58 ms | How does the build cache reuse task outputs? |
| 10 | gradle-kotlin-dsl | en-natural | 1 | current/userguide/kotlin_dsl.html | Gradle Kotlin DSL Primer | 75 ms | How do I write a build script with the Kotlin DSL? |
| 11 | gradle-daemon | en-natural | 1 | current/userguide/gradle_daemon.html | Gradle Daemon | 81 ms | What does the Gradle daemon do and how do I stop it? |
| 12 | gradle-publishing | en-natural | 8 | current/userguide/publishing_setup.html | Guide to Testing Development Versions of Plugins | 64 ms | How do I publish a library to a repository? |
| 13 | gradle-plugins | en-natural | 1 | current/userguide/plugins_intermediate.html | Working with Plugins | 87 ms | How do I apply a plugin in the build script? |
| 14 | gradle-java-plugin-layout | en-natural | 2 | current/userguide/java_plugin.html | Maven Getting Started Guide | 69 ms | Where do the Java plugin sources and tests belong in the project layout? |
| 15 | gradle-toolchains | en-natural | 1 | current/userguide/toolchains.html | Toolchains for JVM projects | 79 ms | How do I configure Java toolchains for a project? |
| 16 | gradle-repositories-public | en-natural | 3 | current/userguide/declaring_repositories.html | Repository Types | 88 ms | How do I declare a public repository for dependencies? |
| 17 | gradle-dependency-constraints | en-natural | 8 | current/userguide/dependency_constraints.html | How to Upgrade Transitive Dependencies in Gradle | 110 ms | How do I add a version constraint for a transitive dependency? |
| 18 | gradle-cli-execute-tasks-3 | en-natural | 1 | current/userguide/command_line_interface_basics.html | Command-Line Interface Basics | 95 ms | Which command-line options can I pass when executing a Gradle task? |
| 19 | gradle-configuration-cache-enable | en-natural | 4 | current/userguide/configuration_cache_enabling.html | Build Cache | 73 ms | How do I enable the configuration cache for a build? |
| 20 | gradle-log-level-2 | en-natural | 4 | current/userguide/logging.html | Gradle User Manual: Version 9.9.3 | 69 ms | How do I set the Gradle log level for a build? |

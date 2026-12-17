# KB retrieval evaluation

- Generated: 2026-12-16T18:53:11.035767375Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-maven.yaml`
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
| Recall@10 | 0.750 |
| MRR@10 | 0.529 |
| Recall@10 (strict substring) | 0.750 |
| MRR@10 (strict substring) | 0.529 |
| p50 latency | 87 ms |
| p95 latency | 124 ms |
| warmup (excluded) | 5714 ms |
| Citation resolvable | 100.0% (15/15) |
| Expected terms found | 86.7% (13/15) |
| TableSectionTerm@10 | 0.0% (0/2) |
| TableSection@10 | 0.0% (0/2) |
| TableDocTerm@10 | 0.0% (0/2) |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| en-natural | 19 | 0.737 | 0.504 |
| de-paraphrase | 1 | 1.000 | 1.000 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | maven-pom | en-natural | 1 | pom.html | POM Reference | 28 ms | What is the POM and which elements does it contain? |
| 2 | maven-lifecycle | en-natural | 6 | guides/introduction/introduction-to-the-lifecycle.html | POM Reference | 124 ms | Which phases does the Maven build lifecycle have? |
| 3 | maven-lifecycle-de | de-paraphrase | 1 | guides/introduction/introduction-to-the-lifecycle.html | Introduction to the Build Lifecycle | 107 ms | Was sind die Phasen im Maven-Lifecycle? |
| 4 | maven-dependencies | en-natural | miss | guides/introduction/introduction-to-dependency-mechanism.html | PostgreSQL: Documentation: 19: 5. Bug Reporting Guidelines | 90 ms | How do I declare a dependency with a version? |
| 5 | maven-scopes | en-natural | 6 | guides/introduction/introduction-to-dependency-mechanism.html | The Test Report Aggregation Plugin | 125 ms | What does the test scope mean for a dependency? |
| 6 | maven-profiles | en-natural | 1 | guides/introduction/introduction-to-profiles.html | Introduction to Build Profiles | 105 ms | How do I build different configurations with profiles? |
| 7 | maven-repositories | en-natural | miss | guides/introduction/introduction-to-repositories.html | Configuring Maven | 87 ms | Where does Maven download artifacts from? |
| 8 | maven-layout | en-natural | miss | guides/introduction/introduction-to-the-standard-directory-layout.html | Part 1: Initializing the Project | 87 ms | Where do sources and tests belong in the project directory? |
| 9 | maven-plugins | en-natural | 1 | guides/introduction/introduction-to-plugins.html | Introduction to Maven Plugin Development | 88 ms | What is a Maven plugin and how is a goal bound to a phase? |
| 10 | maven-settings | en-natural | 4 | guides/mini/guide-configuring-maven.html | Apache Maven Project Roles | 114 ms | How do I configure Maven settings outside the project? |
| 11 | maven-install | en-natural | 2 | install.html | Installation | 67 ms | How do I install Apache Maven? |
| 12 | maven-five-minutes | en-natural | 1 | guides/getting-started/maven-in-five-minutes.html | Maven in 5 Minutes | 77 ms | How do I build my first project in five minutes? |
| 13 | maven-super-pom | en-natural | 6 | guides/introduction/introduction-to-the-pom.html | Migrating Builds From Apache Ant | 70 ms | What is the Super POM and which configuration does it provide? |
| 14 | maven-project-inheritance | en-natural | 1 | guides/introduction/introduction-to-the-pom.html | Introduction to the POM | 65 ms | How does project inheritance work in a Maven POM? |
| 15 | maven-reactor | en-natural | 1 | guides/mini/guide-multiple-modules.html | Guide to Working with Multiple Modules | 81 ms | How do I build several modules together with the reactor? |
| 16 | maven-mirror | en-natural | 3 | guides/mini/guide-mirror-settings.html | Introduction to Repositories | 96 ms | How do I configure a mirror for a repository in settings.xml? |
| 17 | maven-optional-dependency | en-natural | miss | guides/introduction/introduction-to-optional-and-excludes-dependencies.html | How to Exclude Transitive Dependencies in Gradle | 99 ms | How do I mark a dependency as optional so it is not transitive? |
| 18 | maven-filtering-resources | en-natural | miss | guides/mini/guide-filtering-resources.html | Maven Getting Started Guide | 68 ms | How do I filter resource files and replace properties during the build? |
| 19 | maven-toolchain-jdk | en-natural | 1 | guides/mini/guide-using-toolchains.html | Guide to Using Toolchains | 77 ms | How do I build with a specific JDK using toolchains? |
| 20 | maven-reproducible-build | en-natural | 1 | guides/mini/guide-reproducible-builds.html | Configuring for Reproducible Builds | 52 ms | How do I configure Maven for reproducible builds? |

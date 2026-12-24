# KB retrieval evaluation

- Generated: 2026-12-18T19:12:33.832821819Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/holdout/questions-holdout-new.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: scoped per question
- Questions: 160 (valid 160, invalid 0)
- Split: off (seed 42), selected 160/160
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Content SHA-256: a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a
- Schema: v12, app 0.3.0, commit 85973af
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@1 | 0.700 |
| Recall@5 | 0.856 |
| Recall@10 | 0.875 |
| MRR@10 | 0.765 |
| Recall@1 (strict substring) | 0.713 |
| Recall@5 (strict substring) | 0.863 |
| Recall@10 (strict substring) | 0.881 |
| MRR@10 (strict substring) | 0.774 |
| p50 latency | 83 ms |
| p95 latency | 291 ms |
| warmup (excluded) | 5858 ms |
| Citation resolvable | 100.0% (140/140) |
| Expected terms found | 100.0% (140/140) |
| TableSectionTerm@10 | 0.0% (0/63) |
| TableSection@10 | 0.0% (0/63) |
| TableDocTerm@10 | 0.0% (0/63) |

## Scope provenance

| Metric | Value |
|---|---|
| Labelled questions (gold product present, valid) | 160 |
| Automatic scope false positives | 0/160 (0.0%) |
| Gold-null questions (excluded from FP denominator) | 0 |
| Gold-null with an automatic effective product | 0 |
| Explicitly scoped questions | 160 |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 110 | 0.918 | 0.823 |
| en-natural | 40 | 0.825 | 0.675 |
| de-paraphrase | 10 | 0.600 | 0.483 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | holdout-new-springboot-0277f540c9 | identifier | 1 | documentation/spring-boot-docs/src/docs/antora/modules/how-to/pages/build.adoc | Build | 20 ms | How do I generate a CycloneDX SBOM in Spring Boot? |
| 2 | holdout-new-springboot-04f47faa71 | identifier | 2 | documentation/spring-boot-docs/src/docs/antora/modules/how-to/pages/docker-compose.adoc | SQL Databases | 122 ms | How do I customize the JDBC URL in Spring Boot? |
| 3 | holdout-new-springboot-1b8472a20e | identifier | miss | documentation/spring-boot-docs/src/docs/antora/modules/how-to/pages/spring-mvc.adoc | Testing Spring Boot Applications | 92 ms | How do I write an XML REST Service in Spring Boot? |
| 4 | holdout-new-springboot-28bf6f4314 | identifier | 2 | documentation/spring-boot-docs/src/docs/antora/modules/reference/pages/io/grpc.adoc | OAuth2 | 98 ms | What should I know about OAuth2 Resource Server in Spring Boot? |
| 5 | holdout-new-springboot-31f36efed6 | identifier | 3 | documentation/spring-boot-docs/src/docs/antora/modules/reference/pages/data/nosql.adoc | Testing Spring Boot Applications | 92 ms | How do I connect to a Neo4j Database in Spring Boot? |
| 6 | holdout-new-springboot-6ace2932df | identifier | 2 | documentation/spring-boot-docs/src/docs/antora/modules/reference/pages/security/oauth2.adoc | OAuth2 | 80 ms | How does Spring Boot document OAuth2 Client Registration for Common Providers? |
| 7 | holdout-new-springboot-88f584b56f | identifier | 1 | documentation/spring-boot-docs/src/docs/antora/modules/how-to/pages/data-access.adoc | Data Access | 88 ms | How do I expose Spring Data Repositories as a REST endpoint in Spring Boot? |
| 8 | holdout-new-springboot-94abd59775 | de-paraphrase | 1 | documentation/spring-boot-docs/src/docs/antora/modules/how-to/pages/logging.adoc | Logging | 83 ms | Wie verwende ich eine zusammengesetzte Konfiguration für Log4j 2 in Spring Boot? |
| 9 | holdout-new-springboot-e933bbb28a | identifier | 1 | documentation/spring-boot-docs/src/docs/antora/modules/how-to/pages/webserver.adoc | Embedded Web Servers | 81 ms | How do I use HTTP/2 with Reactor Netty in Spring Boot? |
| 10 | holdout-new-springboot-0432a97968 | en-natural | 1 | documentation/spring-boot-docs/src/docs/antora/modules/reference/pages/features/dev-services.adoc | Development-time Services | 79 ms | How do I use DevTools with Testcontainers at development time in Spring Boot? |
| 11 | holdout-new-springboot-0513c8f318 | identifier | miss | documentation/spring-boot-docs/src/docs/antora/modules/how-to/pages/native-image/developing-your-first-application.adoc | Embedded Web Servers | 74 ms | What should I know about Linux and macOS support in Spring Boot? |
| 12 | holdout-new-springboot-0979585540 | en-natural | 1 | documentation/spring-boot-docs/src/docs/antora/modules/reference/pages/features/json.adoc | JSON | 85 ms | How does Spring Boot document custom Serializers and Deserializers? |
| 13 | holdout-new-springboot-0e294bb47f | en-natural | 1 | documentation/spring-boot-docs/src/docs/antora/modules/reference/pages/using/packaging-for-production.adoc | Packaging Your Application for Production | 63 ms | How do I package my application for production in Spring Boot? |
| 14 | holdout-new-springboot-0e2f0e0fee | en-natural | miss | documentation/spring-boot-docs/src/docs/antora/modules/reference/pages/actuator/observability.adoc | Observability | 84 ms | Where can I find metrics via the OpenTelemetry API and SDK in Spring Boot? |
| 15 | holdout-new-springboot-10522908fe | en-natural | 1 | documentation/spring-boot-docs/src/docs/antora/modules/how-to/pages/nosql.adoc | NoSQL | 60 ms | How do I use Jedis Instead of Lettuce in Spring Boot? |
| 16 | holdout-new-springbatch-4bae229fb6 | en-natural | 1 | spring-batch-docs/modules/ROOT/pages/schema-appendix.adoc | Meta-Data Schema | 1258 ms | What should I know about recommendations for Indexing Metadata Tables in Spring Batch? |
| 17 | holdout-new-springbatch-554ddcc11e | en-natural | 1 | spring-batch-docs/modules/ROOT/pages/spring-batch-integration/launching-jobs-through-messages.adoc | Launching Batch Jobs through Messages | 207 ms | How do I transform a File into a JobLaunchRequest in Spring Batch? |
| 18 | holdout-new-springbatch-7f4a141482 | de-paraphrase | 2 | spring-batch-docs/modules/ROOT/pages/readers-and-writers/custom.adoc | The Domain Language of Batch | 48 ms | Wie mache ich einen ItemWriter wiederaufsetzbar? |
| 19 | holdout-new-springbatch-cf1cdad733 | en-natural | 2 | spring-batch-docs/modules/ROOT/pages/spring-batch-observability/jfr.adoc | What's new in Spring Batch 6 | 171 ms | What should I know about Java Flight Recorder (JFR) support in Spring Batch? |
| 20 | holdout-new-springbatch-078e2fa31b | en-natural | 1 | spring-batch-docs/modules/ROOT/pages/readersAndWriters.adoc | ItemReaders and ItemWriters | 179 ms | What should I know about ItemReaders and ItemWriters in Spring Batch? |
| 21 | holdout-new-springbatch-22ca34a9aa | en-natural | miss | spring-batch-docs/modules/ROOT/pages/step/chunk-oriented-processing/inheriting-from-parent.adoc | Spring Batch Integration | 139 ms | How do I merge lists in Spring Batch? |
| 22 | holdout-new-springbatch-376e499b04 | en-natural | miss | spring-batch-docs/modules/ROOT/pages/spring-batch-observability/micrometer.adoc | Spring Batch Observability | 151 ms | What should I know about custom metrics in Spring Batch? |
| 23 | holdout-new-springbatch-d849e02c95 | en-natural | miss | spring-batch-docs/modules/ROOT/pages/repeat.adoc | Spring Batch Integration | 143 ms | How do I use parallel processing in Spring Batch? |
| 24 | holdout-new-springbatch-15b1a35a5e | en-natural | 7 | spring-batch-docs/modules/ROOT/pages/readers-and-writers/item-reader-writer-implementations.adoc | Spring Batch Integration | 146 ms | How do I use MongoPagingItemReader in Spring Batch? |
| 25 | holdout-new-springbatch-eca2c544f6 | en-natural | 1 | spring-batch-docs/modules/ROOT/pages/readers-and-writers/flat-files.adoc | Flat Files | 124 ms | What should I know about flat files in Spring Batch? |
| 26 | holdout-new-postgresql-0217ed2e8c | identifier | 1 | /docs/current/rules-update.html | PostgreSQL: Documentation: 19: 39.4. Rules on INSERT, UPDATE, and DELETE | 66 ms | What should I know about rules on INSERT, UPDATE, and DELETE in PostgreSQL? |
| 27 | holdout-new-postgresql-4715def70e | identifier | 1 | /docs/current/xml-limits-conformance.html | PostgreSQL: Documentation: 19: D.3. XML Limits and Conformance to SQL/XML | 71 ms | What should I know about the only BY VALUE passing mechanism supported in PostgreSQL? |
| 28 | holdout-new-postgresql-4849fbc6ce | identifier | miss | /docs/current/ecpg-informix-compat.html | PostgreSQL: Documentation: 19: 34.10. Processing Embedded SQL Programs | 68 ms | What should I know about additional or missing embedded SQL statements in PostgreSQL? |
| 29 | holdout-new-postgresql-69a67d4c05 | identifier | 1 | /docs/current/plpgsql-development-tips.html | PostgreSQL: Documentation: 19: 41.12. Tips for Developing in PL/pgSQL | 65 ms | What should I know about tips for Developing in PL/pgSQL in PostgreSQL? |
| 30 | holdout-new-postgresql-6b29ca1cc9 | identifier | 1 | /docs/current/functions-matching.html | PostgreSQL: Documentation: 19: 9.7. Pattern Matching | 60 ms | Where can I find POSIX Regular Expression Details in PostgreSQL? |
| 31 | holdout-new-postgresql-7858abefc3 | identifier | 3 | /docs/current/populate.html | PostgreSQL: Documentation: 19: ANALYZE | 58 ms | How do I run ANALYZE Afterwards in PostgreSQL? |
| 32 | holdout-new-postgresql-87d4dd3fe8 | identifier | 3 | /docs/current/upgrading.html | PostgreSQL: Documentation: 19: pg_upgrade | 72 ms | How do I upgrade data via pg_upgrade in PostgreSQL? |
| 33 | holdout-new-postgresql-928f71148c | de-paraphrase | miss | /docs/current/gssapi-enc.html | PostgreSQL: Documentation: 19: 18.10. Secure TCP/IP Connections with GSSAPI Encryption | 69 ms | Wie sichere ich TCP/IP-Verbindungen mit GSSAPI-Verschlüsselung in PostgreSQL? |
| 34 | holdout-new-postgresql-c21b52b0f3 | identifier | 1 | /docs/current/plpgsql-cursors.html | PostgreSQL: Documentation: 19: 41.7. Cursors | 59 ms | How does PostgreSQL document UPDATE/DELETE WHERE CURRENT OF? |
| 35 | holdout-new-postgresql-c9fc5bbf55 | identifier | 2 | /docs/current/plperl-event-triggers.html | PostgreSQL: Documentation: 19: 43.7. PL/Perl Event Triggers | 55 ms | What should I know about PL/Perl Event Triggers in PostgreSQL? |
| 36 | holdout-new-postgresql-cdb83c1a6d | identifier | 2 | /docs/current/ecpg-descriptors.html | PostgreSQL: Documentation: 19: 34.7. Using Descriptor Areas | 62 ms | Where can I find SQLDA Descriptor Areas in PostgreSQL? |
| 37 | holdout-new-postgresql-d04f2063df | identifier | 1 | /docs/current/ssl-tcp.html | PostgreSQL: Documentation: 19: 18.9. Secure TCP/IP Connections with SSL | 59 ms | How do I secure TCP/IP Connections with SSL in PostgreSQL? |
| 38 | holdout-new-postgresql-de45774a15 | identifier | 3 | /docs/current/fdw-callbacks.html | PostgreSQL: Documentation: 19: TRUNCATE | 57 ms | What should I know about FDW Routines for TRUNCATE in PostgreSQL? |
| 39 | holdout-new-docker-042662b531 | identifier | 1 | /engine/deprecated/ | Deprecated Docker Engine features \| Docker Docs | 62 ms | What should I know about BLKIO weight options with cgroups v1 in Docker? |
| 40 | holdout-new-docker-0b5a300f61 | de-paraphrase | 1 | /engine/storage/drivers/device-mapper-driver/ | Device Mapper storage driver (deprecated) \| Docker Docs | 45 ms | Wie verwende ich das Hilfsprogramm device_tool in Docker? |
| 41 | holdout-new-docker-1f952c7fff | identifier | 1 | /build/building/secrets/ | Build secrets \| Docker Docs | 64 ms | How do I use GIT_AUTH_HEADER (custom authorization header) in Docker? |
| 42 | holdout-new-docker-317b62fb24 | identifier | 1 | /engine/containers/runmetrics/ | Runtime metrics \| Docker Docs | 47 ms | How do I run Docker on cgroup v2? |
| 43 | holdout-new-docker-454812799d | identifier | 1 | /engine/network/drivers/bridge/ | Bridge network driver \| Docker Docs | 62 ms | How do I use IPv6 in a user-defined bridge network in Docker? |
| 44 | holdout-new-docker-52b8823890 | identifier | 1 | /engine/containers/gpu/ | GPU access \| Docker Docs | 44 ms | How do I set NVIDIA capabilities in Docker? |
| 45 | holdout-new-docker-59ca3fd615 | identifier | 1 | /build/ci/github-actions/checks/ | Validating build configuration with GitHub Actions \| Docker Docs | 65 ms | How do I run checks with docker/build-push-action? |
| 46 | holdout-new-docker-59db87618e | identifier | miss | /engine/daemon/alternative-runtimes/ | Install Docker Engine on AlmaLinux \| Docker Docs | 92 ms | How do I use a containerd shim without installing on PATH in Docker? |
| 47 | holdout-new-docker-692fc2a4eb | identifier | 3 | /engine/network/drivers/ipvlan/ | Macvlan network driver \| Docker Docs | 54 ms | How do I use router-assigned IPv6 addresses in Docker? |
| 48 | holdout-new-docker-becbfa6ae0 | identifier | 9 | /engine/daemon/ipv6/ | Runtime metrics \| Docker Docs | 54 ms | How do I create an IPv6 network in Docker? |
| 49 | holdout-new-kubernetes-67831e1708 | identifier | 1 | /docs/concepts/architecture/cgroups/ | About cgroup v2 | 82 ms | What should I know about Linux Distribution cgroup v2 support in Kubernetes? |
| 50 | holdout-new-kubernetes-67a75f6440 | identifier | 1 | /docs/concepts/services-networking/network-policies/ | Network Policies | 64 ms | Where can I find NetworkPolicy and hostNetwork pods in Kubernetes? |
| 51 | holdout-new-kubernetes-72add2669e | identifier | 1 | /docs/concepts/cluster-administration/flow-control/ | API Priority and Fairness | 66 ms | How does Kubernetes document Enabling/Disabling API Priority and Fairness? |
| 52 | holdout-new-kubernetes-833dd065cb | identifier | 1 | /docs/concepts/containers/images/ | Images | 58 ms | How do I refer to imagePullSecrets on a Pod in Kubernetes? |
| 53 | holdout-new-kubernetes-9e67c56549 | identifier | 1 | /docs/concepts/cluster-administration/swap-memory-management/ | Swap memory management | 58 ms | How do I protect system-critical daemons for I/O latency in Kubernetes? |
| 54 | holdout-new-kubernetes-ef8a241c21 | en-natural | 1 | /docs/concepts/containers/runtime-class/ | Runtime Class | 51 ms | How do I create the corresponding RuntimeClass resources in Kubernetes? |
| 55 | holdout-new-kubernetes-00264a21cc | de-paraphrase | 1 | /docs/concepts/workloads/controllers/replicaset/ | ReplicaSet | 45 ms | Wie verwende ich ein ReplicaSet als Ziel für den Horizontal Pod Autoscaler? |
| 56 | holdout-new-kubernetes-03ef35b3be | en-natural | 1 | /docs/concepts/extend-kubernetes/compute-storage-net/device-plugins/ | Device Plugins | 48 ms | How do I get a gRPC endpoint in Kubernetes? |
| 57 | holdout-new-kubernetes-049aeb9aa8 | en-natural | 2 | /docs/concepts/storage/volume-populators-and-data-sources/ | Volume Populators and Data Sources | 52 ms | How do I use a cross-namespace volume data source in Kubernetes? |
| 58 | holdout-new-kubernetes-05add7c7bd | en-natural | 1 | /docs/concepts/scheduling-eviction/node-pressure-eviction/ | Node-pressure Eviction | 68 ms | What should I know about Schedulable resources and eviction policies in Kubernetes? |
| 59 | holdout-new-maven-023709b90d | identifier | 1 | /guides/mini/guide-creating-archetypes.html | Guide to Creating Archetypes | 76 ms | How do I create a new project and pom.xml for the archetype artifact in Maven? |
| 60 | holdout-new-maven-11165521ad | identifier | 1 | /guides/mini/guide-site.html | Creating a site | 63 ms | How do I deploy to GitHub Pages or Apache svnpubsub/gitpubsub in Maven? |
| 61 | holdout-new-maven-c3b3bf6db2 | identifier | 1 | /guides/mini/guide-naming-conventions.html | Naming convention of Maven coordinates | 49 ms | How does Maven document unstable versions (SNAPSHOT)? |
| 62 | holdout-new-maven-d6e4b4974d | de-paraphrase | 1 | /configure.html | Configuring Apache Maven | 51 ms | Wie setze ich die Umgebungsvariable MAVEN_REPO_CENTRAL? |
| 63 | holdout-new-maven-0135f99f39 | en-natural | miss | /guides/plugin/guide-java-plugin-development.html | Maven Shell | 46 ms | How do I shorten the command line in Maven? |
| 64 | holdout-new-maven-04c5d0fe4f | en-natural | 2 | /guides/mini/guide-generating-sources.html | Maven Getting Started Guide | 36 ms | How do I generate sources in Maven? |
| 65 | holdout-new-maven-06d7149c5c | en-natural | 1 | /guides/mini/guide-migration-to-mvn4.html | Starting with Maven 4 | 58 ms | What should I know about new way to declare source directories in Maven? |
| 66 | holdout-new-maven-0f8ec51e55 | en-natural | 1 | /guides/mini/guide-testing-archetypes.html | Guide to Testing Archetypes | 53 ms | How do I test an archetype that needs a parent project in Maven? |
| 67 | holdout-new-gradle-396ecc4fef | identifier | 2 | /current/userguide/userguide_single.html | Build Environment Configuration | 115 ms | What should I know about environment variables (JAVA_HOME) in Gradle? |
| 68 | holdout-new-gradle-75037ec742 | identifier | 1 | /current/userguide/binary_plugin_advanced.html | Binary Plugin | 62 ms | How do I extend the org.gradle.api.Plugin interface? |
| 69 | holdout-new-gradle-c02e4c4311 | identifier | 1 | /current/userguide/how_to_convert_single_build_to_multi_build.html | How to Convert a Single-Project Build into a Multi-Project Build in Gradle | 52 ms | How do I update settings.gradle(.kts)? |
| 70 | holdout-new-gradle-d33f7730df | identifier | 1 | /current/userguide/part7_writing_plugins.html | Part 7: Writing Plugins | 54 ms | How do I add a license.txt file in Gradle? |
| 71 | holdout-new-gradle-0515ce034c | en-natural | 8 | /current/userguide/writing_plugins.html | Working with Plugins | 60 ms | How do I apply the plugin to my project in Gradle? |
| 72 | holdout-new-gradle-107a15c94e | identifier | 4 | /current/userguide/upgrading_version_6.html | Gradle User Manual: Version 9.9.3 | 77 ms | What should I know about fewer dependencies being available in IDEA in Gradle? |
| 73 | holdout-new-gradle-132016ab34 | identifier | 1 | /current/userguide/upgrading_version_8.html | Upgrading within Gradle 8.x | 65 ms | What should I know about deprecated javaHome property of ForkOptions in Gradle? |
| 74 | holdout-new-gradle-1bd339b391 | de-paraphrase | miss | /current/userguide/task_configuration_avoidance.html | Gradle User Manual: Version 9.9.3 | 55 ms | Wie verwende ich eine TaskProvider-Variable in Gradle? |
| 75 | holdout-new-junit-f122577ffb | identifier | 2 | /6.1.3/running-tests/console-launcher.html | Capturing Standard Output/Error | 59 ms | How do I redirect standard Output/Error to Files in JUnit? |
| 76 | holdout-new-junit-2ce0afbef1 | en-natural | 2 | /6.1.3/extensions/test-instance-pre-construct-callback.html | Test Instance Lifecycle | 58 ms | Where can I find Test Instance Pre-construct Callback in JUnit? |
| 77 | holdout-new-junit-2db129e5f7 | en-natural | 1 | /6.1.3/appendix.html | Appendix | 54 ms | How does JUnit document bill of Materials (BOM)? |
| 78 | holdout-new-junit-43ab2610de | en-natural | 1 | /6.1.3/advanced-topics/testkit.html | JUnit Platform Test Kit | 48 ms | How do I verify Test Discovery in JUnit? |
| 79 | holdout-new-junit-4fad0915d8 | de-paraphrase | miss | /6.1.3/extensions/registering-extensions.html | Migrating from JUnit 4 | 49 ms | Wie aktiviere ich die automatische Erkennung von Erweiterungen in JUnit? |
| 80 | holdout-new-junit-538909736d | en-natural | miss | /6.1.3/running-tests/build-support.html | JUnit Platform Test Kit | 48 ms | How do I filter by Test Class Names in JUnit? |
| 81 | holdout-new-junit-7d9324e0e2 | en-natural | 1 | /6.1.3/extensions/supported-utilities-in-extensions.html | Supported Utilities in Extensions | 51 ms | What should I know about field and Method Search Semantics in JUnit? |
| 82 | holdout-new-junit-8e962fdf76 | en-natural | 1 | /6.1.3/advanced-topics/junit-platform-reporting.html | JUnit Platform Reporting | 49 ms | Where can I find legacy XML format in JUnit? |
| 83 | holdout-new-typescript-31a4504302 | identifier | 1 | packages/documentation/copy/en/reference/Advanced Types.md | Advanced Types | 56 ms | What should I know about interfaces vs. type aliases in TypeScript? |
| 84 | holdout-new-typescript-490b4b9481 | de-paraphrase | miss | packages/documentation/copy/en/reference/Iterators and Generators.md | TypeScript for Functional Programmers | 37 ms | Wie richte ich TypeScript auf ES5 aus? |
| 85 | holdout-new-typescript-847b24a5cf | en-natural | 1 | packages/documentation/copy/en/reference/Variable Declarations.md | Variable Declaration | 54 ms | How does TypeScript document using and await using in older runtimes? |
| 86 | holdout-new-typescript-e5e27bb14a | en-natural | 1 | packages/documentation/copy/en/reference/Namespaces.md | Namespaces | 64 ms | What should I know about Validators in a single file in TypeScript? |
| 87 | holdout-new-typescript-1557973815 | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Type Manipulation/Indexed Access Types.md | Indexed Access Types | 45 ms | Where can I find indexed Access Types in TypeScript? |
| 88 | holdout-new-typescript-199da3427e | en-natural | 1 | packages/documentation/copy/en/reference/Symbols.md | Symbols | 51 ms | How do I use unique symbol in TypeScript? |
| 89 | holdout-new-typescript-6b2c976e29 | en-natural | miss | packages/documentation/copy/en/reference/Type Compatibility.md | TypeScript for Functional Programmers | 52 ms | What should I know about function Parameter Bivariance in TypeScript? |
| 90 | holdout-new-typescript-8263b64a8f | en-natural | 1 | packages/documentation/copy/en/reference/Triple-Slash Directives.md | Triple-Slash Directives | 57 ms | How do I preprocess input files in TypeScript? |
| 91 | holdout-new-homeassistant-058cacb995 | identifier | 1 | source/_integrations/blebox.markdown | blebox | 340 ms | What should I know about Simon 54 GO CONTROL B (DENB1W.01) in Home Assistant? |
| 92 | holdout-new-homeassistant-0716487d0b | identifier | 1 | source/_triggers/air_quality.pm25_changed.markdown | PM2.5 level changed | 251 ms | How does Home Assistant handle a PM2.5 level changed event? |
| 93 | holdout-new-homeassistant-076a256b1a | identifier | 1 | source/_integrations/owntracks.markdown | owntracks | 154 ms | How do I use mobile and fixed iBeacons together in Home Assistant? |
| 94 | holdout-new-homeassistant-08dab1ce40 | identifier | 1 | source/_integrations/homematic.markdown | homematic | 117 ms | What should I know about homematic.keypress events for Homematic IP devices in Home Assistant? |
| 95 | holdout-new-homeassistant-0f5639d145 | identifier | 5 | source/_actions/bang_olufsen.beolink_join.markdown | Beolink join | 162 ms | How do I join the radio source on a Beolink Converter NL/ML in Home Assistant? |
| 96 | holdout-new-homeassistant-1192c3606e | identifier | 4 | source/_docs/automation/yaml.markdown | Do I need to learn YAML to use Home Assistant? | 162 ms | How do I migrate your YAML automations to automations.yaml in Home Assistant? |
| 97 | holdout-new-homeassistant-1282080eed | de-paraphrase | 3 | source/voice_control/thirteen-usd-voice-remote.markdown | $13 voice assistant for Home Assistant | 126 ms | Wie entferne ich die Wi-Fi-Zugangsdaten vom ATOM Echo in Home Assistant? |
| 98 | holdout-new-homeassistant-1336c07774 | identifier | 1 | source/_triggers/air_quality.pm10_crossed_threshold.markdown | PM10 level crossed threshold | 70 ms | How does Home Assistant handle a PM10 level crossed threshold event? |
| 99 | holdout-new-homeassistant-141d69004e | identifier | 2 | source/_integrations/kodi.markdown | Turn off media player | 145 ms | How do I turn Kodi on/off (media player action) in Home Assistant? |
| 100 | holdout-new-homeassistant-1d56293b5b | identifier | miss | source/_integrations/spaceapi.markdown | What hardware do I need to run Home Assistant? | 87 ms | What should I know about public access and CORS in Home Assistant? |
| 101 | holdout-new-homeassistant-21b63e3a4a | identifier | miss | source/_integrations/rest_command.markdown | Do I need to know how to code to use Home Assistant? | 141 ms | How do I use a REST command as an action in an automation in Home Assistant? |
| 102 | holdout-new-homeassistant-291d4fde3f | identifier | 1 | source/_integrations/iseo_argo_ble.markdown | iseo_argo_ble | 100 ms | How do I add your ISEO lock to Home Assistant? |
| 103 | holdout-new-homeassistant-2a8fbdbea4 | identifier | miss | source/_template_functions/to_json.markdown | MQTT binary sensor | 112 ms | How do I publish sensor data via MQTT in Home Assistant? |
| 104 | holdout-new-cleancode-5d56764ecc | identifier | miss | clean-code.pdf | clean-code | 64 ms | How do I extract Try/Catch Blocks in Clean Code? |
| 105 | holdout-new-cleancode-263d132db7 | en-natural | 4 | clean-code.pdf | clean-code | 52 ms | How does Clean Code calculate throughput on a single thread? |
| 106 | holdout-new-cleancode-496b653eca | en-natural | 4 | clean-code.pdf | clean-code | 60 ms | How do I use solution Domain Names in Clean Code? |
| 107 | holdout-new-cleancode-66f0e125fb | en-natural | 1 | clean-code.pdf | clean-code | 63 ms | What should I know about closing Brace Comments in Clean Code? |
| 108 | holdout-new-cleancode-87af06ea54 | en-natural | 4 | clean-code.pdf | clean-code | 53 ms | How do I get clean via emergent design in Clean Code? |
| 109 | holdout-new-db2luw-00a06cff4c | identifier | 1 | db2_commands_115.pdf | IBM Db2 V11.5: Command Reference | 385 ms | What should I know about db2daslevel - Show DAS level? |
| 110 | holdout-new-db2luw-00fffd38b0 | identifier | 1 | db2_api_guide_115.pdf | IBM Db2 V11.5: APIs | 291 ms | Where can I find db2SyncSatelliteStop - Pause satellite synchronization? |
| 111 | holdout-new-db2luw-011a308257 | identifier | 1 | db2_config_param_115.pdf | IBM Db2 V11.5: Configuration Parameters | 252 ms | How does Db2 for Linux, UNIX and Windows document keystore_location - Keystore location? |
| 112 | holdout-new-db2luw-06a30f6949 | identifier | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 300 ms | What should I know about PACKAGE_SCHEMA global variable in Db2 for Linux, UNIX and Windows? |
| 113 | holdout-new-db2luw-0a450c1770 | identifier | 1 | db2_built-in_routines_and_views_115.pdf | IBM Db2 V11.5: Built-In Routines and Views | 377 ms | Where can I find MON_GET_GROUP_BUFFERPOOL - Get group buffer pool metrics in Db2 for Linux, UNIX and Windows? |
| 114 | holdout-new-db2luw-0fd6e8101d | identifier | 1 | db2_sql_procedural_lang_115.pdf | IBM Db2 V11.5: SQL Procedural Languages (PL/SQL) Support | 131 ms | How does Db2 for Linux, UNIX and Windows document dropping packages (PL/SQL)? |
| 115 | holdout-new-db2luw-15347b9364 | identifier | 1 | db2_sec_guide_115.pdf | IBM Db2 11.5: Database Security Guide | 217 ms | What should I know about authorization ID privileges: SETSESSIONUSER in Db2 for Linux, UNIX and Windows? |
| 116 | holdout-new-db2luw-3001311fb2 | identifier | 1 | db2_perf_tune_115.pdf | IBM Db2 V11.5: Performance Tuning | 159 ms | How do I use the Db2 trace facility for text search operations? |
| 117 | holdout-new-db2luw-8878da13fa | identifier | 1 | db2_data_recov_ha_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 144 ms | How do I remove an automated HADR cluster with Pacemaker in Db2 for Linux, UNIX and Windows? |
| 118 | holdout-new-db2luw-040659c4b0 | identifier | 1 | db2_commands_115.pdf | IBM Db2 V11.5: Command Reference | 161 ms | What should I know about UNCATALOG LDAP NODE in Db2 for Linux, UNIX and Windows? |
| 119 | holdout-new-db2luw-0bf4b6d048 | identifier | 1 | db2_built-in_routines_and_views_115.pdf | IBM Db2 V11.5: Built-In Routines and Views | 321 ms | Where can I find MON_GET_APPLICATION_ID - Get connection application ID in Db2 for Linux, UNIX and Windows? |
| 120 | holdout-new-db2luw-0d0c4c4ed6 | identifier | 1 | db2_commands_115.pdf | IBM Db2 V11.5: Command Reference | 126 ms | How does Db2 for Linux, UNIX and Windows document UNCATALOG ODBC DATA SOURCE? |
| 121 | holdout-new-db2luw-0ea83a9bdd | identifier | 1 | db2_config_param_115.pdf | IBM Db2 V11.5: Configuration Parameters | 129 ms | What should I know about varchar2_compat - Varchar2 compatibility database in Db2 for Linux, UNIX and Windows? |
| 122 | holdout-new-zos-00e5caf3a2 | identifier | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 544 ms | How do I delete the data set and its IDCAMS DEFINE in z/OS? |
| 123 | holdout-new-zos-0b6dc8435c | identifier | 1 | zos_abcs_vol1.pdf | ABCs of z/OS System Programming Volume 1 | 179 ms | Where can I find SMP/E Internet Service Retrieval in z/OS? |
| 124 | holdout-new-zos-1356df69e5 | identifier | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 322 ms | How do I interface with CICS, IMS, batch, or TSO/E in z/OS? |
| 125 | holdout-new-zos-5c1b5245b1 | identifier | 1 | ieaa600_v3r2.pdf | z/OS: z/OS MVS Assembler Services Guide | 242 ms | What should I know about unicode instruction services: CSRUNIC in z/OS? |
| 126 | holdout-new-zos-5df2c94403 | identifier | 1 | zos_program_management_advanced.pdf | z/OS: z/OS MVS Program Management: Advanced Facilities | 289 ms | How do I map object module XSD items to GOFF format in z/OS? |
| 127 | holdout-new-zos-0172be02f0 | identifier | miss | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 133 ms | How do I set up z/OS UNIX (1)? |
| 128 | holdout-new-zos-0c4332ce23 | identifier | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 113 ms | How do I stop BPXAS address spaces in z/OS? |
| 129 | holdout-new-zos-170b9ed1f6 | identifier | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 103 ms | Where can I find z/OS IP search order for FTP? |
| 130 | holdout-new-db2zos-ca400a717b | identifier | 1 | db2z_12_codesbook.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 127 ms | What should I know about service task plan names in Db2 for z/OS? |
| 131 | holdout-new-db2zos-45abbd8c4d | identifier | 1 | db2z_12_codesbook.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 85 ms | Where can I find z/OS diagnostic services in Db2 for z/OS? |
| 132 | holdout-new-db2zos-d2feb09a62 | identifier | 1 | db2z_12_codesbook.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 87 ms | What should I know about Db2 Utilities Suite for z/OS? |
| 133 | holdout-new-db2zos-c6c7fad932 | identifier | 1 | db2z_12_codesbook.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 93 ms | Where can I find Db2 abend completion codes (X'04E' and X'04F)? |
| 134 | holdout-new-cics-0e07c487e5 | identifier | 1 | cics_start_to_finish.pdf | Introduction to CICS Transaction Server and the Ecosystem | 133 ms | What should I know about CECI for interactive testing in CICS? |
| 135 | holdout-new-cics-9776024ac3 | identifier | 1 | cics_architecture.pdf | Architect's Guide to IBM CICS on System z | 104 ms | Where can I find front End Programming Interface (FEPI) in CICS? |
| 136 | holdout-new-cics-02f83cc9e7 | identifier | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 124 ms | How do I update records from BDAM data sets in CICS? |
| 137 | holdout-new-cics-0669a15e6c | identifier | 1 | configuring_pdf.pdf | CICS TS for z/OS: Configuring CICS | 125 ms | How do I change the CMDSEC and RESSEC values in CICS? |
| 138 | holdout-new-cics-09c7c7ea8c | identifier | 1 | security-guide_pdf.pdf | CICS TS for z/OS: RACF Security Guide | 133 ms | How do I enable logging for QUERY SECURITY in CICS? |
| 139 | holdout-new-cics-0d5441fce2 | identifier | 1 | intercommunication_pdf.pdf | CICS TS for z/OS: Intercommunication Guide | 134 ms | Where can I find APPC connections to non-CICS TS for z/OS systems? |
| 140 | holdout-new-cics-1873f4e255 | identifier | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 69 ms | What should I know about CICS-supplied groups not in DFHLIST? |
| 141 | holdout-new-cics-1905895150 | identifier | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 84 ms | Where can I find CICS subpools in the ERDSA? |
| 142 | holdout-new-cics-1e73bf69b8 | identifier | 1 | cics_start_to_finish.pdf | Introduction to CICS Transaction Server and the Ecosystem | 83 ms | How does CICS document coupling facility LP and the ICMF? |
| 143 | holdout-new-cics-4daf68a409 | identifier | 1 | cics_start_to_finish.pdf | Introduction to CICS Transaction Server and the Ecosystem | 92 ms | Where can I find CICS implementation of the z/OS logger? |
| 144 | holdout-new-cics-58da2026be | identifier | 1 | cics_start_to_finish.pdf | Introduction to CICS Transaction Server and the Ecosystem | 91 ms | Where can I find CEMT: The master terminal transaction in CICS? |
| 145 | holdout-new-cobol-02bf211bee | identifier | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 241 ms | What should I know about internal floating-point (COMP-1 and COMP-2) items in COBOL? |
| 146 | holdout-new-cobol-048d13f484 | en-natural | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 153 ms | Where can I find COBOL function prototype definition structure? |
| 147 | holdout-new-cobol-079bb84c30 | identifier | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 150 ms | How do I build IGZUOPT and IGZQUOPT runtime option control block in COBOL? |
| 148 | holdout-new-cobol-0cb9910291 | identifier | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 109 ms | How do I merge special registers in COBOL? |
| 149 | holdout-new-cobol-0db4138f47 | identifier | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 125 ms | How do I use WRITE for indexed files in COBOL? |
| 150 | holdout-new-cobol-0f46cf9580 | identifier | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 132 ms | How do I create object code (SYSLIN or SYSPUNCH) in COBOL? |
| 151 | holdout-new-cobol-15201d69ca | identifier | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 128 ms | How do I compare UTF-8 and other character-string operands in COBOL? |
| 152 | holdout-new-cobol-172ccbbc25 | identifier | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 94 ms | Where can I find allocation of record areas for VSAM files in COBOL? |
| 153 | holdout-new-cobol-1a26f8a4f5 | identifier | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 158 ms | How does COBOL document SQL host variable containing FILLER data items? |
| 154 | holdout-new-cobol-1c18040fd8 | identifier | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 103 ms | What should I know about statements to load records into a VSAM file in COBOL? |
| 155 | holdout-new-hlasm-00ed5c93eb | identifier | 1 | asmr1024_pdf.pdf | High Level Assembler for z/OS & z/VM & z/VSE: HLASM V1R6 Language Reference | 131 ms | What should I know about subscripted SETB symbols in HLASM? |
| 156 | holdout-new-hlasm-03436ce425 | identifier | 1 | asmg1025_pdf.pdf | High Level Assembler for z/OS & z/VM & z/VSE: HLASM V1R6 General Information | 115 ms | How do I read edited macros (z/VSE only) in HLASM? |
| 157 | holdout-new-hlasm-08ba968499 | identifier | 1 | asmtug25_pdf.pdf | High Level Assembler for z/OS & z/VM & z/VSE: HLASM V1R6 Toolkit Feature User's Guide | 87 ms | How does HLASM document ASMXREF User Abends? |
| 158 | holdout-new-hlasm-2ece5eadc8 | identifier | 1 | asmp1024_pdf.pdf | High Level Assembler for z/OS & z/VM & z/VSE: HLASM V1R6 Programmer's Guide | 124 ms | How do I specify the source file SYSIPT in HLASM? |
| 159 | holdout-new-hlasm-0c45cec408 | identifier | 1 | asmtug25_pdf.pdf | High Level Assembler for z/OS & z/VM & z/VSE: HLASM V1R6 Toolkit Feature User's Guide | 61 ms | Where can I find ASMXREF Language File in HLASM? |
| 160 | holdout-new-hlasm-3611f34518 | identifier | 1 | asmp1024_pdf.pdf | High Level Assembler for z/OS & z/VM & z/VSE: HLASM V1R6 Programmer's Guide | 90 ms | How do I specify the listing file SYSLST in HLASM? |

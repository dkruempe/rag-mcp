# KB retrieval evaluation

- Generated: 2026-12-17T05:32:12.589302194Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/holdout/questions-holdout.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: ignored (product=null, MCP default path)
- Questions: 240 (valid 240, invalid 0)
- Split: off (seed 42), selected 240/240
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Content SHA-256: a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a
- Schema: v12, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@1 | 0.621 |
| Recall@5 | 0.792 |
| Recall@10 | 0.850 |
| MRR@10 | 0.694 |
| Recall@1 (strict substring) | 0.608 |
| Recall@5 (strict substring) | 0.783 |
| Recall@10 (strict substring) | 0.842 |
| MRR@10 (strict substring) | 0.683 |
| p50 latency | 61 ms |
| p95 latency | 156 ms |
| warmup (excluded) | 5619 ms |
| Citation resolvable | 100.0% (204/204) |
| Expected terms found | 85.9% (128/149) |
| TableSectionTerm@10 | 8.9% (9/101) |
| TableSection@10 | 10.9% (11/101) |
| TableDocTerm@10 | 8.9% (9/101) |

## Scope provenance

| Metric | Value |
|---|---|
| Labelled questions (gold product present, valid) | 225 |
| Automatic scope false positives | 1/225 (0.4%) |
| Gold-null questions (excluded from FP denominator) | 15 |
| Gold-null with an automatic effective product | 9 |
| Explicitly scoped questions | 0 |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 26 | 0.962 | 0.873 |
| en-natural | 154 | 0.838 | 0.654 |
| de-paraphrase | 35 | 0.829 | 0.735 |
| table | 15 | 0.800 | 0.756 |
| code | 1 | 1.000 | 1.000 |
| error | 2 | 1.000 | 0.292 |
| syntax | 2 | 1.000 | 1.000 |
| heading | 5 | 0.800 | 0.525 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | table-retrieval-17 | table | 1 | intercommunication_pdf.pdf | CICS TS for z/OS: Intercommunication Guide | 69 ms | Which table entry or value is listed for DFHIR000? |
| 2 | chunk-cics-file-attributes | table | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 202 ms | Which attributes does a CICS FILE resource definition support? |
| 3 | table-fresh-04 | table | 1 | configuring_pdf.pdf | CICS TS for z/OS: Configuring CICS | 79 ms | What is DFHXQMN? |
| 4 | cics-commarea | identifier | 1 | title ~ /.*Developing CICS Applications.*/ | CICS TS for z/OS: Developing CICS Applications | 87 ms | How do I pass data with DFHCOMMAREA? |
| 5 | cics-de-commarea | de-paraphrase | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 127 ms | Wie übergebe ich Daten mit einer COMMAREA zwischen CICS-Programmen? |
| 6 | cics-db2-attachment-tuning | en-natural | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 150 ms | How do I tune the CICS Db2 attachment facility? |
| 7 | cics-akpfreq | identifier | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 131 ms | What is the activity keypoint frequency (AKPFREQ)? |
| 8 | cics-abend-handling | en-natural | 8 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 111 ms | How does CICS handle abends in an application program? |
| 9 | cics-default-user | en-natural | 1 | security-guide_pdf.pdf | CICS TS for z/OS: RACF Security Guide | 100 ms | What is the CICS default user ID? |
| 10 | cics-monitor-response-time | en-natural | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 87 ms | How do I monitor response time in CICS? |
| 11 | cics-transaction-routing | en-natural | 1 | intercommunication_pdf.pdf | CICS TS for z/OS: Intercommunication Guide | 84 ms | How does transaction routing work in CICS? |
| 12 | table-retrieval-27 | table | miss | cics_start_to_finish.pdf | Auto-configuration | 162 ms | Which table entry or value is listed for Auto install? |
| 13 | cics-channel-best-practices | en-natural | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 90 ms | What are the best practices for designing a channel? |
| 14 | cics-sos-dsa | en-natural | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 82 ms | What causes short-on-storage conditions in dynamic storage areas? |
| 15 | table-fresh-09 | table | 1 | configuring_pdf.pdf | CICS TS for z/OS: Configuring CICS | 52 ms | What is DFHDTAOR? |
| 16 | cc-concurrency-defense | en-natural | 1 | clean-code.pdf | clean-code | 108 ms | Which principles make concurrent code safer? |
| 17 | cc-comments-bad-code | en-natural | 1 | clean-code.pdf | clean-code | 86 ms | Do comments make bad code acceptable? |
| 18 | cc-avoid-disinformation | en-natural | 1 | clean-code.pdf | clean-code | 80 ms | Why does a name that carries disinformation hurt readability? |
| 19 | cc-boundaries-third-party | en-natural | miss | clean-code.pdf | clean-code | 103 ms | How should third-party code be handled at a boundary? |
| 20 | cc-three-laws-tdd | en-natural | 1 | clean-code.pdf | clean-code | 94 ms | What are the three laws of test-driven development? |
| 21 | cc-first | en-natural | 1 | clean-code.pdf | clean-code | 130 ms | What does the F.I.R.S.T. acronym require from unit tests? |
| 22 | cc-unchecked-exceptions | en-natural | 1 | clean-code.pdf | clean-code | 82 ms | Why should I use unchecked exceptions instead of checked ones? |
| 23 | cc-meaningful-distinctions | en-natural | miss | clean-code.pdf | Display Names | 96 ms | How do I keep names that mean different things distinguishable? |
| 24 | cc-intention-revealing-names | en-natural | 1 | clean-code.pdf | clean-code | 105 ms | How should I name a variable so the name reveals its intent? |
| 25 | cc-smells | en-natural | 1 | clean-code.pdf | clean-code | 179 ms | What are code smells and which heuristics does the catalogue list? |
| 26 | cc-function-arguments | en-natural | 1 | clean-code.pdf | clean-code | 62 ms | How many arguments should a function have? |
| 27 | cc-dont-return-null | en-natural | miss | clean-code.pdf | clean-code | 58 ms | Why should a method not return null? |
| 28 | cc-law-of-demeter | en-natural | 1 | clean-code.pdf | clean-code | 78 ms | What does the Law of Demeter say about a method talking to objects? |
| 29 | cc-classes-srp | en-natural | miss | clean-code.pdf | clean-code | 92 ms | When should a class be split because it has too many responsibilities? |
| 30 | cc-one-thing | en-natural | miss | clean-code.pdf | clean-code | 57 ms | What does it mean that a function should do one thing? |
| 31 | table-retrieval-05 | table | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 136 ms | Which table entry or value is listed for INDEXED3? |
| 32 | cobol-nat-inline-perform | en-natural | miss | cobol_programming_guide.pdf | clean-code | 196 ms | Should I write the code a routine executes inside the loop or in a separate paragraph? |
| 33 | cobol-ident-inspect | identifier | 1 | title ~ /.*(Language Reference\|Programming Guide).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 121 ms | How does INSPECT count or replace characters in a data item? |
| 34 | cobol-evaluate | en-natural | 1 | title ~ /.*Language Reference.*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 84 ms | How does the EVALUATE statement work? |
| 35 | chunk-cobol-initialize | syntax | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 100 ms | What is the syntax of the COBOL INITIALIZE statement? |
| 36 | cobol-nat-vsam-close | en-natural | 3 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 85 ms | What happens when a VSAM file is closed? |
| 37 | cobol-ident-unstring | identifier | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 88 ms | How does UNSTRING split one field into multiple fields? |
| 38 | de-free-call-sub | de-paraphrase | 1 | title ~ /Programming Guide/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 74 ms | Wie rufe ich ein COBOL-Unterprogramm auf? |
| 39 | cobol-nat-binary-search | en-natural | miss | title ~ /.*(Language Reference\|Programming Guide).*/ | PostgreSQL: Documentation: 19: 63.3. Index Scanning | 156 ms | How can I locate a table entry without scanning every element? |
| 40 | chunk-cobol-move | table | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 102 ms | Which rules apply to elementary MOVE statements in COBOL? |
| 41 | table-fresh-12 | table | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 72 ms | What is IA7690-7770? |
| 42 | cobol-nat-figurative-constants | en-natural | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 127 ms | What values do figurative constants such as ZERO, SPACE, and HIGH-VALUE represent? |
| 43 | cobol-ident-evaluate | identifier | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 135 ms | How does EVALUATE choose between multiple alternative conditions? |
| 44 | chunk-cobol-file-status | error | 4 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 101 ms | What do COBOL file status codes mean and where are they documented? |
| 45 | de-free-copy | de-paraphrase | miss | title ~ /Programming Guide\|Language Reference/ | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 127 ms | Wie binde ich eine kopierte Datenstruktur ein? |
| 46 | de-free-pufferpool | de-paraphrase | 5 | title ~ /Configuration Parameters/ | IBM Db2 V11.5: Performance Tuning | 128 ms | Was ist der Pufferpool in Db2? |
| 47 | de-free-sortheap | de-paraphrase | miss | title ~ /Configuration Parameters/ | Swap memory management | 96 ms | Wie erhöhe ich den Speicher für den Sortierbereich? |
| 48 | de-free-explain | de-paraphrase | 5 | title ~ /Performance Tuning/ | PostgreSQL: Documentation: 19: 14.1. Using EXPLAIN | 202 ms | Wie lese ich den Ausführungsplan einer Abfrage? |
| 49 | de-free-hadr | de-paraphrase | 1 | title ~ /Data Recovery/ | IBM Db2 V11.5: Data Recovery and High Availability | 82 ms | Wie lese ich von einer HADR-Standby-Datenbank? |
| 50 | de-free-restore | de-paraphrase | 1 | title ~ /Data Recovery/ | IBM Db2 V11.5: Data Recovery and High Availability | 70 ms | Wie stelle ich eine Datenbank aus einer Sicherung wieder her? |
| 51 | de-free-lock | de-paraphrase | miss | title ~ /SQL Reference/ | PostgreSQL: Documentation: 19: 13.3. Explicit Locking | 112 ms | Wie sperre ich eine Tabelle explizit? |
| 52 | db2-merge | en-natural | miss | title ~ /.*SQL Reference.*/ | PostgreSQL: Documentation: 19: 2.4. Populating a Table With Rows | 128 ms | How do I merge rows into a table? |
| 53 | table-retrieval-30 | table | 3 | db2_sql_reference_115.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 156 ms | Which table entry or value is listed for JIS format? |
| 54 | table-retrieval-31 | table | miss | db2_sec_guide_115.pdf | IBM Db2 V11.5: Built-In Routines and Views | 88 ms | Which table entry or value is listed for MON_GET_CF? |
| 55 | db2-cmd-restore | en-natural | 3 | db2_commands_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 87 ms | How do I restore a database from a backup image? |
| 56 | db2-sql-declare-global-temp-table | identifier | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 120 ms | How do I declare a global temporary table with DECLARE GLOBAL TEMPORARY TABLE? |
| 57 | db2-sec-audit | de-paraphrase | 1 | db2_sec_guide_115.pdf | IBM Db2 11.5: Database Security Guide | 105 ms | Wie aktiviere ich die Auditierung von Datenbankaktivitäten in Db2? |
| 58 | chunk-db2-explain-tables | table | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 135 ms | Which EXPLAIN tables does Db2 provide for access-plan analysis? |
| 59 | db2-cmd-reorg-table | en-natural | 7 | db2_commands_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 104 ms | How do I reorganize a table to reclaim space and rebuild its data? |
| 60 | db2-perf-db2pd | identifier | 1 | title ~ /.*(Performance Tuning\|Command Reference).*/ | IBM Db2 V11.5: Performance Tuning | 112 ms | How do I monitor Db2 with the db2pd tool? |
| 61 | db2-perf-db2look | de-paraphrase | 1 | title ~ /.*(Performance Tuning\|Command Reference).*/ | IBM Db2 V11.5: Command Reference | 107 ms | Wie extrahiere ich die DDL-Definitionen einer Datenbank mit db2look? |
| 62 | db2-routine-mon-get-activity | en-natural | 1 | db2_built-in_routines_and_views_115.pdf | IBM Db2 V11.5: Built-In Routines and Views | 174 ms | How do I list the activities that are currently running with MON_GET_ACTIVITY? |
| 63 | db2-sql-savepoint | en-natural | miss | db2_sql_reference_115.pdf | PostgreSQL: Documentation: 19: SAVEPOINT | 128 ms | How do I mark a point inside a transaction so that I can roll back to it later? |
| 64 | db2-ha-incremental | identifier | 1 | db2_data_recov_ha_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 84 ms | How do incremental backup and recovery work in Db2? |
| 65 | db2-cmd-backup | en-natural | 1 | db2_commands_115.pdf | IBM Db2 V11.5: Command Reference | 91 ms | How do I take an offline backup of a database? |
| 66 | db2-plsql-cursor | en-natural | 4 | db2_sql_procedural_lang_115.pdf | IBM Db2 V11.5: SQL Procedural Languages (PL/SQL) Support | 79 ms | How do I open an explicit PL/SQL cursor and fetch rows from it? |
| 67 | db2-sqlcode-911-zos | identifier | 1 | db2z_12_codesbook.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 90 ms | What does SQLCODE -911 mean in Db2 for z/OS? |
| 68 | db2-sqlcode-803 | identifier | 1 | title ~ /.*Codes.*/ | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 64 ms | What does SQLCODE -803 mean? |
| 69 | table-retrieval-16 | table | miss | db2z_12_codesbook.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 106 ms | Which table entry or value is listed for X'C5'? |
| 70 | docker-install-engine | en-natural | 1 | engine/install/ | Install Docker Engine \| Docker Docs | 57 ms | How do I install Docker Engine on a Linux server? |
| 71 | docker-swarm-services | en-natural | 4 | engine/swarm/how-swarm-mode-works/services/ | How nodes work \| Docker Docs | 66 ms | How do swarm services distribute replicas across nodes? |
| 72 | docker-install-ubuntu | en-natural | 1 | engine/install/ubuntu/ | Install Docker Engine on Ubuntu \| Docker Docs | 41 ms | Which commands install Docker Engine on Ubuntu? |
| 73 | docker-publish-ports | en-natural | 1 | engine/network/port-publishing/ | Port publishing and mapping \| Docker Docs | 61 ms | How do I publish a container port to the host? |
| 74 | docker-multi-stage | en-natural | 1 | build/building/multi-stage/ | Multi-stage builds \| Docker Docs | 61 ms | How do multi-stage builds keep the final image small? |
| 75 | docker-compose-profiles | en-natural | 1 | compose/how-tos/profiles/ | Using profiles with Compose \| Docker Docs | 71 ms | How do I start only specific services with Compose profiles? |
| 76 | docker-daemon-start | en-natural | 1 | engine/daemon/start/ | Start the daemon \| Docker Docs | 58 ms | How do I start the Docker daemon manually with debug logging? |
| 77 | docker-volumes | en-natural | 1 | engine/storage/volumes/ | Volumes \| Docker Docs | 47 ms | How do I create and mount a named volume? |
| 78 | docker-network-drivers | en-natural | 1 | engine/network/drivers/ | Network drivers \| Docker Docs | 78 ms | Which network drivers does Docker provide and when do I use overlay? |
| 79 | docker-build-checks | en-natural | miss | build/checks/ | Migrating build logic from Groovy to Kotlin | 140 ms | What are build checks and how do I run them? |
| 80 | docker-compose-model | en-natural | 10 | compose/intro/compose-application-model/ | Introduction to the New Mainframe: z/OS Basics | 61 ms | What does the Compose application model consist of? |
| 81 | docker-install-engine-de | de-paraphrase | 1 | engine/install/ | Install Docker Engine \| Docker Docs | 42 ms | Wie installiere ich Docker Engine auf einem Linux-Server? |
| 82 | docker-bind-mounts | en-natural | 1 | engine/storage/bind-mounts/ | Bind mounts \| Docker Docs | 50 ms | What is a bind mount and how does it differ from a volume? |
| 83 | docker-logging-driver-2 | en-natural | 3 | engine/logging/configure/ | Use a logging driver plugin \| Docker Docs | 53 ms | How do I configure the logging driver for the Docker daemon? |
| 84 | docker-compose-merge | en-natural | 1 | compose/how-tos/multiple-compose-files/merge/ | Merge Compose files \| Docker Docs | 55 ms | How do I merge multiple Compose files into one configuration? |
| 85 | gradle-configuration-cache | en-natural | 1 | current/userguide/configuration_cache.html | Configuration Cache | 60 ms | How do I enable the configuration cache? |
| 86 | gradle-kotlin-dsl | en-natural | 1 | current/userguide/kotlin_dsl.html | Gradle Kotlin DSL Primer | 60 ms | How do I write a build script with the Kotlin DSL? |
| 87 | gradle-build-cache | en-natural | 8 | current/userguide/build_cache.html | Incremental build | 46 ms | How does the build cache reuse task outputs? |
| 88 | gradle-publishing | en-natural | 8 | current/userguide/publishing_setup.html | Guide to Testing Development Versions of Plugins | 58 ms | How do I publish a library to a repository? |
| 89 | gradle-testing | en-natural | 1 | current/userguide/java_testing.html | Testing in Java & JVM projects | 55 ms | How do I run unit tests with Gradle? |
| 90 | gradle-repositories-public | en-natural | 3 | current/userguide/declaring_repositories.html | Repository Types | 66 ms | How do I declare a public repository for dependencies? |
| 91 | gradle-dependency-constraints | en-natural | 8 | current/userguide/dependency_constraints.html | How to Upgrade Transitive Dependencies in Gradle | 65 ms | How do I add a version constraint for a transitive dependency? |
| 92 | gradle-multi-project | en-natural | miss | current/userguide/multi_project_builds_intermediate.html | How to Convert a Single-Project Build into a Multi-Project Build in Gradle | 60 ms | How do I structure a build with multiple subprojects? |
| 93 | gradle-java-plugin-layout | en-natural | 2 | current/userguide/java_plugin.html | Maven Getting Started Guide | 67 ms | Where do the Java plugin sources and tests belong in the project layout? |
| 94 | gradle-wrapper | en-natural | 1 | current/userguide/gradle_wrapper.html | Gradle Wrapper | 55 ms | How do I use the Gradle Wrapper in a project? |
| 95 | gradle-dependencies | en-natural | 10 | current/userguide/declaring_dependencies.html | Maven Getting Started Guide | 46 ms | How do I declare dependencies for my project? |
| 96 | gradle-wrapper-de | de-paraphrase | 1 | current/userguide/gradle_wrapper.html | Gradle Wrapper | 36 ms | Wie funktioniert der Gradle Wrapper? |
| 97 | gradle-cli-execute-tasks-3 | en-natural | 1 | current/userguide/command_line_interface_basics.html | Command-Line Interface Basics | 60 ms | Which command-line options can I pass when executing a Gradle task? |
| 98 | gradle-daemon | en-natural | 1 | current/userguide/gradle_daemon.html | Gradle Daemon | 49 ms | What does the Gradle daemon do and how do I stop it? |
| 99 | gradle-toolchains | en-natural | 1 | current/userguide/toolchains.html | Toolchains for JVM projects | 59 ms | How do I configure Java toolchains for a project? |
| 100 | ha-state-trigger-targets | heading | miss | source/_triggers/state.markdown | Automation triggers | 45 ms | Which targets can a state trigger watch? |
| 101 | ha-mqtt-discovery | heading | 1 | source/_integrations/mqtt.markdown | mqtt | 44 ms | What does MQTT Discovery mean in Home Assistant? |
| 102 | ha-dashboard-entity-options | heading | 2 | source/_dashboards/entities.markdown | Map card | 58 ms | Which options can I set for an entity on a dashboard? |
| 103 | ha-automation-getting-started | en-natural | 1 | source/_docs/automation.markdown | Automating Home Assistant | 47 ms | How do I get started with automations in Home Assistant? |
| 104 | ha-mqtt-broker-setup | en-natural | 2 | source/_integrations/mqtt.markdown | mqtt | 51 ms | How do I set up an MQTT broker for Home Assistant? |
| 105 | ha-automation-conditions | en-natural | 2 | source/_docs/automation/condition.markdown | Automation conditions | 52 ms | How do automation conditions decide whether the actions run? |
| 106 | ha-tile-card | en-natural | 1 | source/_dashboards/tile.markdown | Tile card | 48 ms | Which options does the Tile card offer on a dashboard? |
| 107 | ha-automation-actions-2 | en-natural | miss | source/_docs/automation/action.markdown | Creating an automation blueprint | 55 ms | What are the parts of an action in an automation? |
| 108 | ha-faq-yaml | en-natural | 1 | source/_faq/do-i-need-yaml.markdown | Do I need to learn YAML to use Home Assistant? | 47 ms | Do I need to learn YAML to use Home Assistant? |
| 109 | ha-template-states-are-strings | en-natural | miss | source/_template_functions/states.markdown | Configuring Retry Logic | 44 ms | Why does a template state always return a string? |
| 110 | ha-mqtt-device-identifiers | identifier | 1 | source/_integrations/mqtt.markdown | mqtt | 52 ms | Which identifiers configure an MQTT device? |
| 111 | ha-automation-triggers | en-natural | 1 | source/_docs/automation/trigger.markdown | Automation triggers | 57 ms | What are automation triggers in Home Assistant? |
| 112 | ha-hue-configuration-options | heading | 1 | source/_integrations/hue.markdown | hue | 50 ms | Which configuration options does the Hue integration offer? |
| 113 | ha-automation-targets | en-natural | miss | source/_docs/automation/targets.markdown | Process conversation | 45 ms | Which types of targets can an automation act on? |
| 114 | ha-automation-parts | heading | 8 | source/_docs/automation/basics.markdown | How automations react to changes | 38 ms | What are the parts of an automation? |
| 115 | junit-timeouts | en-natural | miss | writing-tests/timeouts.html | Part 6: Writing a Functional Test | 58 ms | How do I fail a test that runs longer than a timeout? |
| 116 | junit-capture-output | en-natural | 8 | running-tests/capturing-standard-output-error.html | Test Event Reporting API | 57 ms | How do I capture standard output in a test? |
| 117 | junit-test-interfaces | en-natural | 1 | writing-tests/test-interfaces-and-default-methods.html | Test Interfaces and Default Methods | 61 ms | How do I write default test methods in a test interface? |
| 118 | junit-test-templates-4 | en-natural | miss | writing-tests/test-templates.html | Part 6: Writing a Functional Test | 57 ms | How do I define a test template that runs several times? |
| 119 | junit-parameterized | en-natural | miss | writing-tests/parameterized-classes-and-tests.html | Test same object: sameas | 54 ms | How do I run the same test with different arguments? |
| 120 | junit-constructor-injection | en-natural | miss | writing-tests/dependency-injection-for-constructors-and-methods.html | How to Exclude Transitive Dependencies in Gradle | 50 ms | How do I inject dependencies into a test constructor? |
| 121 | junit-execution-order | en-natural | 1 | writing-tests/test-execution-order.html | Test Execution Order | 56 ms | How do I control the order in which test methods run? |
| 122 | junit-nested | en-natural | 1 | writing-tests/nested-tests.html | Nested Tests | 51 ms | How do I group tests in nested classes? |
| 123 | junit-assertions-de | de-paraphrase | 1 | writing-tests/assertions.html | Assertions | 38 ms | Wie schreibe ich Assertions in JUnit? |
| 124 | junit-migration | en-natural | 1 | migrating-from-junit4.html | Migrating from JUnit 4 | 43 ms | How do I migrate a test suite from JUnit 4? |
| 125 | junit-extensions | en-natural | 8 | extensions/intercepting-invocations.html | Providing Invocation Contexts for Test Templates | 52 ms | How does an extension intercept a test invocation? |
| 126 | junit-repeated-tests | en-natural | 1 | writing-tests/repeated-tests.html | Repeated Tests | 77 ms | How do I run the same test several times with a repeated test? |
| 127 | junit-lifecycle | en-natural | miss | writing-tests/test-instance-lifecycle.html | IBM Db2 V11.5: SQL Reference | 78 ms | When are test instances created and destroyed? |
| 128 | junit-assertions | en-natural | 2 | writing-tests/assertions.html | Exception Handling | 100 ms | How do I write assertions for expected values and exceptions? |
| 129 | junit-parallel | en-natural | 3 | writing-tests/parallel-execution.html | PostgreSQL: Documentation: 19: 31.1. Running the Tests | 48 ms | How do I run tests in parallel? |
| 130 | k8s-statefulset-3 | en-natural | 3 | docs/concepts/workloads/controllers/statefulset/ | Deployments | 52 ms | When should I use a StatefulSet instead of a Deployment? |
| 131 | k8s-pods | en-natural | 6 | docs/concepts/workloads/pods/ | Pod Lifecycle | 39 ms | What is a Pod in Kubernetes? |
| 132 | k8s-cronjob-3 | en-natural | 1 | docs/concepts/workloads/controllers/cron-jobs/ | CronJob | 54 ms | How do I schedule a Job to run periodically with a CronJob? |
| 133 | k8s-secret | en-natural | 2 | docs/concepts/configuration/secret/ | Build secrets \| Docker Docs | 59 ms | How do I store passwords and tokens in a Secret? |
| 134 | k8s-resources | en-natural | 1 | docs/concepts/configuration/manage-resources-containers/ | Resource Management for Pods and Containers | 64 ms | How do I set CPU requests and memory limits for a container? |
| 135 | k8s-service-accounts | en-natural | 2 | docs/concepts/security/service-accounts/ | Service | 37 ms | What is a service account used for in Kubernetes? |
| 136 | k8s-service | en-natural | 1 | docs/concepts/services-networking/service/ | Service | 37 ms | How does a Service expose a set of Pods? |
| 137 | k8s-labels | en-natural | 1 | docs/concepts/overview/working-with-objects/labels/ | Labels and Selectors | 39 ms | How do labels and selectors group objects? |
| 138 | k8s-namespaces | en-natural | 1 | docs/concepts/overview/working-with-objects/namespaces/ | Namespaces | 42 ms | How do namespaces separate resources in a cluster? |
| 139 | k8s-probes | en-natural | 1 | docs/concepts/workloads/pods/probes/ | Liveness, Readiness, and Startup Probes | 51 ms | How do liveness and readiness probes check a container? |
| 140 | k8s-daemonset-6 | en-natural | 2 | docs/concepts/workloads/controllers/daemonset/ | Pod Quality of Service Classes | 39 ms | How does a DaemonSet run a Pod on every node? |
| 141 | k8s-hpa | en-natural | 1 | docs/concepts/workloads/autoscaling/horizontal-pod-autoscale/ | Horizontal Pod Autoscaling | 42 ms | How does the Horizontal Pod Autoscaler scale a Deployment? |
| 142 | k8s-ingress-4 | en-natural | 1 | docs/concepts/services-networking/ingress/ | Ingress | 52 ms | How does an Ingress route external traffic to Services? |
| 143 | k8s-volumes | en-natural | 1 | docs/concepts/storage/volumes/ | Volumes | 65 ms | Which volume types can a Pod use, such as emptyDir, hostPath and configMap? |
| 144 | k8s-configmap | en-natural | 3 | docs/concepts/configuration/configmap/ | Configuration | 44 ms | How do I pass configuration to a container with a ConfigMap? |
| 145 | maven-scopes | en-natural | 6 | guides/introduction/introduction-to-dependency-mechanism.html | The Test Report Aggregation Plugin | 50 ms | What does the test scope mean for a dependency? |
| 146 | maven-lifecycle | en-natural | 2 | guides/introduction/introduction-to-the-lifecycle.html | POM Reference | 38 ms | Which phases does the Maven build lifecycle have? |
| 147 | maven-toolchain-jdk | en-natural | 1 | guides/mini/guide-using-toolchains.html | Guide to Using Toolchains | 53 ms | How do I build with a specific JDK using toolchains? |
| 148 | maven-layout | en-natural | miss | guides/introduction/introduction-to-the-standard-directory-layout.html | Part 1: Initializing the Project | 43 ms | Where do sources and tests belong in the project directory? |
| 149 | maven-filtering-resources | en-natural | miss | guides/mini/guide-filtering-resources.html | Maven Getting Started Guide | 48 ms | How do I filter resource files and replace properties during the build? |
| 150 | maven-plugins | en-natural | 1 | guides/introduction/introduction-to-plugins.html | Introduction to Maven Plugin Development | 42 ms | What is a Maven plugin and how is a goal bound to a phase? |
| 151 | maven-mirror | en-natural | 3 | guides/mini/guide-mirror-settings.html | Introduction to Repositories | 55 ms | How do I configure a mirror for a repository in settings.xml? |
| 152 | maven-five-minutes | en-natural | 1 | guides/getting-started/maven-in-five-minutes.html | Maven in 5 Minutes | 54 ms | How do I build my first project in five minutes? |
| 153 | maven-pom | en-natural | 1 | pom.html | POM Reference | 44 ms | What is the POM and which elements does it contain? |
| 154 | maven-install | en-natural | 2 | install.html | Installation | 37 ms | How do I install Apache Maven? |
| 155 | maven-optional-dependency | en-natural | miss | guides/introduction/introduction-to-optional-and-excludes-dependencies.html | How to Exclude Transitive Dependencies in Gradle | 58 ms | How do I mark a dependency as optional so it is not transitive? |
| 156 | maven-profiles | en-natural | 1 | guides/introduction/introduction-to-profiles.html | Introduction to Build Profiles | 50 ms | How do I build different configurations with profiles? |
| 157 | maven-settings | en-natural | 1 | guides/mini/guide-configuring-maven.html | Configuring Maven | 43 ms | How do I configure Maven settings outside the project? |
| 158 | maven-lifecycle-de | de-paraphrase | 1 | guides/introduction/introduction-to-the-lifecycle.html | Introduction to the Build Lifecycle | 39 ms | Was sind die Phasen im Maven-Lifecycle? |
| 159 | maven-project-inheritance | en-natural | 1 | guides/introduction/introduction-to-the-pom.html | Introduction to the POM | 47 ms | How does project inheritance work in a Maven POM? |
| 160 | pg-sqlstate-23505 | identifier | miss | docs/current/errcodes-appendix.html | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 35 ms | What does SQLSTATE 23505 mean? |
| 161 | pg-mvcc | en-natural | 1 | docs/current/mvcc-intro.html | PostgreSQL: Documentation: 19: 13.1. Introduction | 46 ms | How does MVCC keep readers from blocking writers? |
| 162 | pg-sqlstate-40p01 | error | 3 | docs/current/errcodes-appendix.html | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 76 ms | Which error code reports a detected deadlock? |
| 163 | pg-autovacuum | en-natural | 2 | docs/current/runtime-config-vacuum.html | PostgreSQL: Documentation: 19: 24.1. Routine Vacuuming | 66 ms | How do I tune autovacuum thresholds for a busy table? |
| 164 | pg-log-statement | en-natural | miss | docs/current/runtime-config-logging.html | PostgreSQL: Documentation: 19: 24.3. Log File Maintenance | 63 ms | How do I log every SQL statement the server executes? |
| 165 | pg-stat-activity | en-natural | 1 | docs/current/monitoring-stats.html | PostgreSQL: Documentation: 19: 27.2. The Cumulative Statistics System | 65 ms | How can I list the queries that are currently running? |
| 166 | pg-pg-dump | en-natural | 3 | docs/current/app-pgdump.html | PostgreSQL: Documentation: 19: 14.4. Populating a Database | 61 ms | How do I back up a single database to a file? |
| 167 | pg-vacuum-full | en-natural | 2 | docs/current/sql-vacuum.html | PostgreSQL: Documentation: 19: 24.1. Routine Vacuuming | 66 ms | How do I reclaim disk space from dead rows after many deletes? |
| 168 | pg-add-column-default | en-natural | 1 | docs/current/sql-altertable.html | PostgreSQL: Documentation: 19: ALTER TABLE | 82 ms | How do I add a column with a default value without rewriting the whole table? |
| 169 | pg-explain-plan-de | de-paraphrase | 2 | docs/current/sql-explain.html | PostgreSQL: Documentation: 19: 14.1. Using EXPLAIN | 52 ms | Wie sehe ich den Ausführungsplan einer Abfrage? |
| 170 | pg-set-session | en-natural | 9 | docs/current/sql-set.html | PostgreSQL: Documentation: 19: SET SESSION AUTHORIZATION | 62 ms | How do I change a configuration parameter for the current session only? |
| 171 | pg-lock-exclusive-de | de-paraphrase | 1 | docs/current/sql-lock.html | PostgreSQL: Documentation: 19: LOCK | 52 ms | Wie sperre ich eine Tabelle exklusiv, damit andere Sitzungen nicht schreiben können? |
| 172 | pg-create-index-concurrently | en-natural | 1 | docs/current/sql-createindex.html | PostgreSQL: Documentation: 19: CREATE INDEX | 68 ms | How do I create an index without blocking writes on the table? |
| 173 | pg-isolation-serializable | en-natural | 1 | docs/current/transaction-iso.html | PostgreSQL: Documentation: 19: 13.2. Transaction Isolation | 47 ms | What is the difference between read committed and serializable isolation? |
| 174 | pg-relation-size | identifier | 2 | docs/current/functions-admin.html | PostgreSQL: Documentation: 19: 27.6. Monitoring Disk Usage | 101 ms | How do I find the total disk size of a table including its indexes? |
| 175 | sb-conditional-flow | en-natural | 1 | step/controlling-flow.adoc | Controlling Step Flow | 60 ms | How do I branch to a step based on exit status? |
| 176 | sb-execution-context | identifier | 1 | domain.adoc | The Domain Language of Batch | 992 ms | What is stored in the ExecutionContext? |
| 177 | sb-jdbc-repository | identifier | 1 | job/configuring-repository.adoc | Configuring a JobRepository | 131 ms | How do I configure a JDBC JobRepository? |
| 178 | de-free-jobstart | de-paraphrase | 3 | title ~ /Configuring a Job\|Running/ | The Domain Language of Batch | 43 ms | Wie starte ich einen Batch-Job? |
| 179 | de-free-step | de-paraphrase | 1 | title ~ /Configuring a Step/ | Configuring a Step | 37 ms | Wie definiere ich einen Step? |
| 180 | sb-flat-file-writer | identifier | 1 | readers-and-writers/flat-files/file-item-writer.adoc | FlatFileItemWriter | 128 ms | How do I write a flat file with FlatFileItemWriter? |
| 181 | sb-test-step | en-natural | 1 | testing.adoc | Unit Testing | 108 ms | How do I test an individual batch step? |
| 182 | sb-multithreaded-de | de-paraphrase | 1 | scalability.adoc | Scaling and Parallel Processing | 59 ms | Wie kann ich einen Step mit mehreren Threads ausführen? |
| 183 | de-free-rerun | de-paraphrase | 1 | title ~ /Configuring a Job\|JobRepository/ | Configuring a Job | 41 ms | Wie verhindere ich, dass ein Job erneut läuft? |
| 184 | sb-late-binding | identifier | 1 | step/late-binding.adoc | Late Binding of Job and Step Attributes | 123 ms | What is late binding with StepScope in Spring Batch? |
| 185 | sb-job-execution | en-natural | 5 | domain.adoc | The Domain Language of Batch | 115 ms | What is the difference between a JobExecution and a StepExecution? |
| 186 | sb-json-reader | identifier | 1 | readers-and-writers/json-reading-writing.adoc | JSON Item Readers And Writers | 126 ms | How do I read JSON records with JsonItemReader? |
| 187 | sb-skip | en-natural | 1 | step/chunk-oriented-processing/configuring-skip.adoc | Configuring Skip Logic | 109 ms | How do I skip failed items during a step? |
| 188 | sb-job-restartability-2 | en-natural | 1 | job/configuring-job.adoc | Configuring a Job | 109 ms | What does restartability mean for a Spring Batch job? |
| 189 | sb-flat-file-reader | identifier | 1 | readers-and-writers/flat-files/file-item-reader.adoc | FlatFileItemReader | 124 ms | How do I read a delimited flat file with FlatFileItemReader? |
| 190 | de-free-properties | de-paraphrase | miss | title ~ /Externalized Configuration/ | PostgreSQL: Documentation: 19: 19.1. Setting Parameters | 41 ms | Wie lese ich Konfigurationswerte aus einer Datei? |
| 191 | de-free-profiles | de-paraphrase | 1 | title ~ /Profiles/ | Profiles | 50 ms | Wie setze ich aktive Profile programmatisch? |
| 192 | de-free-datasource | de-paraphrase | 1 | title ~ /Data\|SQL Databases/ | SQL Databases | 44 ms | Wie konfiguriere ich eine Datenbankverbindung? |
| 193 | de-free-logging | de-paraphrase | 1 | title ~ /Logging/ | Logging | 42 ms | Wie aktiviere ich das Logging für ein Paket? |
| 194 | de-free-testing | de-paraphrase | miss | title ~ /Testing/ | PostgreSQL: Documentation: 19: 19.5. Write Ahead Log | 37 ms | Wie schreibe ich einen Integrationstest? |
| 195 | de-free-port | de-paraphrase | miss | title ~ /Web\|Servlet Web Applications/ | Port publishing and mapping \| Docker Docs | 44 ms | Wie ändere ich den Port des eingebetteten Servers? |
| 196 | ts-narrowing-de | de-paraphrase | 1 | packages/documentation/copy/en/handbook-v2/Narrowing.md | Narrowing | 40 ms | Wie funktioniert Type Narrowing bei Union-Typen? |
| 197 | ts-migration | en-natural | 1 | packages/documentation/copy/en/get-started/TS for JS Programmers.md | TypeScript for JavaScript Programmers | 39 ms | How do I migrate a JavaScript project to TypeScript? |
| 198 | ts-errors | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Understanding Errors.md | Understanding Errors | 41 ms | How do I read a TypeScript compiler error message? |
| 199 | ts-conditional-infer | en-natural | 2 | packages/documentation/copy/en/handbook-v2/Type Manipulation/Conditional Types.md | Type Inference | 42 ms | How do I infer a type inside a conditional type? |
| 200 | ts-keyof-operator | en-natural | 2 | packages/documentation/copy/en/handbook-v2/Type Manipulation/Keyof Type Operator.md | The Basics | 36 ms | What does the keyof type operator do? |
| 201 | ts-jsx | en-natural | 1 | packages/documentation/copy/en/reference/JSX.md | JSX | 41 ms | How do I use JSX with TypeScript? |
| 202 | ts-modules | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Modules.md | Modules | 40 ms | How do I export and import values between modules? |
| 203 | ts-object-types | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Object Types.md | Object Types | 50 ms | How do I describe the shape of an object with a type or interface? |
| 204 | ts-type-inference | en-natural | 1 | packages/documentation/copy/en/reference/Type Inference.md | Type Inference | 38 ms | How does TypeScript infer the type of a variable? |
| 205 | ts-narrowing | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Narrowing.md | Narrowing | 37 ms | How does narrowing work for union types? |
| 206 | ts-enums | en-natural | miss | packages/documentation/copy/en/reference/Enums.md | clean-code | 46 ms | What are enums and when should I use them? |
| 207 | ts-utility-types | identifier | 5 | packages/documentation/copy/en/reference/Utility Types.md | PostgreSQL: Documentation: 19: CREATE TRANSFORM | 52 ms | How do Partial, Pick and Omit transform a type? |
| 208 | ts-declarations | en-natural | 1 | packages/documentation/copy/en/handbook-v2/Type Declarations.md | Type Declarations | 42 ms | How do I add type declarations for a JavaScript library? |
| 209 | ts-decorators | en-natural | 1 | packages/documentation/copy/en/reference/Decorators.md | Decorators | 44 ms | How do decorators work on classes and methods? |
| 210 | ts-overloads | en-natural | 1 | packages/documentation/copy/en/handbook-v2/More on Functions.md | More on Functions | 36 ms | How do I declare function overloads? |
| 211 | unscoped-sb-commit-interval | identifier | 1 | step/chunk-oriented-processing/commit-interval.adoc | The Commit Interval | 126 ms | How does the commit interval control chunk processing? |
| 212 | unscoped-de-log-rotation | de-paraphrase | 1 | features/logging.adoc | Logging | 44 ms | Wie konfiguriere ich die Rotation von Logdateien mit Logback? |
| 213 | unscoped-chunk-cobol-initialize | syntax | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 43 ms | What is the syntax of the COBOL INITIALIZE statement? |
| 214 | unscoped-sb-jdbc-repository | identifier | 1 | job/configuring-repository.adoc | Configuring a JobRepository | 6 ms | How do I configure a JDBC JobRepository? |
| 215 | unscoped-db2-sqlcode-803 | identifier | 1 | title ~ /.*Codes.*/ | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 36 ms | What does SQLCODE -803 mean? |
| 216 | unscoped-de-placeholders | de-paraphrase | 1 | features/external-config.adoc | Externalized Configuration | 50 ms | Wie funktionieren Platzhalter wie ${...} in Konfigurationswerten? |
| 217 | unscoped-db2-lock-table | en-natural | miss | title ~ /.*SQL Reference.*/ | PostgreSQL: Documentation: 19: LOCK | 103 ms | How do I lock a table explicitly? |
| 218 | unscoped-sb-chunk-model-de | de-paraphrase | 1 | step/chunk-oriented-processing.adoc | Chunk-oriented Processing | 63 ms | Wie funktioniert die chunk-orientierte Verarbeitung in Spring Batch? |
| 219 | unscoped-cics-commarea | identifier | 1 | title ~ /.*Developing CICS Applications.*/ | CICS TS for z/OS: Developing CICS Applications | 28 ms | How do I pass data with DFHCOMMAREA? |
| 220 | cross-mq-cics-cobol | en-natural | 1 | title ~ /.*(CICS\|COBOL\|MQ).*/ | Introduction to CICS Transaction Server and the Ecosystem | 134 ms | How do I use MQ from CICS and COBOL? |
| 221 | unscoped-lazy-init | identifier | 2 | features/spring-application.adoc | Database Initialization | 50 ms | What does spring.main.lazy-initialization do? |
| 222 | cross-db2-platforms | en-natural | 8 | title ~ /.*Db2.*/ | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 220 ms | How does Db2 for z/OS differ from Db2 LUW for locking? |
| 223 | unscoped-sb-chunk-model | en-natural | 1 | step/chunk-oriented-processing.adoc | Chunk-oriented Processing | 167 ms | How does chunk-oriented processing work in Spring Batch? |
| 224 | cross-spring-batch-db2 | en-natural | 4 | title ~ /.*(Spring Batch\|Db2).*/ | Spring Batch | 62 ms | How does Spring Batch write to a Db2 table? |
| 225 | cross-zos-cobol-jcl | en-natural | 4 | title ~ /.*(z/OS\|COBOL).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 193 ms | How do I configure a z/OS JCL job that runs a COBOL program? |
| 226 | table-retrieval-22 | table | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 70 ms | Which table entry or value is listed for RESTFS? |
| 227 | zos-load-library | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 150 ms | What is a load library and what does it contain? |
| 228 | zos-vtoc | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 136 ms | What is a volume table of contents? |
| 229 | de-free-catalog | de-paraphrase | 2 | title ~ /z/OS Basics/ | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 65 ms | Wie katalogisiere ich ein Dataset? |
| 230 | de-free-sdsf | de-paraphrase | 1 | title ~ /z/OS Basics/ | Introduction to the New Mainframe: z/OS Basics | 97 ms | Wie prüfe ich den Status eines Jobs mit SDSF? |
| 231 | chunk-zos-acl | code | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 119 ms | How do I create an access ACL for a file in z/OS UNIX? |
| 232 | zos-object-deck | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 98 ms | What is an object deck and where does it come from? |
| 233 | zos-uss-access-acl | identifier | 2 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 22 ms | How do I create an access ACL for a file in z/OS UNIX? |
| 234 | zos-hardlink-de | de-paraphrase | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 101 ms | Was ist ein Hard Link im z/OS UNIX-Dateisystem? |
| 235 | zos-dataset-encryption | en-natural | 3 | zos_abcs_vol1.pdf | ABCs of z/OS System Programming Volume 1 | 89 ms | How does z/OS data set encryption protect data at rest? |
| 236 | table-retrieval-24 | table | 1 | zos_program_management_advanced.pdf | z/OS: z/OS MVS Program Management: Advanced Facilities | 66 ms | Which table entry or value is listed for SC31-8134? |
| 237 | table-retrieval-21 | table | 1 | zos_abcs_vol1.pdf | ABCs of z/OS System Programming Volume 1 | 64 ms | Which table entry or value is listed for AES Master Key? |
| 238 | zos-linkage-editor | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 114 ms | How is the linkage editor used to produce an executable program? |
| 239 | de-free-disp | de-paraphrase | 1 | title ~ /z/OS Basics/ | Introduction to the New Mainframe: z/OS Basics | 65 ms | Was bedeutet der Parameter DISP in einem DD-Statement? |
| 240 | zos-binder-exit-registers | en-natural | 1 | zos_program_management_advanced.pdf | z/OS: z/OS MVS Program Management: Advanced Facilities | 173 ms | Which registers are passed to a binder user exit routine at entry? |

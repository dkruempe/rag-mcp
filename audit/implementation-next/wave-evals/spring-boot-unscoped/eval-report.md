# KB retrieval evaluation

- Generated: 2026-12-17T05:07:57.330166468Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: ignored (product=null, MCP default path)
- Questions: 33 (valid 33, invalid 0)
- Split: off (seed 42), selected 33/33
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Content SHA-256: a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a
- Schema: v12, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@1 | 0.545 |
| Recall@5 | 0.879 |
| Recall@10 | 0.879 |
| MRR@10 | 0.679 |
| Recall@1 (strict substring) | 0.545 |
| Recall@5 (strict substring) | 0.879 |
| Recall@10 (strict substring) | 0.879 |
| MRR@10 (strict substring) | 0.679 |
| p50 latency | 79 ms |
| p95 latency | 144 ms |
| warmup (excluded) | 5747 ms |
| Citation resolvable | 100.0% (29/29) |
| Expected terms found | 87.0% (20/23) |
| TableSectionTerm@10 | 0.0% (0/7) |
| TableSection@10 | 0.0% (0/7) |
| TableDocTerm@10 | 0.0% (0/7) |

## Scope provenance

| Metric | Value |
|---|---|
| Labelled questions (gold product present, valid) | 33 |
| Automatic scope false positives | 1/33 (3.0%) |
| Gold-null questions (excluded from FP denominator) | 0 |
| Gold-null with an automatic effective product | 0 |
| Explicitly scoped questions | 0 |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 10 | 0.900 | 0.750 |
| en-natural | 13 | 0.846 | 0.603 |
| de-paraphrase | 10 | 0.900 | 0.708 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | config-import | identifier | 1 | features/external-config.adoc | Externalized Configuration | 22 ms | How do I load an extra configuration file with spring.config.import? |
| 2 | profiles-active | identifier | 1 | features/profiles.adoc | Profiles | 116 ms | Which property activates a profile (spring.profiles.active)? |
| 3 | lazy-init | identifier | 2 | features/spring-application.adoc | Database Initialization | 79 ms | What does spring.main.lazy-initialization do? |
| 4 | logging-group | identifier | 1 | features/logging.adoc | Logging | 97 ms | How do I define a logging.group for several packages? |
| 5 | cache-caffeine | identifier | 2 | io/caching.adoc | Caching | 120 ms | How do I use Caffeine as the cache provider? |
| 6 | batch-startup | identifier | miss | io/spring-batch.adoc | Spring Batch Integration | 1199 ms | How do I stop Spring Batch jobs from running at application startup? |
| 7 | testcontainers-service-connection | identifier | 1 | testing/testcontainers.adoc | Testcontainers | 58 ms | What does @ServiceConnection do for Testcontainers? |
| 8 | actuator-exposure | identifier | 2 | actuator/endpoints.adoc | Endpoints | 105 ms | Which property controls management.endpoints.web.exposure.include? |
| 9 | http-interface | identifier | 1 | io/rest-client.adoc | Calling REST Services | 72 ms | How do I declare an HTTP client with @HttpExchange? |
| 10 | kafka-template | identifier | 1 | messaging/kafka.adoc | Apache Kafka Support | 97 ms | How do I send a Kafka message with KafkaTemplate? |
| 11 | config-tree | en-natural | miss | features/external-config.adoc | PostgreSQL: Documentation: 19: 39.1. The Query Tree | 144 ms | How can I read configuration values from a directory tree? |
| 12 | profile-specific-files | en-natural | 3 | features/profiles.adoc | Introduction to Build Profiles | 104 ms | How do profile-specific application files work? |
| 13 | logging-to-file | en-natural | miss | features/logging.adoc | Logs on Home Assistant OS | 94 ms | How do I write logs to a file instead of only the console? |
| 14 | structured-logging | en-natural | 1 | features/logging.adoc | Logging | 116 ms | How do I enable JSON structured logging in the Elastic Common Schema format? |
| 15 | custom-banner | en-natural | 1 | features/spring-application.adoc | SpringApplication | 56 ms | How do I replace the Spring Boot startup banner with my own? |
| 16 | application-arguments | en-natural | 3 | features/spring-application.adoc | Testing Spring Boot Applications | 74 ms | How do I access the command-line arguments in a Spring Boot application? |
| 17 | jdbc-client | en-natural | 1 | data/sql.adoc | SQL Databases | 103 ms | How do I query a database with JdbcClient? |
| 18 | jta-transactions | en-natural | 1 | io/jta.adoc | Distributed Transactions With JTA | 102 ms | How do I use distributed transactions with JTA? |
| 19 | testcontainers-junit | en-natural | 1 | testing/testcontainers.adoc | Testcontainers | 89 ms | How do I manage the Testcontainers lifecycle with the JUnit extension? |
| 20 | metrics-registry | en-natural | 3 | actuator/metrics.adoc | Runtime metrics \| Docker Docs | 78 ms | How do I disable one metrics registry while keeping the others? |
| 21 | spring-nl-application-properties | en-natural | 1 | features/external-config.adoc | Externalized Configuration | 67 ms | How do I configure application.properties in Spring Boot? |
| 22 | spring-nl-server-port | en-natural | 2 | features/external-config.adoc | Spring Boot Application | 62 ms | How do I change the HTTP port of a Spring Boot application? |
| 23 | spring-nl-profiles | en-natural | 3 | features/profiles.adoc | CICS TS for z/OS: Developing CICS Applications | 68 ms | How do I activate a Spring profile? |
| 24 | de-placeholders | de-paraphrase | 1 | features/external-config.adoc | Externalized Configuration | 80 ms | Wie funktionieren Platzhalter wie ${...} in Konfigurationswerten? |
| 25 | de-programmatic-profiles | de-paraphrase | 1 | features/profiles.adoc | Profiles | 90 ms | Wie setze ich aktive Profile programmatisch? |
| 26 | de-log-rotation | de-paraphrase | 1 | features/logging.adoc | Logging | 67 ms | Wie konfiguriere ich die Rotation von Logdateien mit Logback? |
| 27 | de-aop-proxies | de-paraphrase | 1 | features/aop.adoc | Aspect-Oriented Programming | 79 ms | Wie lege ich fest, ob Spring AOP JDK- oder CGLIB-Proxies verwendet? |
| 28 | de-method-validation | de-paraphrase | 1 | io/validation.adoc | Validation | 72 ms | Wie aktiviere ich die Validierung von Methodenparametern mit Bean Validation? |
| 29 | de-websockets | de-paraphrase | 3 | messaging/websockets.adoc | Spring for GraphQL | 64 ms | Wie aktiviert Spring Boot WebSocket-Unterstützung für Tomcat? |
| 30 | de-graceful-shutdown | de-paraphrase | 1 | web/graceful-shutdown.adoc | Graceful Shutdown | 63 ms | Wie aktiviere ich das kontrollierte Herunterfahren des Servers? |
| 31 | de-ssl-keystore | de-paraphrase | 2 | features/ssl.adoc | Embedded Web Servers | 62 ms | Wie konfiguriere ich HTTPS mit einem Java-KeyStore? |
| 32 | de-devtools-restart | de-paraphrase | 4 | using/devtools.adoc | Spring Boot Application | 51 ms | Wie funktioniert der automatische Neustart mit Spring Boot DevTools? |
| 33 | de-scheduling-pool | de-paraphrase | miss | features/task-execution-and-scheduling.adoc | CICS TS for z/OS: Resource Reference | 68 ms | Wie passe ich den Thread-Pool für geplante Aufgaben an? |

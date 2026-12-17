# KB retrieval evaluation

- Generated: 2026-12-16T18:52:42.216018900Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-docker.yaml`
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
| MRR@10 | 0.727 |
| Recall@10 (strict substring) | 0.950 |
| MRR@10 (strict substring) | 0.727 |
| p50 latency | 84 ms |
| p95 latency | 129 ms |
| warmup (excluded) | 5745 ms |
| Citation resolvable | 100.0% (19/19) |
| Expected terms found | 63.2% (12/19) |
| TableSectionTerm@10 | 0.0% (0/1) |
| TableSection@10 | 0.0% (0/1) |
| TableDocTerm@10 | 0.0% (0/1) |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| en-natural | 19 | 0.947 | 0.713 |
| de-paraphrase | 1 | 1.000 | 1.000 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | docker-install-engine | en-natural | 1 | engine/install/ | Install Docker Engine \| Docker Docs | 21 ms | How do I install Docker Engine on a Linux server? |
| 2 | docker-install-ubuntu | en-natural | 1 | engine/install/ubuntu/ | Install Docker Engine on Ubuntu \| Docker Docs | 81 ms | Which commands install Docker Engine on Ubuntu? |
| 3 | docker-network-drivers | en-natural | 1 | engine/network/drivers/ | Network drivers \| Docker Docs | 129 ms | Which network drivers does Docker provide and when do I use overlay? |
| 4 | docker-publish-ports | en-natural | 2 | engine/network/port-publishing/ | Legacy container links \| Docker Docs | 142 ms | How do I publish a container port to the host? |
| 5 | docker-volumes | en-natural | 4 | engine/storage/volumes/ | Docker volume plugins \| Docker Docs | 123 ms | How do I create and mount a named volume? |
| 6 | docker-bind-mounts | en-natural | 1 | engine/storage/bind-mounts/ | Bind mounts \| Docker Docs | 118 ms | What is a bind mount and how does it differ from a volume? |
| 7 | docker-storage-driver | en-natural | 1 | engine/storage/drivers/select-storage-driver/ | Select a storage driver \| Docker Docs | 96 ms | How do I choose the storage driver for the Docker daemon? |
| 8 | docker-rootless | en-natural | 1 | engine/security/rootless/ | Rootless mode \| Docker Docs | 98 ms | How do I run the Docker daemon as a non-root user? |
| 9 | docker-swarm-services | en-natural | 4 | engine/swarm/how-swarm-mode-works/services/ | How nodes work \| Docker Docs | 84 ms | How do swarm services distribute replicas across nodes? |
| 10 | docker-daemon-start | en-natural | 1 | engine/daemon/start/ | Start the daemon \| Docker Docs | 100 ms | How do I start the Docker daemon manually with debug logging? |
| 11 | docker-compose-model | en-natural | 10 | compose/intro/compose-application-model/ | Introduction to the New Mainframe: z/OS Basics | 69 ms | What does the Compose application model consist of? |
| 12 | docker-compose-env | en-natural | 1 | compose/how-tos/environment-variables/set-environment-variables/ | Set environment variables within your container's environment \| Docker Docs | 83 ms | How do I pass environment variables to a Compose service? |
| 13 | docker-compose-merge | en-natural | 1 | compose/how-tos/multiple-compose-files/merge/ | Merge Compose files \| Docker Docs | 91 ms | How do I merge multiple Compose files into one configuration? |
| 14 | docker-multi-stage | en-natural | 1 | build/building/multi-stage/ | Multi-stage builds \| Docker Docs | 89 ms | How do multi-stage builds keep the final image small? |
| 15 | docker-dockerfile | en-natural | 1 | build/concepts/dockerfile/ | Dockerfile overview \| Docker Docs | 67 ms | Which instructions can a Dockerfile contain? |
| 16 | docker-build-checks | en-natural | miss | build/checks/ | Migrating build logic from Groovy to Kotlin | 73 ms | What are build checks and how do I run them? |
| 17 | docker-install-engine-de | de-paraphrase | 1 | engine/install/ | Install Docker Engine \| Docker Docs | 55 ms | Wie installiere ich Docker Engine auf einem Linux-Server? |
| 18 | docker-resource-constraints-2 | en-natural | 9 | engine/containers/resource_constraints/ | Limit Ranges | 84 ms | How do I limit the CPU and memory a container can use? |
| 19 | docker-logging-driver-2 | en-natural | 3 | engine/logging/configure/ | Use a logging driver plugin \| Docker Docs | 59 ms | How do I configure the logging driver for the Docker daemon? |
| 20 | docker-compose-profiles | en-natural | 1 | compose/how-tos/profiles/ | Using profiles with Compose \| Docker Docs | 80 ms | How do I start only specific services with Compose profiles? |

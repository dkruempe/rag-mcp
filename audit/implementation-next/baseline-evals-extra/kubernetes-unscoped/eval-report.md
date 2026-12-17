# KB retrieval evaluation

- Generated: 2026-12-16T18:52:57.074771856Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-kubernetes.yaml`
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
| Recall@10 | 1.000 |
| MRR@10 | 0.772 |
| Recall@10 (strict substring) | 1.000 |
| MRR@10 (strict substring) | 0.772 |
| p50 latency | 103 ms |
| p95 latency | 153 ms |
| warmup (excluded) | 5780 ms |
| Citation resolvable | 100.0% (20/20) |
| Expected terms found | 100.0% (20/20) |
| TableSectionTerm@10 | 0.0% (0/3) |
| TableSection@10 | 0.0% (0/3) |
| TableDocTerm@10 | 0.0% (0/3) |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| en-natural | 19 | 1.000 | 0.760 |
| de-paraphrase | 1 | 1.000 | 1.000 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | k8s-pods | en-natural | 6 | docs/concepts/workloads/pods/ | Pod Lifecycle | 44 ms | What is a Pod in Kubernetes? |
| 2 | k8s-pods-de | de-paraphrase | 1 | docs/concepts/workloads/pods/ | Pods | 92 ms | Was ist ein Pod in Kubernetes? |
| 3 | k8s-deployment | en-natural | 1 | docs/concepts/workloads/controllers/deployment/ | Deployments | 202 ms | How do I roll out a new version with a Deployment? |
| 4 | k8s-service | en-natural | 1 | docs/concepts/services-networking/service/ | Service | 123 ms | How does a Service expose a set of Pods? |
| 5 | k8s-configmap | en-natural | 3 | docs/concepts/configuration/configmap/ | Configuration | 153 ms | How do I pass configuration to a container with a ConfigMap? |
| 6 | k8s-secret | en-natural | 2 | docs/concepts/configuration/secret/ | Build secrets \| Docker Docs | 148 ms | How do I store passwords and tokens in a Secret? |
| 7 | k8s-resources | en-natural | 1 | docs/concepts/configuration/manage-resources-containers/ | Resource Management for Pods and Containers | 138 ms | How do I set CPU requests and memory limits for a container? |
| 8 | k8s-namespaces | en-natural | 1 | docs/concepts/overview/working-with-objects/namespaces/ | Namespaces | 126 ms | How do namespaces separate resources in a cluster? |
| 9 | k8s-labels | en-natural | 1 | docs/concepts/overview/working-with-objects/labels/ | Labels and Selectors | 141 ms | How do labels and selectors group objects? |
| 10 | k8s-probes | en-natural | 1 | docs/concepts/workloads/pods/probes/ | Liveness, Readiness, and Startup Probes | 97 ms | How do liveness and readiness probes check a container? |
| 11 | k8s-pv | en-natural | 1 | docs/concepts/storage/persistent-volumes/ | Persistent Volumes | 95 ms | What is a PersistentVolume and how is it claimed? |
| 12 | k8s-hpa | en-natural | 1 | docs/concepts/workloads/autoscaling/horizontal-pod-autoscale/ | Horizontal Pod Autoscaling | 96 ms | How does the Horizontal Pod Autoscaler scale a Deployment? |
| 13 | k8s-scheduling | en-natural | 1 | docs/concepts/scheduling-eviction/assign-pod-node/ | Assigning Pods to Nodes | 97 ms | How do I pin a Pod to a specific node with nodeSelector? |
| 14 | k8s-statefulset-3 | en-natural | 3 | docs/concepts/workloads/controllers/statefulset/ | Deployments | 118 ms | When should I use a StatefulSet instead of a Deployment? |
| 15 | k8s-daemonset-6 | en-natural | 2 | docs/concepts/workloads/controllers/daemonset/ | Pod Quality of Service Classes | 103 ms | How does a DaemonSet run a Pod on every node? |
| 16 | k8s-job-2 | en-natural | 10 | docs/concepts/workloads/controllers/job/ | Running a Job | 140 ms | How do I run a task to completion with a Job? |
| 17 | k8s-cronjob-3 | en-natural | 1 | docs/concepts/workloads/controllers/cron-jobs/ | CronJob | 103 ms | How do I schedule a Job to run periodically with a CronJob? |
| 18 | k8s-ingress-4 | en-natural | 1 | docs/concepts/services-networking/ingress/ | Ingress | 79 ms | How does an Ingress route external traffic to Services? |
| 19 | k8s-volumes | en-natural | 1 | docs/concepts/storage/volumes/ | Volumes | 84 ms | Which volume types can a Pod use, such as emptyDir, hostPath and configMap? |
| 20 | k8s-service-accounts | en-natural | 2 | docs/concepts/security/service-accounts/ | Service | 53 ms | What is a service account used for in Kubernetes? |

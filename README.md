# Incident Observatory

[![CI](https://github.com/himanshi-28/incident-observatory/actions/workflows/ci.yml/badge.svg)](https://github.com/himanshi-28/incident-observatory/actions/workflows/ci.yml)

A Java backend portfolio project that turns a Prometheus alert into an investigation with evidence you can check. Run the complete stack on local Kubernetes. Share a read-only Render preview of the reports captured from the demo.

Alert ingestion persists episodes and queues their first investigation. The worker validates report citations against the evidence sent to the analysis provider before saving a report.

## Architecture

```mermaid
flowchart LR
    Request --> Order
    Order --> Payment
    Order -->|OTLP| Collector
    Payment -->|OTLP| Collector
    Collector -->|logs| Loki
    Prometheus -->|scrape| Collector
    Prometheus -->|scrape| Kubelet
    Prometheus -->|scrape| KubeStateMetrics
    Prometheus -->|alert| Alertmanager
    Alertmanager -->|webhook| Investigator
    Investigator -->|query| Prometheus
    Investigator -->|query| Loki
    Investigator -->|pod and events| Kubernetes
    Investigator -->|incidents and jobs| PostgreSQL
    Investigator -->|bounded evidence| GeminiOrMock
    Grafana --> Prometheus
    Grafana --> Loki
    Investigator -. reviewed export .-> RenderPreview
```

The Java 21 Spring Boot services handle requests and investigation. OpenTelemetry collects signals. Prometheus evaluates thresholds, Loki stores searchable logs, and Grafana visualizes both. PostgreSQL keeps episodes, reports and pending investigation jobs together so acknowledging an alert does not depend on a Gemini request.

1. Order calls Payment with a bounded timeout. Both send application telemetry with service and request context.
2. Prometheus evaluates fixed rules every five seconds. Alertmanager sends firing and resolved notifications to the same webhook.
3. The investigator uses the fingerprint and start time to identify an episode. It persists the incident and queues the first report together.
4. A worker leases the job, queries telemetry for the configured time window, redacts and deduplicates it, and requests a report. The API displays the incident and investigation states independently.

`order-service` and `payment-service` generate traffic and failures. `investigator` owns the database, webhook, worker and Render profile. `deploy` contains local manifests, telemetry settings and rule tests. `scripts` contains startup, demo and export commands.

## Run locally

Prerequisites: Java 21, Docker Desktop, Minikube, kubectl, Python 3, and enough Docker memory for the 6 GiB Minikube profile. Maven comes through the wrapper. Images build for the host architecture.

```sh
./mvnw verify
./scripts/start-local.sh
```

The startup script builds images, loads them into the dedicated `incident-observatory` Minikube profile, generates local credentials on first run and applies the Kubernetes manifests in the `observatory` namespace. Run each port forward in its own terminal:

```sh
kubectl --context incident-observatory -n observatory port-forward svc/order-service 8080:8080
kubectl --context incident-observatory -n observatory port-forward svc/payment-service 8082:8082
kubectl --context incident-observatory -n observatory port-forward svc/investigator 8083:8083
kubectl --context incident-observatory -n observatory port-forward svc/grafana 3000:3000
kubectl --context incident-observatory -n observatory port-forward svc/prometheus 9090:9090
kubectl --context incident-observatory -n observatory port-forward svc/alertmanager 9093:9093
```

Grafana is at `http://localhost:3000` and its username is `admin`. Read the generated password in your own terminal:

```sh
kubectl --context incident-observatory -n observatory get secret observatory-secrets -o jsonpath='{.data.grafana-password}' | base64 -d
```

The default analysis provider is `mock`. For Gemini, add the optional `gemini-key` to the local `observatory-secrets` Secret and set `AI_PROVIDER=gemini` on the investigator Deployment. Keep the key in the Secret. The investigator accepts `GEMINI_MODEL` (default `gemini-3.1-flash-lite`), `EVIDENCE_LOOKBACK` (default `PT5M`) and `EVIDENCE_LOOKAHEAD` (default `PT2M`). `PROMETHEUS_URL`, `LOKI_URL`, `DATABASE_URL`, `DATABASE_USER` and `DATABASE_PASSWORD` are wired in the manifests.

## Demo scripts

Run `./scripts/demo.sh warmup 30` before the first HTTP demo. Wait for the Collector to export the first samples. For HTTP demos, stop the scenario to reset it. Allow the two-minute evaluation window to clear before the next scenario.

| Trigger | Detection and expected evidence | Reset |
| --- | --- | --- |
| `payment-500 90` | Payment 5xx ratio exceeds 10%. Look for Payment error logs and the ratio peak. | Traffic stops automatically or press Ctrl-C. |
| `payment-delay 100` | Payment p95 exceeds 750 ms. Look for delay warnings and histogram evidence. | Traffic stops automatically or press Ctrl-C. |
| `order-downstream 90` | Order's 502 responses fire its 5xx alert. Compare Order and Payment logs with the same request ID. | Traffic stops automatically or press Ctrl-C. |
| `oom` | Memory working set approaches its limit, then the isolated container may restart with `OOMKilled`. Compare the memory ratio, last termination and events. | `reset-oom` |
| `crash` | `FrequentRestarts` fires after two restarts in five minutes. Look for `CrashLoopBackOff` or a BackOff event. | `reset-crash` |

Pass these commands to `./scripts/demo.sh`. Kubernetes crash backoff means the second restart may take about a minute. Before starting the crash fixture, check that the `kube-state-metrics` scrape target is **UP** in Prometheus. The restart rule uses a change in the counter, so it needs a baseline sample before the restarts. The alert jitter depends on scrape and webhook intervals. Use the default demo namespace and services. Edit `deploy/k8s/config/rules.yml` to tune thresholds. The 5xx and p95 thresholds each require at least 20 app requests in two minutes. CPU uses 80% of the limit for two minutes, and memory uses 85% for one minute.

Watch the alert in Alertmanager at `http://localhost:9093`. After a reset, confirm that the alert clears there and on the Prometheus Alerts page at `http://localhost:9090/alerts`. For the crash demo, look for `FrequentRestarts` with `service_name="demo-crash"`. For the Payment 500 demo, look for `HighHttp5xx` with `service_name="payment-service"`.

For the two portfolio demos, use the incident API to find the `HighHttp5xx` episode for `payment-service` and the `FrequentRestarts` episode for `demo-crash`. Check each report's evidence against Grafana or pod events before resetting the scenario. Wait for each episode to become `RESOLVED` before exporting.

## Investigator API

| Method and route | Result |
| --- | --- |
| `POST /api/v1/webhooks/alerts` | Accept and persist an Alertmanager batch. Returns 202 for accepted events. |
| `GET /api/v1/incidents?status=OPEN&severity=CRITICAL&page=0&size=20` | Newest-first incident history. Filters are optional. |
| `GET /api/v1/incidents/{id}` | One incident, including the firing and resolution timestamps. |
| `GET /api/v1/incidents/{id}/investigations` | Paginated history of investigation attempts. |
| `POST /api/v1/incidents/{id}/investigate` | Queue an attempt or reuse the active one. |
| `GET /api/v1/incidents/summary` | Counts by incident status and severity. |

An investigation can be queued, processing, completed, insufficient, or failed. For example, a completed Payment report can cite the timestamped Payment error as evidence and suggest checking the corresponding request and downstream dependency before retrying. The report's probable cause is a hypothesis.

## Read-only Render preview

After the Payment 500 and crash demos both have resolved episodes with completed reports, export them:

```sh
./scripts/export-preview.py PAYMENT_INCIDENT_UUID RESTART_INCIDENT_UUID
```

Review `.local/incidents-review.json`, then copy approved content to `investigator/src/main/resources/portfolio/incidents.json`. The script publishes selected fields only. The page draws from that file and labels the provider and capture date.

Connect the GitHub repository to a free Render Docker web service. Use the root `Dockerfile`, set `SPRING_PROFILES_ACTIVE=portfolio`, use `/actuator/health` as the health check, and turn off auto-deploy. `render.yaml` contains these settings. Deploy only the approved revision. Verify `/` and `/incidents.json` after an idle cold start. The hosted profile has no writable routes for the investigator or demo controls.

## What production would add

This project keeps the core and leaves out the surrounding platform. A production deployment would add:

- **Live reads.** The UI would read the PostgreSQL-backed API with filters, not an exported snapshot.
- **Real alert sources.** The investigator would receive from the organisation's Alertmanager or an on-call tool, and post each report into the alert, a chat thread or a ticket.
- **Authentication and audit.** SSO, role-based access and a record of who viewed which report.
- **Stronger data handling.** Broader secret and PII scrubbing, retention limits and a provider agreement that fits the data, because logs leak secrets.
- **Provider guardrails.** Budget caps, rate limits and an evidence-only fallback when the model is unavailable.
- **Measured accuracy.** An evaluation set of past incidents with known causes, plus reviewer feedback on each report.
- **Operational hardening.** Several replicas leasing from the existing durable queue, alerts on the investigator itself and managed, highly available telemetry storage.

The durable queue, citation validation and separate incident and investigation states are already designed for this path.

## Verification and troubleshooting

- `./mvnw verify` runs the tests. PostgreSQL integration tests use a disposable container when Docker is accessible.
- `docker run --rm -v "$PWD/deploy/k8s/config:/conf:ro" -w /conf --entrypoint /bin/promtool prom/prometheus:v3.11.0 test rules rules.test.yml` checks the five alert rules.
- `kubectl --context incident-observatory -n observatory get pods` shows rollout and readiness state. For missing metrics, inspect Prometheus targets and query `demo:http_requests_2m` after warmup. For missing logs, check Collector and Loki readiness and look for `{service_name="payment-service"}`.
- If local Docker runs low on memory, stop other local containers or raise Docker's memory setting before restarting the dedicated profile.

A single local cluster keeps the demo reproducible. Application logs carry trace context, and trace history is outside the MVP. Local Kubernetes metrics use a Minikube-specific kubelet TLS setting. Redaction is targeted and the Gemini demo is for synthetic data. The report shows evidence gaps and uncertain causes explicitly. See [INTERVIEW_PREP.md](INTERVIEW_PREP.md) for the reasoning behind these choices.

# Incident Observatory

[![CI](https://github.com/himanshi-28/incident-observatory/actions/workflows/ci.yml/badge.svg)](https://github.com/himanshi-28/incident-observatory/actions/workflows/ci.yml)

A Java backend portfolio project that turns a Prometheus alert into an investigation with evidence you can check. Run the complete stack on local Kubernetes. Share a read-only Render preview of the reports captured from the demo.

Alert ingestion persists episodes and queues their first investigation. The worker validates report citations against the evidence sent to the analysis provider before saving a report.

![Payment 500 demo: traffic, Prometheus alert, incident and the saved report with its cited log line](docs/images/alert-to-report.gif)

*A real Payment 500 run, replayed from Prometheus history and the incident API: the alert fires at 0:45 and the report is saved 5.4 s later.*

## Measured results

Two rounds of the five demo scenarios on local Minikube (2026-12-01, `mock-v1` provider) produced 11 alerts and 11 reports. Alert-to-report time runs from the moment Prometheus fires the alert to the saved report, and includes Alertmanager's 5 s `group_wait`.

| Scenario | Alerts | Alert to report | What the report cited |
| --- | --- | --- | --- |
| `payment-500` | `HighHttp5xx` ×3 | 5.4 s, 5.8 s, 8.0 s | The Payment error log line |
| `payment-delay` | `HighHttpLatency` ×2 | 5.7 s, 7.6 s | The Payment delay warning |
| `order-downstream` | `HighHttp5xx` on Order and on Payment | 8.0 s, 6.9 s | Order's "Payment returned HTTP 500" and Payment's error |
| `crash` | `FrequentRestarts` ×2 | 8.6 s, 11.2 s | The Kubernetes BackOff event |
| `oom` | `HighMemory`, `FrequentRestarts` | 7.3 s, 6.5 s | Insufficient evidence, then the BackOff event |

- **Median 7.3 s, maximum 11.2 s** from alert to saved report. Median time from queued job to saved report: 2 s.
- **10 of 11 reports cited a cause, and every citation passed validation.** `HighMemory` fires about 85 s before the OOM kill, so at that moment the only evidence is "memory near limit" and the report correctly says the evidence is insufficient. A manual re-run (`POST /api/v1/incidents/{id}/investigate`) after the kill cites the restart evidence.
- Reproduce the table with `./scripts/report-timings.py --since <ISO time>` while the investigator port forward is open.

![Grafana dashboard after the demo runs](docs/images/grafana-dashboard.png)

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
| `POST /api/v1/webhooks/alerts` | Accept and persist an Alertmanager batch. Returns 202 with `accepted` and `skipped` counts. Alerts with unsupported labels are skipped and counted, so they never drop the valid alerts in the same batch. Returns 400 only when no alert in the batch is supported. |
| `GET /api/v1/incidents?status=OPEN&severity=CRITICAL&page=0&size=20` | Newest-first incident history. Filters are optional. |
| `GET /api/v1/incidents/{id}` | One incident, including the firing and resolution timestamps. |
| `GET /api/v1/incidents/{id}/investigations` | Paginated history of investigation attempts. |
| `POST /api/v1/incidents/{id}/investigate` | Queue an attempt or reuse the active one. |
| `GET /api/v1/incidents/summary` | Counts by incident status and severity. |

An investigation can be queued, processing, completed, insufficient, or failed. For example, a completed Payment report can cite the timestamped Payment error as evidence and suggest checking the corresponding request and downstream dependency before retrying. The report's probable cause is a hypothesis.

## Investigator self-monitoring

The investigator serves `/actuator/prometheus` (not on the hosted profile) and Prometheus scrapes it as the `investigator` job. The Grafana dashboard has panels for alert-to-report time, queue depth and outcomes.

| Metric | Meaning |
| --- | --- |
| `investigator_alerts_total{outcome}` | Webhook alerts by outcome: `accepted`, or `rejected` for alerts the webhook skipped. |
| `investigator_investigations_total{status,provider}` | Investigations that reached a final state. |
| `investigator_investigation_duration_seconds` | Time from claiming a job to saving its result (histogram). |
| `investigator_alert_to_report_seconds` | Time from the alert's `startsAt` to a saved report (histogram). |
| `investigator_queue_depth{state}` | Queued and processing jobs. |
| `investigator_lease_lost_total` | Results discarded because the worker's lease expired. |

Three tested rules watch the investigator itself: `InvestigatorDown`, `InvestigationBacklog` and `InvestigationFailures`. They carry `component="investigator"`, and Alertmanager routes them to an `operator` receiver instead of the webhook, so the investigator never investigates its own failures.

## Provider evaluation

`investigator/src/test/resources/eval/cases.json` holds twelve labelled incidents. Each one marks the evidence that explains the alert, or expects "insufficient evidence". The set includes a prompt injection inside a log line, credentials inside an error, a downstream timeout and two alerts with nothing to explain them. A report is **correct** when it cites at least one cause item (or correctly says it cannot tell). It is **invalid** when it cites evidence or services that were not supplied, which the worker refuses to save.

`ProviderEvaluationTest` scores the keyword-based mock in every build, as a regression guard, and writes `investigator/target/eval/<model>.md`. To score Gemini, which calls a paid API:

```sh
EVAL_PROVIDER=gemini GEMINI_API_KEY=... ./mvnw -pl investigator test -Dtest=ProviderEvaluationTest
```

| Provider | Correct | Invalid reports | Notes |
| --- | --- | --- | --- |
| `mock-v1` (keyword rules) | 8 of 12 | 0 | Misses the prompt-injection, downstream-timeout, credential and null-pointer cases, which need a real model. |

The Gemini integration was checked against the live API on 2026-12-01. Gemini returned schema-valid reports with correct causes for cases the keyword mock misses, such as the credential failure and the null-pointer bug, and every citation it made passed validation.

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
- **Measured accuracy at scale.** A larger evaluation set built from real past incidents, plus reviewer feedback on each report.
- **Operational hardening.** Several replicas leasing from the existing durable queue, alerts on the investigator itself and managed, highly available telemetry storage.

The durable queue, citation validation and separate incident and investigation states are already designed for this path.

## Verification and troubleshooting

- `./mvnw verify` runs 38 tests across the three services (one, the Gemini evaluation, is skipped unless enabled). PostgreSQL integration tests use a disposable container when Docker is accessible.
- `docker run --rm -v "$PWD/deploy/k8s/config:/conf:ro" -w /conf --entrypoint /bin/promtool prom/prometheus:v3.11.0 test rules rules.test.yml` checks the five demo alert rules and the three investigator rules.
- `kubectl --context incident-observatory -n observatory get pods` shows rollout and readiness state. For missing metrics, inspect Prometheus targets and query `demo:http_requests_2m` after warmup. For missing logs, check Collector and Loki readiness and look for `{service_name="payment-service"}`.
- If local Docker runs low on memory, stop other local containers or raise Docker's memory setting before restarting the dedicated profile.

A single local cluster keeps the demo reproducible. Application logs carry trace context, and trace history is outside the MVP. Local Kubernetes metrics use a Minikube-specific kubelet TLS setting. Redaction is targeted and the Gemini demo is for synthetic data. The report shows evidence gaps and uncertain causes explicitly. See [INTERVIEW_PREP.md](INTERVIEW_PREP.md) for the reasoning behind these choices.

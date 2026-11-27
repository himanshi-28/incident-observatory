# Interview preparation

## 90-second walkthrough

“I built a local Kubernetes observability project that connects alerts to evidence. Java Order and Payment services send metrics and logs through OpenTelemetry. Prometheus evaluates five thresholds, Alertmanager calls my investigator, and PostgreSQL keeps each incident and investigation attempt. A worker collects matching telemetry and can ask Gemini for an evidence-backed hypothesis. Grafana shows the underlying signals. I can run two controlled failures and show what each alert saw. The Render link serves reviewed reports captured from those demos.”

Replace “I built” with your actual contribution where detail matters. Be ready to show the two changes you wrote and the tests you ran.

## Telemetry and detection

| Interview question | Project-specific answer |
| --- | --- |
| How do logs, metrics and traces differ? | The 5xx ratio detects a pattern, Payment error logs explain individual failures, and trace IDs correlate activity for a request. A trace ID identifies the whole request flow. A span ID identifies one operation within it. |
| What does OpenTelemetry do? | The Java agent instruments Spring and HTTP calls. The Collector receives OTLP and routes each signal. Loki stores logs. Prometheus pulls metric samples from the Collector. |
| Where is monitoring push vs pull? | Services push telemetry to the Collector, Prometheus pulls metric samples, and Alertmanager pushes state changes to the investigator. |
| What does the 5xx rule do? | PromQL uses `rate` on cumulative request counts, groups by service, then divides server-error rate by total rate. The minimum request count keeps a couple of failures from firing a noisy alert. p95 comes from histogram buckets. |
| What does Loki store? | Indexed service labels pick log streams. Severity and request and trace IDs stay as structured metadata. Select a service and time range before filtering logs by those fields. |

## Kubernetes

| Interview question | Project-specific answer |
| --- | --- |
| What do Pods, Deployments and Services do here? | A Pod runs the app containers. A Deployment replaces failed pods and performs rolling updates. A Service gives a stable DNS name while the pod IP changes. The control plane reconciles desired state and the kubelet runs the containers on the node. |
| How do ConfigMaps and Secrets differ? | ConfigMaps hold alert rules or service settings. Secrets supply generated database and Grafana credentials and the optional Gemini key. Base64 encoding in a Kubernetes Secret does not encrypt it. |
| What do readiness and liveness prove? | Readiness controls whether traffic reaches the pod. Liveness tells the kubelet when to restart it. Gemini availability never determines whether a pod is alive. |
| What are requests, limits and self-healing? | Scheduling uses requests. CPU limits can throttle a container and memory limits can cause a kill. Kubernetes replaces failed processes or pods. The restart metric shows that recovery is repeatedly needed. |
| CrashLoopBackOff or OOMKilled? | CrashLoopBackOff describes restart backoff after repeated failures. OOMKilled is a termination reason. A container killed repeatedly for exceeding memory can show both. Compare pod state, last termination, events and memory usage. |

## Java, incidents and AI

| Interview question | Project-specific answer |
| --- | --- |
| How do repeat and late alerts behave? | The fingerprint identifies the alert label set, and the start time identifies the episode. A unique constraint protects concurrent inserts. Resolution targets only that pair and the row never reopens from a late firing event. |
| Why is investigation asynchronous? | The webhook acknowledges the database transaction. A worker fetches telemetry and calls the model separately. A lease makes abandoned work recoverable and prevents an old worker from overwriting a newer result. |
| How does the LLM integration work? | The worker sends bounded, redacted evidence to Gemini over REST. System instructions define the job. Telemetry is a separate data block. The response must follow a schema and cite the supplied evidence IDs. |
| How do you handle hallucinations and outages? | The API checks field shapes and scope, verifies cited IDs, and labels causes as hypotheses. Insufficient evidence is a valid outcome. Timeouts and rate limits have bounded retries; failed runs leave history intact. |
| What changes at higher scale? | Measure alert volume, queue lag, model quota and telemetry query cost first. Scale readers and workers with coordinated database leases before adding a broker. Move storage beyond a single node when retention or availability requires it. |

Practice by triggering Payment 500s and a pod crash. For each, pick one chart or Kubernetes event, explain the alert threshold, then check whether the report's cited evidence really supports its hypothesis.

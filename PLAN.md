# Implementation checkpoints

1. Scaffold Java 21 and the three Spring Boot applications. Verify the Maven reactor.
2. Add the incident store, REST APIs, durable investigation worker and the two contributor handoffs.
3. Configure Minikube, telemetry, Grafana and the five alert rules. Verify configuration and run the failure demos after the handoffs are integrated.
4. Export reviewed reports to the read-only Render preview. Verify the public routes and publish after approval.

At each checkpoint, review the diff and run the relevant checks. Merge the tested changes into `main` and push to GitHub. Activate the hosted preview manually.

## Verification status

The Maven build and all 16 tests passed, including PostgreSQL integration and evidence citation validation. The Prometheus rule suite passed with a Payment 5xx recovery case.

In local Minikube, `FrequentRestarts` and `HighHttp5xx` both fired and cleared in Prometheus and Alertmanager. Payment returned 250 synthetic HTTP 500 responses. Both episodes resolved and have completed `mock-v1` reports. The crash citation matched a Kubernetes BackOff event, and the Payment citation matched the error in Loki.

The read-only portfolio image served both reviewed reports from `/incidents.json`. The home page and health check returned 200. The incident and webhook routes returned 404. The hosted Render deployment and route verification are pending.

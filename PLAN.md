# Implementation checkpoints

1. Scaffold Java 21 and the three Spring Boot applications. Verify the Maven reactor.
2. Add the incident store, REST APIs, durable investigation worker and the two contributor handoffs.
3. Configure Minikube, telemetry, Grafana and the five alert rules. Verify configuration and run the failure demos after the handoffs are integrated.
4. Export reviewed reports to the read-only Render preview. Verify the public routes and publish after approval.

At each verified checkpoint, review the diff and obtain Git approval before committing or pushing a task branch. Land changes through reviewed PRs. Activate the hosted preview manually.

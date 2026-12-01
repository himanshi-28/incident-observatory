# Implementation checkpoints

1. Scaffold Java 21 and the three Spring Boot applications. Verify the Maven reactor.
2. Add the incident store, REST APIs, durable investigation worker and the two contributor handoffs.
3. Configure Minikube, telemetry, Grafana and the five alert rules. Verify configuration and run the failure demos after the handoffs are integrated.
4. Export reviewed reports to the read-only Render preview. Verify the public routes and publish after approval.
5. Polish for portfolio use: CI, a redesigned preview page, real Gemini reports and recorded proof of the demos.

At each checkpoint, review the diff and run the relevant checks. Merge the tested changes into `main` and push to GitHub. Activate the hosted preview manually.

## Verification status

The Maven build and all 16 tests passed, including PostgreSQL integration and evidence citation validation. The Prometheus rule suite passed with a Payment 5xx recovery case.

In local Minikube, `FrequentRestarts` and `HighHttp5xx` both fired and cleared in Prometheus and Alertmanager. Payment returned 250 synthetic HTTP 500 responses. Both episodes resolved and have completed `mock-v1` reports. The crash citation matched a Kubernetes BackOff event, and the Payment citation matched the error in Loki.

The read-only portfolio image served both reviewed reports from `/incidents.json`. The home page and health check returned 200. The incident and webhook routes returned 404. The Render Blueprint was deployed manually at https://incident-observatory.onrender.com/ from `e4af1bd`. The home page, `/incidents.json` and `/actuator/health` returned 200. `/api/incidents` and `/webhook` returned 404. A cold start after idle has not been checked.

## Progress since checkpoint 4 (2026-12-01)

- Added a GitHub Actions workflow (`.github/workflows/ci.yml`) that runs `./mvnw verify` and the Prometheus rule tests, plus a README badge. CI passed on GitHub for `46bdda3`: 16 tests with 0 skipped (the 4 PostgreSQL tests ran) and the `alert-rules` job.
- Added a "What production would add" section to the README.
- Redesigned the preview page around the pitch, pipeline and up-front cited evidence. It labels `mock-v1` wording as template text. Checked on desktop and phone width, and `PortfolioPreviewTest` passes. Redeployed manually on Render from `46bdda3` (2026-12-01). The first deploy served a stale build, so it needed **Clear build cache & deploy**. The live page shows the new design. `/`, `/incidents.json`, `/actuator/health` and the assets return 200, and `/api/incidents` and `/webhook` return 404.
- Local `./mvnw verify` passes 16 tests, but the 4 PostgreSQL integration tests were skipped because Docker was off. `promtool` was not run in that session.

## Progress on 2026-12-01 (portfolio improvements)

- The webhook skips unsupported alerts instead of rejecting the batch (Alertmanager does not retry a 4xx, so valid alerts were lost).
- The analysis provider is a Spring bean. New tests cover the worker, concurrent claims, and the Order and Payment services: 38 tests in total.
- The investigator publishes Prometheus metrics, Prometheus scrapes it, Grafana has three investigator panels, and three tested rules alert on the investigator through an `operator` route.
- A labelled evaluation set scores providers. The mock scores 8 of 12 with 0 invalid reports.
- All five demos ran twice on Minikube: median 7.3 s from alert to report, maximum 11.2 s, 10 of 11 reports with a validated citation. The README has a GIF replayed from real history and a Grafana screenshot.

## Remaining work

1. Check a Render cold start after at least 15 minutes idle.
2. Redeploy the Render preview manually so it shows the "Measured" section and the GitHub link.
3. Run the Gemini evaluation (`EVAL_PROVIDER=gemini`) and add its row to the README table.
4. Last: add `gemini-key` to the local `observatory-secrets` Secret, set `AI_PROVIDER=gemini`, re-run the Payment 500 and crash demos, export and review the new reports, update `incidents.json`, then redeploy. The key is added by the user and never shared in chat.
5. Update the README numbers and the resume bullets with the Gemini results.

#!/usr/bin/env python3
"""Export one completed investigation for each verified, resolved demo incident."""
import argparse
import json
from datetime import datetime, timezone
from pathlib import Path
from urllib.request import urlopen
from uuid import UUID


def get(base_url, path):
    with urlopen(base_url + "/api/v1/incidents" + path, timeout=8) as response:
        return json.load(response)


def project(base_url, incident_id, expected_alert, expected_service):
    incident = get(base_url, "/" + incident_id)
    if (incident["status"], incident["alertName"], incident["serviceName"]) != (
        "RESOLVED", expected_alert, expected_service
    ):
        raise ValueError(f"{incident_id} does not match the expected resolved demo")
    runs = get(base_url, f"/{incident_id}/investigations?size=100")["items"]
    verified = next(
        (run for run in runs if run["status"] == "COMPLETED" and run["report"]["citedEvidence"]), None
    )
    if verified is None:
        raise ValueError(f"{incident_id} has no completed report with evidence")
    report = verified["report"]
    return {
        "status": incident["status"],
        "alertName": incident["alertName"],
        "serviceName": incident["serviceName"],
        "modelName": verified["modelName"],
        "capturedAt": datetime.now(timezone.utc).isoformat(),
        "analysis": {key: report["analysis"][key] for key in (
            "summary", "probableRootCause", "suggestedRemediation", "alternativeExplanations"
        )},
        "citedEvidence": [{key: item[key] for key in ("id", "kind", "text")}
                          for item in report["citedEvidence"]],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("payment_incident", type=UUID)
    parser.add_argument("restart_incident", type=UUID)
    parser.add_argument("--port", type=int, default=8083)
    parser.add_argument("--output", type=Path, default=Path(".local/incidents-review.json"))
    args = parser.parse_args()
    base = f"http://127.0.0.1:{args.port}"
    items = [
        project(base, str(args.payment_incident), "HighHttp5xx", "payment-service"),
        project(base, str(args.restart_incident), "FrequentRestarts", "demo-crash"),
    ]
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(items, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Wrote {args.output}. Review before copying into the public preview.")


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Print alert-to-report times for recorded incidents as a Markdown table.

Alert start is the alert's startsAt from Prometheus (the moment its condition first held, before any `for`
delay). Report time is when the first finished investigation was saved. Requires a port forward to the
investigator, for example: kubectl --context incident-observatory -n observatory port-forward svc/investigator 8083:8083
"""
import argparse
import json
import statistics
from datetime import datetime
from urllib.request import urlopen

FINISHED = {"COMPLETED", "INSUFFICIENT_EVIDENCE", "FAILED"}


def get(base, path):
    with urlopen(base + "/api/v1/incidents" + path, timeout=8) as response:
        return json.load(response)


def parse(value):
    return datetime.fromisoformat(value.replace("Z", "+00:00"))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--port", type=int, default=8083)
    parser.add_argument("--limit", type=int, default=50)
    parser.add_argument("--since", help="only incidents that started at or after this ISO-8601 time")
    args = parser.parse_args()
    base = f"http://127.0.0.1:{args.port}"

    rows, seconds = [], []
    since = parse(args.since) if args.since else None
    for incident in get(base, f"?size={min(args.limit, 100)}")["items"]:
        if since and parse(incident["startedAt"]) < since:
            continue
        runs = get(base, f"/{incident['id']}/investigations?size=100")["items"]
        finished = sorted((run for run in runs if run["status"] in FINISHED and run["completedAt"]),
                          key=lambda run: run["completedAt"])
        if not finished:
            rows.append((incident, None, None))
            continue
        first = finished[0]
        elapsed = (parse(first["completedAt"]) - parse(incident["startedAt"])).total_seconds()
        processing = (parse(first["completedAt"]) - parse(first["createdAt"])).total_seconds()
        if first["status"] != "FAILED":
            seconds.append(elapsed)
        rows.append((incident, first, (elapsed, processing)))

    print("| Alert | Service | Report | Model | Alert start to report | Queued to report |")
    print("| --- | --- | --- | --- | --- | --- |")
    for incident, run, timing in reversed(rows):
        if run is None:
            print(f"| {incident['alertName']} | {incident['serviceName']} | pending | | | |")
            continue
        print(f"| {incident['alertName']} | {incident['serviceName']} | {run['status']} | {run['modelName']} "
              f"| {timing[0]:.1f} s | {timing[1]:.1f} s |")
    if seconds:
        print(f"\nReports: {len(seconds)}. Median alert start to report: {statistics.median(seconds):.1f} s. "
              f"Max: {max(seconds):.1f} s.")


if __name__ == "__main__":
    main()

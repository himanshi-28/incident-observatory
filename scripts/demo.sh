#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
cluster() { kubectl --context incident-observatory -n observatory "$@"; }
scenario="${1:-}"
order_url=http://127.0.0.1:8080/api/v1/orders
payment_url=http://127.0.0.1:8082/api/v1/payments
payment_body='{"orderId":"2a4b45db-9dd8-42d8-b939-f54f23d89f48","amountCents":500}'
order_body='{"amountCents":500}'

case "$scenario" in
  crash|oom)
    cluster apply -f "deploy/demos/$scenario.yaml"
    ;;
  reset-crash|reset-oom)
    cluster delete -f "deploy/demos/${scenario#reset-}.yaml" --ignore-not-found
    ;;
  warmup|payment-500|payment-delay|order-downstream)
    duration="${2:-90}"
    [[ "$duration" =~ ^[1-9][0-9]{0,2}$ ]] || { echo "Provide 1–999 seconds." >&2; exit 2; }
    url="$payment_url"
    body="$payment_body"
    fault=normal
    case "$scenario" in
      payment-500) fault=error ;;
      payment-delay) fault=slow ;;
      order-downstream) url="$order_url"; body="$order_body"; fault=error ;;
    esac
    until_time=$((SECONDS + duration))
    while ((SECONDS < until_time)); do
      curl --silent --show-error --max-time 5 --output /dev/null --write-out '%{http_code}\n' \
        -H 'Content-Type: application/json' -H "X-Demo-Fault: $fault" --data "$body" "$url" || break
      sleep 0.35
    done
    ;;
  *)
    echo "Usage: $0 {warmup|payment-500|payment-delay|order-downstream} [seconds]" >&2
    echo "       $0 {crash|reset-crash|oom|reset-oom}" >&2
    exit 2
    ;;
esac

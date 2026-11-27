#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
profile=incident-observatory
namespace=observatory
minikube -p "$profile" start --driver=docker --cpus=4 --memory=6144 --kubernetes-version=v1.36.1

for app in order-service payment-service investigator; do
  target=instrumented
  if [[ "$app" == investigator ]]; then target=service; fi
  docker build --target "$target" --build-arg APP="$app" -t "observatory/$app:dev" .
  minikube -p "$profile" image load --overwrite=true "observatory/$app:dev"
done

cluster() { kubectl --context "$profile" "$@"; }
cluster apply -f deploy/k8s/namespace.yaml
if ! cluster -n "$namespace" get secret observatory-secrets >/dev/null 2>&1; then
  umask 077
  secrets="$(mktemp -d)"
  trap 'rm -f "$secrets/postgres" "$secrets/grafana"; rmdir "$secrets"' EXIT
  openssl rand -hex 20 | tr -d '\n' > "$secrets/postgres"
  openssl rand -hex 20 | tr -d '\n' > "$secrets/grafana"
  cluster -n "$namespace" create secret generic observatory-secrets \
    --from-file="postgres-password=$secrets/postgres" --from-file="grafana-password=$secrets/grafana"
fi
existing=()
for app in order-service payment-service investigator; do
  if cluster -n "$namespace" get "deployment/$app" >/dev/null 2>&1; then existing+=("$app"); fi
done
cluster apply -k deploy/k8s
if (( ${#existing[@]} > 0 )); then
  for app in "${existing[@]}"; do
    cluster -n "$namespace" rollout restart "deployment/$app"
  done
fi
cluster -n "$namespace" wait --for=condition=Available --timeout=240s deployment --all
for app in order-service payment-service investigator; do
  cluster -n "$namespace" rollout status "deployment/$app" --timeout=240s
done
cluster -n "$namespace" get pods

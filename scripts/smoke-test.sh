#!/usr/bin/env bash
# Proves the running stack end to end: log in at Keycloak, call each service through the gateway,
# and check that the gateway turns away a request with no token and a user without the role.
#
#   docker compose up -d --build && ./scripts/smoke-test.sh
set -euo pipefail

GATEWAY="${GATEWAY_URL:-http://localhost:8080}"
KEYCLOAK="${KEYCLOAK_URL:-http://localhost:8081}"
WEB="${WEB_URL:-http://localhost:4200}"
SERVICES=(ingestion extraction search sync)
TIMEOUT="${SMOKE_TIMEOUT:-300}"

wait_for() { # name, url, expected status
  local name="$1" url="$2" want="$3" deadline=$((SECONDS + TIMEOUT)) got=""
  until got=$(curl -s -o /dev/null -w '%{http_code}' "$url" || true); [ "$got" = "$want" ]; do
    if [ "$SECONDS" -ge "$deadline" ]; then
      echo "FAIL: $name did not answer $want at $url within ${TIMEOUT}s (last: $got)"; exit 1
    fi
    sleep 3
  done
  echo "ok: $name is up"
}

token_for() { # username, password
  curl -s -X POST "$KEYCLOAK/realms/bid-takeoff/protocol/openid-connect/token" \
    --data-urlencode grant_type=password --data-urlencode client_id=bta-cli \
    --data-urlencode "username=$1" --data-urlencode "password=$2" |
    python3 -c 'import json,sys; print(json.load(sys.stdin).get("access_token",""))'
}

expect() { # description, expected status, curl args...
  local what="$1" want="$2"; shift 2
  local got; got=$(curl -s -o /tmp/smoke-body -w '%{http_code}' "$@" || true)
  if [ "$got" != "$want" ]; then
    echo "FAIL: $what: expected $want, got $got"; head -c 600 /tmp/smoke-body; echo; exit 1
  fi
  echo "ok: $what ($got)"
}

wait_for keycloak "$KEYCLOAK/realms/bid-takeoff/.well-known/openid-configuration" 200
wait_for gateway "$GATEWAY/actuator/health" 200
wait_for web "$WEB/" 200

ESTIMATOR=$(token_for estimator estimator)
VIEWER=$(token_for viewer viewer)
[ -n "$ESTIMATOR" ] || { echo "FAIL: Keycloak gave no token for estimator"; exit 1; }
[ -n "$VIEWER" ] || { echo "FAIL: Keycloak gave no token for viewer"; exit 1; }
echo "ok: logged in at Keycloak as estimator and as viewer"

for s in "${SERVICES[@]}"; do
  # A service registers with Eureka a little after it starts, and the gateway refreshes its copy
  # of the registry on a timer, so the first calls can be 503. Wait for the route to resolve.
  deadline=$((SECONDS + TIMEOUT))
  until [ "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $ESTIMATOR" "$GATEWAY/api/$s/ping")" = "200" ]; do
    [ "$SECONDS" -lt "$deadline" ] || { echo "FAIL: $s-service never became reachable through the gateway"; exit 1; }
    sleep 3
  done
  expect "$s: estimator is answered through the gateway" 200 -H "Authorization: Bearer $ESTIMATOR" "$GATEWAY/api/$s/ping"
  grep -q "\"service\":\"$s-service\"" /tmp/smoke-body || { echo "FAIL: $s answered, but not from $s-service"; cat /tmp/smoke-body; exit 1; }
  expect "$s: no token is rejected by the gateway" 401 "$GATEWAY/api/$s/ping"
  expect "$s: a user without the estimator role is refused" 403 -H "Authorization: Bearer $VIEWER" "$GATEWAY/api/$s/ping"
done

expect "web app proxies /api to the gateway" 401 "$WEB/api/ingestion/ping"
echo "Smoke test passed."

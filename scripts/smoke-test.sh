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
python3 - "$ESTIMATOR" <<'PY' || { echo "FAIL: the token should name bta-api in its audience"; exit 1; }
import base64, json, sys
payload = sys.argv[1].split(".")[1]
claims = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
aud = claims.get("aud")
sys.exit(0 if "bta-api" in (aud if isinstance(aud, list) else [aud]) else 1)
PY
echo "ok: tokens are issued for the bta-api audience, which the gateway and every service require"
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
expect "web app serves the review screen route" 200 "$WEB/documents/doc_any"

# ---- Ingestion: upload both samples through the gateway and wait until their pages are read ----
field() { python3 -c 'import json,sys; d=json.load(open("/tmp/smoke-body")); print(eval(sys.argv[1]))' "$1"; }

ingest() { # file -> prints the document id once it is READY
  local file="$1" id status deadline=$((SECONDS + TIMEOUT))
  expect "upload $(basename "$file") is accepted" 202 -H "Authorization: Bearer $ESTIMATOR" -F "file=@$file" "$GATEWAY/api/ingestion/documents" >&2
  id=$(field 'd["id"]')
  while :; do
    curl -s -o /tmp/smoke-body -H "Authorization: Bearer $ESTIMATOR" "$GATEWAY/api/ingestion/documents/$id"
    status=$(field 'd["status"]')
    [ "$status" = "READY" ] && break
    [ "$status" = "FAILED" ] && { echo "FAIL: $file failed to ingest: $(field 'd["error"]')" >&2; exit 1; }
    [ "$SECONDS" -lt "$deadline" ] || { echo "FAIL: $file was still $status after ${TIMEOUT}s" >&2; exit 1; }
    sleep 2
  done
  echo "$id"
}

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ROOF=$(ingest "$ROOT/samples/spec-07-41-13-roof-panels.pdf")
[ "$(field 'len(d["pages"])')" = "3" ] || { echo "FAIL: roof spec should have 3 pages"; exit 1; }
[ "$(field 'd["pages"][0]["method"]')" = "TEXT" ] || { echo "FAIL: roof spec should be read from its text layer"; exit 1; }
field 'd["pages"][2]["text"]' | grep -q "12,450" || { echo "FAIL: roof spec page 3 should contain 12,450"; exit 1; }
echo "ok: roof spec read from its text layer, 3 pages ($ROOF)"

SCAN=$(ingest "$ROOT/samples/scan-07-42-13-wall-panels.pdf")
[ "$(field 'd["pages"][0]["method"]')" = "OCR" ] || { echo "FAIL: the scan should have gone through OCR"; exit 1; }
field 'd["pages"][0]["text"]' | grep -q "METAL WALL PANELS" || { echo "FAIL: OCR text should contain METAL WALL PANELS"; exit 1; }
echo "ok: scan read by OCR, confidence $(field 'd["pages"][0]["ocrConfidence"]') after cleaning, $(field 'd["pages"][0]["rawOcrConfidence"]') before ($SCAN)"

expect "page image is rendered" 200 -H "Authorization: Bearer $ESTIMATOR" "$GATEWAY/api/ingestion/documents/$ROOF/pages/1/image"
expect "a file that is not a PDF is refused" 400 -H "Authorization: Bearer $ESTIMATOR" -F "file=@$ROOT/README.md" "$GATEWAY/api/ingestion/documents"

# ---- Extraction: each upload becomes a takeoff, via RabbitMQ, with no call between services ----
takeoff() { # document id -> leaves the takeoff in /tmp/smoke-body once it is in REVIEW
  local id="$1" status code deadline=$((SECONDS + TIMEOUT))
  while :; do
    code=$(curl -s -o /tmp/smoke-body -w '%{http_code}' -H "Authorization: Bearer $ESTIMATOR" "$GATEWAY/api/extraction/takeoffs/$id")
    status=""; [ "$code" = "200" ] && status=$(field 'd["status"]')
    [ "$status" = "REVIEW" ] && break
    [ "$status" = "FAILED" ] && { echo "FAIL: extraction of $id failed: $(field 'd["error"]')"; exit 1; }
    [ "$SECONDS" -lt "$deadline" ] || { echo "FAIL: takeoff $id was not ready after ${TIMEOUT}s (HTTP $code, status $status)"; cat /tmp/smoke-body; exit 1; }
    sleep 2
  done
}

takeoff "$ROOF"
[ "$(field 'len(d["items"])')" = "5" ] || { echo "FAIL: the roof spec should yield 5 items"; cat /tmp/smoke-body; exit 1; }
[ "$(field 'd["items"][0]["quantity"]')" = "12450.0" ] || { echo "FAIL: R-1 should be 12450 SF"; exit 1; }
[ "$(field 'len([i for i in d["items"] if any(f["blocking"] for f in i["flags"])])')" = "0" ] || { echo "FAIL: no roof item should be blocked"; cat /tmp/smoke-body; exit 1; }
echo "ok: roof spec extracted, 5 items, all grounded in the page text ($(field 'd["extraction"]["provider"]'), $(field 'd["extraction"]["promptVersion"]'))"

takeoff "$SCAN"
[ "$(field 'len(d["items"])')" = "2" ] || { echo "FAIL: the scan should yield 2 items"; cat /tmp/smoke-body; exit 1; }
echo "ok: scan extracted, 2 items, flags on the first: $(field '",".join(f["code"] for f in d["items"][0]["flags"])')"

ITEM=$(field 'd["items"][0]["id"]')
expect "an edit outside the schema is refused" 400 -X PATCH -H "Authorization: Bearer $ESTIMATOR" -H "Content-Type: application/json" -d '{"quantity": -1}' "$GATEWAY/api/extraction/takeoffs/$SCAN/items/$ITEM"
expect "a takeoff with undecided items cannot be approved" 400 -X POST -H "Authorization: Bearer $ESTIMATOR" "$GATEWAY/api/extraction/takeoffs/$SCAN/approve"

# ---- Search: both documents indexed with real vectors, then hybrid retrieval and a checked answer ----
deadline=$((SECONDS + TIMEOUT))
while :; do
  curl -s -o /tmp/smoke-body -H "Authorization: Bearer $ESTIMATOR" "$GATEWAY/api/search/documents"
  ready=$(field 'len([x for x in d if x["id"] in ("'"$ROOF"'", "'"$SCAN"'") and x["passages"] > 0 and (x["embedded"] == x["passages"] or x["embeddingError"])])' 2>/dev/null || echo 0)
  [ "$ready" = "2" ] && break
  [ "$SECONDS" -lt "$deadline" ] || { echo "FAIL: search had not indexed both documents after ${TIMEOUT}s"; cat /tmp/smoke-body; exit 1; }
  sleep 3
done
[ "$(field 'len([x for x in d if x["embeddingError"]])')" = "0" ] || { echo "FAIL: embedding failed: $(field '[x["embeddingError"] for x in d]')"; exit 1; }
echo "ok: search indexed both documents, $(field 'sum(x["embedded"] for x in d)') passages with vectors"

expect "keyword question is searched" 200 -G -H "Authorization: Bearer $ESTIMATOR" --data-urlencode "q=How long is the finish warranty?" "$GATEWAY/api/search/passages"
[ "$(field 'd["mode"]')" = "HYBRID" ] || { echo "FAIL: search should be hybrid: $(field 'd["fallbackReason"]')"; exit 1; }
field 'd["hits"][0]["heading"]' | grep -q "^1.4 WARRANTY" || { echo "FAIL: the warranty paragraph should rank first"; cat /tmp/smoke-body; exit 1; }
echo "ok: hybrid search ranks the warranty paragraph first (keyword rank $(field 'd["hits"][0]["retrieval"]["keywordRank"]'), vector rank $(field 'd["hits"][0]["retrieval"]["vectorRank"]'))"

# "guarantee" is not in the documents. Only the embedding model can connect it to "warranty".
expect "paraphrase is searched" 200 -G -H "Authorization: Bearer $ESTIMATOR" --data-urlencode "q=How long is the guarantee?" "$GATEWAY/api/search/passages"
field '[h["heading"] for h in d["hits"] if h["retrieval"]["keywordRank"] is None and h["retrieval"]["vectorRank"] is not None]' | grep -q "1.4 WARRANTY" \
  || { echo "FAIL: the paraphrase should find the warranty paragraph by meaning alone"; cat /tmp/smoke-body; exit 1; }
echo "ok: \"guarantee\" finds the warranty paragraph by meaning (similarity $(field '[h["retrieval"]["similarity"] for h in d["hits"] if h["heading"].startswith("1.4 WARRANTY")][0]'))"

expect "a recorded question is answered" 200 -H "Authorization: Bearer $ESTIMATOR" -H "Content-Type: application/json" \
  -d "{\"question\": \"How long is the finish warranty?\", \"documentId\": \"$ROOF\"}" "$GATEWAY/api/search/ask"
[ "$(field 'd["status"]')" = "ANSWERED" ] || { echo "FAIL: the answer should be verified"; cat /tmp/smoke-body; exit 1; }
echo "ok: answer verified against the page: $(field 'd["answer"]') [\"$(field 'd["citations"][0]["quote"]')\", page $(field 'd["citations"][0]["page"]')]"
expect "a question with no recording says so" 503 -H "Authorization: Bearer $ESTIMATOR" -H "Content-Type: application/json" \
  -d '{"question": "What colour are the roof panels?"}' "$GATEWAY/api/search/ask"

# ---- Database: each service can use its own schema and none of the others ----
if docker compose ps postgres >/dev/null 2>&1; then
  # "|| true": psql exits non-zero when a statement is refused, and that refusal is what is being checked.
  as() { docker compose exec -T -e PGPASSWORD="$1-dev-password" postgres psql -h localhost -U "$1" -d bta -tAc "$2" 2>&1 || true; }
  denied() { case "$(as "$1" "$2")" in *"permission denied"*) return 0 ;; *) return 1 ;; esac; }
  [ "$(as ingestion 'select count(*) >= 0 from ingestion.document')" = "t" ] || { echo "FAIL: ingestion cannot read its own schema: $(as ingestion 'select 1 from ingestion.document limit 1')"; exit 1; }
  denied ingestion 'select count(*) from extraction.takeoff' || { echo "FAIL: ingestion should not be able to read extraction's tables"; exit 1; }
  denied sync 'select count(*) from search.passage' || { echo "FAIL: sync should not be able to read search's tables"; exit 1; }
  denied extraction 'create table public.intruder (id int)' || { echo "FAIL: a service should not be able to create tables in the shared schema"; exit 1; }
  echo "ok: each service logs in as its own database user and is denied the other schemas"
else
  echo "skip: database isolation check needs docker compose"
fi

# ---- Messaging: every queue has somewhere for failed messages to go, and nothing has gone there ----
RABBIT="${RABBIT_API_URL:-http://localhost:15672}"
curl -s -u bta:bta-dev-password -o /tmp/smoke-body "$RABBIT/api/queues"
for q in extraction.document-ingested search.document-ingested sync.takeoff-approved; do
  [ "$(field '[x["arguments"].get("x-dead-letter-exchange") for x in d if x["name"] == "'"$q"'"]')" = "['bta.events.dlx']" ] \
    || { echo "FAIL: queue $q has no dead-letter exchange"; exit 1; }
  [ "$(field '[x.get("messages", 0) for x in d if x["name"] == "'"$q"'.dlq"]')" = "[0]" ] \
    || { echo "FAIL: $q.dlq should exist and be empty: $(field '[(x["name"], x.get("messages")) for x in d]')"; exit 1; }
done
echo "ok: all three queues dead-letter to their own .dlq, and nothing has been parked"

# ---- Sync: approve the roof takeoff, then watch it reach accounting despite the mock's failures ----
MOCK="${ACCOUNTING_MOCK_URL:-http://localhost:8090}"
ESTIMATOR=$(token_for estimator estimator) # a fresh token: the first one may be near its five minutes
api() { curl -s -o /tmp/smoke-body -w '%{http_code}' -H "Authorization: Bearer $ESTIMATOR" -H "Content-Type: application/json" "$@"; }

api "$GATEWAY/api/extraction/takeoffs/$ROOF" >/dev/null
if [ "$(field 'd["status"]')" = "REVIEW" ]; then
  for item in $(field '" ".join(i["id"] for i in d["items"] if i["status"] != "APPROVED")'); do
    [ "$(api -X POST "$GATEWAY/api/extraction/takeoffs/$ROOF/items/$item/approve")" = "200" ] || { echo "FAIL: could not approve $item"; cat /tmp/smoke-body; exit 1; }
  done
  [ "$(api -X POST "$GATEWAY/api/extraction/takeoffs/$ROOF/approve")" = "200" ] || { echo "FAIL: could not approve the takeoff"; cat /tmp/smoke-body; exit 1; }
  echo "ok: roof takeoff approved"
else
  echo "ok: roof takeoff was already approved (the stack has been tested before)"
fi

deadline=$((SECONDS + TIMEOUT))
while :; do
  code=$(api "$GATEWAY/api/sync/jobs/$ROOF")
  status=""; [ "$code" = "200" ] && status=$(field 'd["status"]')
  [ "$status" = "POSTED" ] && break
  [ "$status" = "FAILED" ] && { echo "FAIL: sync failed: $(field 'd["lastError"]')"; cat /tmp/smoke-body; exit 1; }
  [ "$SECONDS" -lt "$deadline" ] || { echo "FAIL: sync was not posted after ${TIMEOUT}s (HTTP $code, status $status)"; cat /tmp/smoke-body; exit 1; }
  sleep 2
done
echo "ok: takeoff posted to accounting as $(field 'd["estimateId"]') after $(field 'd["attempts"]') attempt(s), confirmed by signed webhook"
field '"\n".join("    " + h["event"] for h in d["history"])'

curl -s -o /tmp/smoke-body "$MOCK/v1/estimates"
[ "$(field 'len([e for e in d if e["externalId"] == "'"$ROOF"'"])')" = "1" ] || { echo "FAIL: accounting should hold exactly one estimate for the takeoff"; cat /tmp/smoke-body; exit 1; }
echo "ok: accounting holds exactly one estimate for it, so no retry created a duplicate"

EVENT='{"id":"evt_forged","type":"estimate.failed","createdAt":"2026-01-01T00:00:00Z","data":{"estimateId":"EST-00001","externalId":"'"$ROOF"'"}}'
expect "an unsigned webhook is refused" 401 -H "Content-Type: application/json" -d "$EVENT" "$GATEWAY/webhooks/accounting"
expect "a webhook with a forged signature is refused" 401 -H "Content-Type: application/json" -H "X-Accounting-Signature: t=$(date +%s),v1=$(printf '0%.0s' $(seq 64))" -d "$EVENT" "$GATEWAY/webhooks/accounting"

# ---- Tracing: one request id, from the upload, through RabbitMQ, into two other services' logs ----
# Last, because it adds a document: a copy of a sample with one line appended is a new file to the app.
if docker compose ps ingestion-service >/dev/null 2>&1; then
  TRACE="smoke-$(date +%s)-$RANDOM"
  cp "$ROOT/samples/spec-07-41-13-roof-panels.pdf" /tmp/smoke-trace.pdf && echo "% $TRACE" >> /tmp/smoke-trace.pdf
  got=$(curl -s -o /tmp/smoke-body -D - -H "Authorization: Bearer $ESTIMATOR" -H "X-Request-Id: $TRACE" -F "file=@/tmp/smoke-trace.pdf" "$GATEWAY/api/ingestion/documents" | tr -d '\r' | awk 'tolower($1) == "x-request-id:" { print $2 }')
  [ "$got" = "$TRACE" ] || { echo "FAIL: the gateway should echo the request id (got '$got')"; exit 1; }
  deadline=$((SECONDS + 90))
  for service in ingestion-service extraction-service search-service; do
    until docker compose logs --no-color "$service" 2>/dev/null | grep -q "\[$TRACE\]"; do
      [ "$SECONDS" -lt "$deadline" ] || { echo "FAIL: request id $TRACE never appeared in the $service log"; docker compose logs --no-color --tail=15 "$service"; exit 1; }
      sleep 2
    done
  done
  echo "ok: request id $TRACE is on the log lines of ingestion, extraction and search: across HTTP, a background thread and RabbitMQ"
else
  echo "skip: tracing check needs docker compose"
fi

echo "Smoke test passed."

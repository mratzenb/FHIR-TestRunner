#!/bin/sh
# Smoke test of the workbench demo (ADR-0040), in CI before the demo image is pushed and by hand: docker compose up of
# workbench-demo/docker-compose.yml with the demo image just built, then the REST API with the token from the log.
#
#   docker build -f workbench-demo/Dockerfile --build-arg WORKBENCH_IMAGE=workbench:validator -t workbench-demo .
#   WORKBENCH_DEMO_IMAGE=workbench-demo ci/smoke-test-workbench-demo.sh
#
# The demo's whole promise: the port is on the loopback of the host only; the workspace is seeded with the AT Core suites and the
# addresses of the compose network; the AT Core R4 and R5 create and update runs against HAPI FHIR with the AT Core profiles are
# green, with profile validation, the negative control is red, and the exercise for newcomers starts with an error – all of it
# without the internet: no container of the demo can look up a name outside the compose network. Needs about 6 GB for Docker, and
# the internet for the images only.
set -eu

image=${1:-${WORKBENCH_DEMO_IMAGE:-}}
[ -n "$image" ] || { echo "usage: WORKBENCH_DEMO_IMAGE=<demo image> smoke-test-workbench-demo.sh" >&2; exit 2; }

repo=$(cd "$(dirname "$0")/.." && pwd)
project="workbench-demo-smoke-$$"
# a free port on the host, found by Docker
WORKBENCH_PORT=0
export WORKBENCH_DEMO_IMAGE="$image" WORKBENCH_PORT
unset WORKBENCH_TOKEN || true

# offline: the containers find each other, and no name of the internet – nothing answers at this DNS server
offline=$(mktemp)
cat > "$offline" <<'EOF'
services:
  hapi: {dns: ["127.0.0.1"]}
  hapi-r5: {dns: ["127.0.0.1"]}
  workbench: {dns: ["127.0.0.1"]}
EOF

compose() {
    docker compose -f "$repo/workbench-demo/docker-compose.yml" -f "$offline" -p "$project" "$@"
}

cleanup() {
    status=$?
    if [ "$status" -ne 0 ]; then
        echo "--- logs" >&2
        compose logs --tail 30 >&2 || true
    fi
    compose down -v --remove-orphans -t 5 >/dev/null 2>&1 || true
    rm -f "$offline"
}
trap cleanup EXIT

fail() {
    echo "FAILED: $*" >&2
    exit 1
}

ok() {
    echo "ok: $*"
}

compose up -d >/dev/null
echo "waiting for HAPI FHIR R4 and R5 (AT Core is installed at their start) and the workbench"

# the link in the log of the workbench, which starts after both servers answer
waited=0
token=""
while [ -z "$token" ]; do
    token=$(compose logs --no-log-prefix workbench 2>&1 | sed -n 's|.*Open http://127.0.0.1:8100/?token=\([A-Za-z0-9._~-]*\) .*|\1|p' | head -n 1)
    [ -n "$token" ] && break
    waited=$((waited + 5))
    [ "$waited" -le 600 ] || fail "the workbench printed no link within 10 minutes"
    sleep 5
done
[ "${#token}" -eq 48 ] || fail "the token of the link is not 48 hex characters: '$token'"
ok "the log of the workbench has the link with a random token"

published=$(compose port workbench 8100 | head -n 1)
case "$published" in
    127.0.0.1:*) ;;
    *) fail "the workbench is published on '$published', not on the loopback of the host" ;;
esac
base="http://$published"
auth="Cookie: workbench-token=$token"
ok "the workbench is published on $published only"

waited=0
until curl -s -m 5 -o /dev/null "$base/"; do
    waited=$((waited + 2))
    [ "$waited" -le 30 ] || fail "the published port does not answer"
    sleep 2
done
[ "$(curl -s -m 20 -o /dev/null -w '%{http_code}' "$base/")" = 401 ] || fail "the page without the token is not refused"
[ "$(curl -s -m 20 -o /dev/null -w '%{http_code}' -H "$auth" "$base/")" = 200 ] || fail "the page with the token is not served"
ok "without the token 401, with it 200"

# a check that this test tests what it says: the workbench reaches HAPI and not the package registry
reaches() {
    compose exec -T workbench timeout 20 bash -c "exec 3<>/dev/tcp/$1/$2" >/dev/null 2>&1
}
reaches hapi 8080 || fail "the workbench does not reach http://hapi:8080"
! reaches packages.fhir.org 443 || fail "the workbench reaches packages.fhir.org, so this test cannot show that the demo works offline"
ok "the containers of the demo have no internet"

api() {
    curl -sS -m 60 -H "$auth" "$base/api/v1/$1"
}

for suite in first-failure at-core-r4 at-core-r5 workshop-r4; do
    api suites | grep -q "\"name\":\"$suite\"" || fail "the workspace has no suite $suite: $(api suites)"
done
api servers | grep -q '"baseUrl":"http://hapi:8080/fhir"' || fail "the seed has no server http://hapi:8080/fhir: $(api servers)"
api servers | grep -q '"baseUrl":"http://hapi-r5:8080/fhir"' || fail "the seed has no server http://hapi-r5:8080/fhir: $(api servers)"
ok "the workspace is seeded: the suites of AT Core and the servers of the compose network"
api validators | grep -q '"mode":"managed"' || fail "the demo has no managed validator: $(api validators)"
ok "the demo has the managed validator"

# the published AT Core, which no suite is bound to at the start; the runs below need the validator's other packages
for ig in at-core-r4-published at-core-r5-published; do
    answer=$(curl -sS -m 60 -X POST -H "$auth" "$base/api/v1/igs/$ig/check")
    printf '%s' "$answer" | grep -q '"resolved":true' && printf '%s' "$answer" | grep -q '"problems":\[\]' \
        || fail "the IG $ig is not complete in the image: $answer"
done
ok "the published AT Core packages and what they depend on are in the image"

# run <suite> <TestScript globs as JSON strings> → sets state and outcome: the run through the REST API, waited for
run() {
    body="{\"suites\":[\"$1\"],\"mode\":\"run\",\"testScripts\":[$2],\"tests\":[],\"options\":{},\"secrets\":{}}"
    # the first run of a suite starts a validator before it answers
    answer=$(curl -sS -m 600 -H "$auth" -H 'Content-Type: application/json' -d "$body" "$base/api/v1/runs") || fail "the run of $1 was not started: $answer"
    id=$(printf '%s' "$answer" | grep -o '"id":"run_[0-9_-]*"' | head -n 1 | cut -d'"' -f4)
    [ -n "$id" ] || fail "no run of $1 started: $answer"
    waited=0
    while :; do
        view=$(api "runs/$id" || true)
        state=$(printf '%s' "$view" | grep -o '"state":"[a-z]*"' | head -n 1 | cut -d'"' -f4)
        case "$state" in finished | stopped | failed | incomplete) break ;; esac
        waited=$((waited + 5))
        [ "$waited" -le 900 ] || fail "$id did not end within 15 minutes"
        sleep 5
    done
    outcome=$(printf '%s' "$view" | grep -o '"outcome":"[a-z]*"' | head -n 1 | cut -d'"' -f4)
    echo "run $id of $1: $state, $outcome"
}

run at-core-r4 '"*Create","*Update"'
[ "$state" = finished ] && [ "$outcome" = pass ] || fail "at-core-r4: $state, $outcome; expected finished, pass: $view"
ok "at-core-r4 (create and update, with profile validation) is green"
run at-core-r5 '"*Create","*Update"'
[ "$state" = finished ] && [ "$outcome" = pass ] || fail "at-core-r5: $state, $outcome; expected finished, pass: $view"
ok "at-core-r5 (create and update, with profile validation) is green"
run at-core-r4 '"*Negative*"'
[ "$state" = finished ] && [ "$outcome" = fail ] || fail "the negative control: $state, $outcome; expected finished, fail (a pass means validation did not run): $view"
ok "the negative control is red"
run first-failure ''
[ "$state" = finished ] && [ "$outcome" = error ] || fail "the exercise first-failure: $state, $outcome; expected finished, error: $view"
api "runs/$id/exchanges/REQ-0001" | grep -q 'max allowed = 1, but found 2' || fail "HAPI does not say why it refused the fixture of first-failure: $(api "runs/$id/exchanges/REQ-0001")"
ok "the exercise first-failure starts with an error: HAPI refuses its fixture (docs/wiki/fhir-testing.md)"

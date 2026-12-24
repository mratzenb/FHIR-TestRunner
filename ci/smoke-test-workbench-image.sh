#!/bin/sh
# Smoke test of a built workbench image (ADR-0040), in CI before an image is pushed and by hand:
#
#   mvn -B -DskipTests package
#   cp testrunner-workbench-ui/target/classes/META-INF/bom-npm.json testrunner-workbench-web/target/   # what CI does; the notices name it
#   docker build -t workbench testrunner-workbench-web
#   ci/smoke-test-workbench-image.sh workbench slim
#   docker build -t workbench:validator --target validator testrunner-workbench-web
#   ci/smoke-test-workbench-image.sh workbench:validator validator
#
# Both variants run as a user id that is neither root nor the owner of anything, on a Docker volume, and check: the licenses
# and SBOMs are in the image; the log has the link with a random token of 48 hex characters; without the token the answer is 401,
# with it 200 and a CSP with a nonce; a foreign Host is 403; the container becomes healthy; a given WORKBENCH_TOKEN and the
# runner's VALIDATOR_JAR are honoured; WORKBENCH_SEED fills an empty workspace once and never one that has its file; a SIGTERM
# ends the container within the grace period (docker compose gives 40 s). The slim image must not hold a validator. The validator
# image runs the AT Core R4 TestScripts through the REST API against a HAPI FHIR server it starts (release of docker-compose.yml;
# needs the internet for the validator's packages): create and update must pass and the negative control must FAIL, which proves
# that the validator ran.
set -eu

image=${1:?usage: smoke-test-workbench-image.sh <image> slim|validator}
variant=${2:?usage: smoke-test-workbench-image.sh <image> slim|validator}
case "$variant" in slim | validator) ;; *) echo "variant: slim or validator, not $variant" >&2; exit 2 ;; esac

repo=$(cd "$(dirname "$0")/.." && pwd)
user="12345:12345"
net="workbench-smoke-$$"
containers=""
volumes=""

cleanup() {
    status=$?
    for c in $containers; do
        if [ "$status" -ne 0 ]; then
            echo "--- log of $c" >&2
            docker logs --tail 40 "$c" >&2 || true
        fi
        docker rm -f "$c" >/dev/null 2>&1 || true
    done
    docker network rm "$net" >/dev/null 2>&1 || true
    for v in $volumes; do
        docker volume rm "$v" >/dev/null 2>&1 || true
    done
}
trap cleanup EXIT

fail() {
    echo "FAILED: $*" >&2
    exit 1
}

ok() {
    echo "ok: $*"
}

# a volume, not a bind mount: the bind mounts of Docker on macOS do not keep the owner of a file a container user creates
volume() {
    docker volume create "workbench-smoke-$1-$$" >/dev/null
    volumes="$volumes workbench-smoke-$1-$$"
}

# as root, in the image without its entry point: sh -c <script> on a volume mounted at /v
in_volume() {
    vol=$1
    script=$2
    docker run --rm --user root -v "workbench-smoke-$vol-$$:/v" --entrypoint "" "$image" sh -c "$script"
}

# expect <exit code> <description> <command…>: the command must end with that exit code; its output is shown if not
expect() {
    want=$1 what=$2
    shift 2
    if out=$("$@" 2>&1); then got=0; else got=$?; fi
    if [ "$got" -ne "$want" ]; then
        echo "$out"
        fail "$what: exit code $got, expected $want"
    fi
    ok "$what (exit code $got)"
}

# wait_for <seconds> <description> <command…>
wait_for() {
    limit=$1 what=$2
    shift 2
    waited=0
    until "$@" >/dev/null 2>&1; do
        waited=$((waited + 2))
        [ "$waited" -le "$limit" ] || fail "$what: not within $limit s"
        sleep 2
    done
}

# start <name> <volume> [docker run options…]: the workbench as a container, on its own volume and on a free port of the loopback
start() {
    name=$1 vol=$2
    shift 2
    containers="$containers $name"
    docker run -d --name "$name" --user "$user" -v "workbench-smoke-$vol-$$:/workspace" -p 127.0.0.1::8100 \
        --health-interval 3s "$@" "$image" >/dev/null
}

# link <name>: waits for the link in the log; sets token, base (the published address) and auth (the cookie header)
link() {
    waited=0
    token=""
    while [ -z "$token" ]; do
        token=$(docker logs "$1" 2>&1 | sed -n 's|.*Open http://127.0.0.1:8100/?token=\([A-Za-z0-9._~-]*\) .*|\1|p' | head -n 1)
        [ -n "$token" ] && break
        [ "$(docker inspect -f '{{.State.Running}}' "$1")" = true ] || fail "$1 stopped before it printed the link"
        waited=$((waited + 1))
        [ "$waited" -le 90 ] || fail "$1 printed no link within 90 s"
        sleep 1
    done
    base="http://127.0.0.1:$(docker port "$1" 8100/tcp | head -n 1 | sed 's/.*://')"
    auth="Cookie: workbench-token=$token"
    # the forwarding of a published port can lag behind the log (Docker Desktop, Rancher Desktop)
    wait_for 30 "the published port of $1 answers" curl -s -m 5 -o /dev/null "$base/"
}

status_of() {
    curl -s -m 20 -o /dev/null -w '%{http_code}' "$@" || true
}

# expect_status <want> <description> <curl arguments…>
expect_status() {
    want=$1 what=$2
    shift 2
    got=$(status_of "$@")
    [ "$got" = "$want" ] || fail "$what: HTTP $got, expected $want"
    ok "$what (HTTP $got)"
}

api() {
    curl -sS -m 30 -H "$auth" "$base/api/v1/$1"
}

healthy() {
    [ "$(docker inspect -f '{{.State.Health.Status}}' "$1")" = healthy ]
}

# a SIGTERM must end the container within the grace period of docker compose (40 s), not by Docker's SIGKILL after it
stops_in_time() {
    began=$(date +%s)
    docker stop -t 40 "$1" >/dev/null
    took=$(($(date +%s) - began))
    code=$(docker inspect -f '{{.State.ExitCode}}' "$1")
    case "$code" in
        0 | 143) ok "$1 stops on SIGTERM in $took s (exit code $code)" ;;
        *) fail "$1 did not stop on SIGTERM: exit code $code after $took s (137 is SIGKILL)" ;;
    esac
}

# the licenses of the workbench and of the libraries it delivers, and the SBOMs, readable by any user; the libraries where
# THIRD-PARTY-NOTICES.txt says they are
# shellcheck disable=SC2016 # the command is the container's
expect 0 "the licenses and the SBOMs are in the image" \
    docker run --rm --user "$user" --entrypoint "" "$image" \
    sh -c 'grep -q "Mozilla Public License" /licenses/LICENSE && grep -q "libraries:" /licenses/THIRD-PARTY-NOTICES.txt && test -r /licenses/licenses/Apache-2.0.txt && test -r /licenses/licenses/EPL-2.0.txt && test -r /licenses/bom.json && test -r /licenses/bom-npm.json && ls /app/lib/Saxon-HE-*.jar'

if [ "$variant" = slim ]; then
    # shellcheck disable=SC2016 # the variable is the container's
    expect 0 "the slim image holds no validator" \
        docker run --rm --entrypoint "" "$image" sh -c 'test ! -e /opt/validator/validator_cli.jar && test -z "${WORKBENCH_VALIDATION_VALIDATORJAR:-}" && test -z "${VALIDATOR_JAR:-}"'
else
    # shellcheck disable=SC2016 # the variable is the container's
    expect 0 "the validator image has the jar, its license and its notice" \
        docker run --rm --user "$user" --entrypoint "" "$image" \
        sh -c 'test -r "$WORKBENCH_VALIDATION_VALIDATORJAR" && test -r /opt/validator/LICENSE.txt && test -r /licenses/HL7-VALIDATOR.txt'
fi

# --- the first start: an empty workspace, a random token, the checks of ADR-0031 ---------------------------------------------
volume empty
main="workbench-smoke-main-$$"
start "$main" empty
link "$main"
case "$token" in
    *[!0-9a-f]* | "") fail "the token of the link is not 48 hex characters: '$token'" ;;
esac
[ "${#token}" -eq 48 ] || fail "the token of the link is not 48 hex characters: '$token'"
ok "the log has the link with a random token of 48 hex characters"

expect_status 401 "without the token the page is refused" "$base/"
expect_status 401 "without the token the API is refused" "$base/api/v1/workbench"
expect_status 401 "with a wrong token the API is refused" -H "Cookie: workbench-token=0000000000000000" "$base/api/v1/workbench"
cookie=$(curl -s -m 20 -D - -o /dev/null "$base/?token=$token" | tr -d '\r')
printf '%s\n' "$cookie" | grep -q '^HTTP/[0-9.]* 302' || fail "the link of the log is not answered with a redirect: $cookie"
printf '%s\n' "$cookie" | grep -i '^set-cookie: workbench-token=' | grep -qi 'httponly' || fail "the link sets no HttpOnly cookie: $cookie"
printf '%s\n' "$cookie" | grep -i '^set-cookie: workbench-token=' | grep -qi 'samesite=strict' || fail "the cookie is not SameSite=Strict: $cookie"
ok "the link sets an HttpOnly, SameSite=Strict cookie"
expect_status 200 "with the cookie the API answers" -H "$auth" "$base/api/v1/workbench"
page=$(curl -s -m 20 -D - -o /dev/null -H "$auth" "$base/" | tr -d '\r')
printf '%s\n' "$page" | grep '^HTTP/[0-9.]* 200' >/dev/null || fail "the page is not served with the cookie: $page"
csp=$(printf '%s\n' "$page" | grep -i '^content-security-policy:') || fail "the page has no CSP: $page"
printf '%s\n' "$csp" | grep -q "style-src 'self' 'nonce-[A-Za-z0-9+/=]\{8,\}'" || fail "the CSP has no nonce: $csp"
printf '%s\n' "$csp" | grep -q "unsafe-inline" && fail "the CSP of the page has unsafe-inline: $csp"
ok "the page is served with a CSP with a nonce"
expect_status 403 "a foreign Host is refused" -H "$auth" -H "Host: 192.168.1.20:8100" "$base/api/v1/workbench"
expect_status 403 "a foreign Origin is refused" -H "$auth" -H "Origin: http://evil.example" "$base/api/v1/workbench"

wait_for 60 "the container becomes healthy" healthy "$main"
ok "the health check turns healthy (any HTTP status line of the server counts)"
[ "$(api servers)" = "[]" ] || fail "an empty workspace has servers: $(api servers)"
ok "an empty workspace works: no servers, no error"
if [ "$variant" = slim ]; then
    api validators | grep -q '"mode":"managed"' && fail "the slim image has a managed validator: $(api validators)"
    ok "the slim image has no managed validator"
else
    api validators | grep -q '"mode":"managed"' || fail "the validator image has no managed validator: $(api validators)"
    ok "the validator image has the managed validator"
fi
stops_in_time "$main"

# --- a given token, and the validator variable of the runner -----------------------------------------------------------------
volume token
given="workbench-smoke-token-$$"
start "$given" token -e WORKBENCH_TOKEN="smoke-token-$$.x" -e WORKBENCH_VALIDATION_VALIDATORJAR= \
    -e VALIDATOR_JAR=/mounted/validator_cli.jar
link "$given"
[ "$token" = "smoke-token-$$.x" ] || fail "WORKBENCH_TOKEN is not used: the link has '$token'"
expect_status 200 "the given token is the one that works" -H "$auth" "$base/api/v1/workbench"
expect_status 401 "another token does not" -H "Cookie: workbench-token=0123456789abcdef0123456789abcdef0123456789abcdef" "$base/api/v1/workbench"
api validators | grep -q '"mode":"managed"' || fail "VALIDATOR_JAR is not mapped to the managed validator: $(api validators)"
ok "VALIDATOR_JAR names the managed validator when WORKBENCH_VALIDATION_VALIDATORJAR is not set"
docker rm -f "$given" >/dev/null
expect 1 "a token that is too short is refused by the application" \
    docker run --rm --user "$user" -e WORKBENCH_TOKEN=short "$image"

# --- seeding: an empty workspace once, never one that has its file -------------------------------------------------------------
volume seed
volume seeded
volume mine
in_volume seed 'mkdir -p /v/.workbench /v/suite && printf "%s\n" "servers:" "  - id: from-seed" "    name: From the seed" "    baseUrl: http://seed.example/fhir" > /v/.workbench/workbench.yml && echo seeded > /v/Seeded.txt && chmod -R a+rX /v'
in_volume mine 'mkdir -p /v/.workbench && printf "%s\n" "servers:" "  - id: mine" "    name: Already here" "    baseUrl: http://mine.example/fhir" > /v/.workbench/workbench.yml && chmod -R a+rwX /v'
seed="-v workbench-smoke-seed-$$:/seed:ro -e WORKBENCH_SEED=/seed"

seeded="workbench-smoke-seeded-$$"
# shellcheck disable=SC2086 # $seed is four words on purpose
start "$seeded" seeded $seed
link "$seeded"
api servers | grep -q '"id":"from-seed"' || fail "the empty workspace was not seeded: $(api servers)"
docker exec "$seeded" test -f /workspace/Seeded.txt || fail "the files of the seed are not in the workspace"
ok "an empty workspace is filled from WORKBENCH_SEED"
docker exec "$seeded" rm /workspace/Seeded.txt
docker rm -f "$seeded" >/dev/null

again="workbench-smoke-again-$$"
# shellcheck disable=SC2086
start "$again" seeded $seed
link "$again"
api servers | grep -q '"id":"from-seed"' || fail "the seeded workspace lost its file: $(api servers)"
docker exec "$again" test ! -e /workspace/Seeded.txt || fail "the seed was copied into a workspace that has its file"
ok "a workspace that was seeded is not seeded again"
docker rm -f "$again" >/dev/null

own="workbench-smoke-mine-$$"
# shellcheck disable=SC2086
start "$own" mine $seed
link "$own"
api servers | grep -q '"id":"mine"' || fail "the workspace with its own file lost it: $(api servers)"
api servers | grep -q '"id":"from-seed"' && fail "the seed was copied over an existing workbench.yml: $(api servers)"
docker exec "$own" test ! -e /workspace/Seeded.txt || fail "the seed was copied into a workspace with its own workbench.yml"
ok "a workspace with its own workbench.yml is never seeded"
docker rm -f "$own" >/dev/null
expect 1 "a seed that is not a folder is refused" \
    docker run --rm --user "$user" -e WORKBENCH_SEED=/does-not-exist "$image"

[ "$variant" = slim ] && exit 0

# --- the validator image: the negative control is red, so the validator ran ------------------------------------------------------
hapi="workbench-smoke-hapi-$$"
hapi_image="hapiproject/hapi:$(sed -n 's/^ *image: hapiproject\/hapi:\(.*\)$/\1/p' "$repo/docker-compose.yml")"
docker network create "$net" >/dev/null
containers="$containers $hapi"
docker run -d --name "$hapi" --network "$net" -p 127.0.0.1::8080 \
    -e hapi.fhir.fhir_version=R4 \
    -e hapi.fhir.enforce_referential_integrity_on_write=false \
    -e hapi.fhir.enforce_referential_integrity_on_delete=false \
    -e hapi.fhir.allow_multiple_delete=true \
    "$hapi_image" >/dev/null
echo "starting HAPI FHIR ($hapi_image)"

volume run
tar -C "$repo" -cf - testdata/r4 | docker run --rm -i --user root -v "workbench-smoke-run-$$:/workspace" --entrypoint "" "$image" \
    sh -c 'tar -xf - -C /workspace && chmod -R a+rwX /workspace'
docker run --rm --user root -v "workbench-smoke-run-$$:/workspace" --entrypoint "" "$image" sh -c "mkdir -p /workspace/.workbench && printf '%s\n' \
    'servers:' '  - id: hapi' '    name: HAPI R4 (smoke test)' '    baseUrl: http://$hapi:8080/fhir' '    fhirVersion: R4' \
    'suites:' '  - name: at-core-r4' '    path: testdata/r4' '    fhirVersion: R4' '    server: hapi' > /workspace/.workbench/workbench.yml \
    && chmod -R a+rwX /workspace"
runner="workbench-smoke-run-$$"
start "$runner" run --network "$net"
link "$runner"

# the workbench reaches HAPI by its name on the network; the test waits for it on the published port
hapi_port=$(docker port "$hapi" 8080/tcp | head -n 1 | sed 's/.*://')
wait_for 240 "HAPI FHIR answers on /fhir/metadata" curl -fsS -o /dev/null "http://127.0.0.1:$hapi_port/fhir/metadata"
ok "HAPI FHIR answers"

# run <TestScript globs as JSON strings> → sets outcome: the run through the REST API, waited for
run() {
    body="{\"suites\":[\"at-core-r4\"],\"mode\":\"run\",\"testScripts\":[$1],\"tests\":[],\"options\":{},\"secrets\":{}}"
    # the first run of a start loads the validator and, on a cold package cache, downloads the FHIR packages before it answers
    answer=$(curl -sS -m 600 -H "$auth" -H 'Content-Type: application/json' -d "$body" "$base/api/v1/runs") || fail "the run was not started: $answer"
    id=$(printf '%s' "$answer" | grep -o '"id":"run_[0-9_-]*"' | head -n 1 | cut -d'"' -f4)
    [ -n "$id" ] || fail "no run started: $answer"
    waited=0
    while :; do
        view=$(api "runs/$id" || true)
        state=$(printf '%s' "$view" | grep -o '"state":"[a-z]*"' | head -n 1 | cut -d'"' -f4)
        case "$state" in finished | stopped | failed | incomplete) break ;; esac
        waited=$((waited + 5))
        [ "$waited" -le 900 ] || fail "$id did not end within 15 minutes (the first validation downloads the FHIR packages)"
        sleep 5
    done
    outcome=$(printf '%s' "$view" | grep -o '"outcome":"[a-z]*"' | head -n 1 | cut -d'"' -f4)
    echo "run $id: $state, $outcome"
}

run '"*Create","*Update"'
[ "$state" = finished ] && [ "$outcome" = pass ] || fail "AT Core R4 create and update with profile validation: $state, $outcome; expected finished, pass: $view"
ok "AT Core R4 create and update with profile validation pass"
run '"*Negative*"'
[ "$state" = finished ] && [ "$outcome" = fail ] || fail "the negative control: $state, $outcome; expected finished, fail (a pass means the validator did not run): $view"
ok "the negative control fails (so the validator ran)"
stops_in_time "$runner"

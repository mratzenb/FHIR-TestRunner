#!/usr/bin/env bash
# The workbench demo (docs/wiki/workbench.md): HAPI FHIR R4 and R5 with the AT Core profiles, and the workbench on this
# repository as its workspace (.workbench/workbench.yml has the servers and suites).
#
#   workbench-demo/demo.sh hapi        start HAPI R4 (:8090) and R5 (:8091) with AT Core, wait until they answer
#   workbench-demo/demo.sh workbench   start the workbench (:8100) with the HL7 validator; prints the link to open
#   workbench-demo/demo.sh down        stop and forget the HAPI servers (their data is in memory)
#   workbench-demo/demo.sh check       what is missing on this machine
#
# Needs: Docker, Java 25, `mvn -DskipTests package` once, and validator_cli.jar in the repository root (docs/validation.md).
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
compose=(docker compose -f "$root/testrunner-server-lab/docker-compose.yml")
jar="$root/testrunner-workbench-web/target/testrunner-workbench-web-0.1.0-SNAPSHOT-exec.jar"
validator="${VALIDATOR_JAR:-$root/validator_cli.jar}"
port="${WORKBENCH_PORT:-8100}"

missing() {
  local problems=0
  command -v docker >/dev/null || { echo "missing: docker (HAPI runs in containers)"; problems=1; }
  if command -v java >/dev/null; then
    local major
    major="$(java -version 2>&1 | sed -n '1s/.*version "\([0-9]*\).*/\1/p')"
    [ "${major:-0}" -ge 25 ] || { echo "wrong java: version ${major:-unknown} is first on the PATH, the workbench needs 25 or newer"; problems=1; }
  else
    echo "missing: java (25 or newer)"; problems=1
  fi
  [ -f "$jar" ] || { echo "missing: $jar  (run: mvn -DskipTests package)"; problems=1; }
  [ -f "$validator" ] || { echo "missing: $validator  (download it: docs/validation.md; without it nothing is validated)"; problems=1; }
  return "$problems"
}

wait_for() {
  local name="$1" url="$2"
  for _ in $(seq 1 90); do
    if curl -fs -o /dev/null "$url/metadata"; then echo "$name answers at $url"; return 0; fi
    sleep 2
  done
  echo "$name did not answer at $url within 3 minutes: ${compose[*]} logs" >&2
  return 1
}

case "${1:-}" in
  hapi)
    "${compose[@]}" up -d hapi hapi-r5
    wait_for "HAPI R4" "http://localhost:${LAB_HAPI_PORT:-8090}/fhir"
    wait_for "HAPI R5" "http://localhost:${LAB_HAPI_R5_PORT:-8091}/fhir"
    ;;
  workbench)
    missing
    cd "$root"
    token="${WORKBENCH_TOKEN:-$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')}"
    echo "Open http://127.0.0.1:$port/?token=$token"
    exec java -jar "$jar" --workspace="$root" --server.port="$port" --workbench.token="$token" \
      --workbench.validation.validator-jar="$validator"
    ;;
  down)
    "${compose[@]}" down -v
    ;;
  check)
    missing && echo "everything is there"
    for url in "http://localhost:8090/fhir" "http://localhost:8091/fhir"; do
      if curl -fs -o /dev/null "$url/metadata"; then echo "answers: $url"; else echo "does not answer: $url (workbench-demo/demo.sh hapi)"; fi
    done
    ;;
  *)
    sed -n '2,11p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
    exit 1
    ;;
esac

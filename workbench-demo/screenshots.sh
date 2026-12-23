#!/usr/bin/env bash
# Makes the screenshots of docs/wiki/workbench.md again, against the real thing: fresh HAPI R4 and R5 servers with the AT Core
# profiles, a copy of the demo workspace, the workbench with the HL7 validator, and a browser (WorkbenchDocsIT) that does what
# the page tells a person to do. A step that no longer works fails here – the page and the workbench stay in step.
#
#   workbench-demo/screenshots.sh                 # chrome, the one installed here
#   WORKBENCH_E2E_BROWSER=chromium workbench-demo/screenshots.sh     # Playwright's own (downloaded once)
#   MVN=/path/to/apache-maven-3.9/bin/mvn workbench-demo/screenshots.sh   # a Maven that is not on the PATH
#
# The copy of the workspace is at a neutral path (/tmp/workshop), so no path of a person's machine is in a picture. It takes
# about three minutes; the HAPI servers are reset first (their data is in memory), and what the tour writes (the bound IG, the
# generated TestScript) is written to the copy, never to this repository.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
workspace="${WORKSHOP_WORKSPACE:-/tmp/workshop}"
port="${WORKBENCH_DOCS_PORT:-18101}"
out="$root/docs/wiki/images/workbench"
jar="$root/testrunner-workbench-web/target/testrunner-workbench-web-0.1.0-SNAPSHOT-exec.jar"
validator="${VALIDATOR_JAR:-$root/validator_cli.jar}"
token="docs-$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')"   # od reads what it needs: no SIGPIPE under pipefail

"$root/workbench-demo/demo.sh" check
curl -fs -o /dev/null "http://127.0.0.1:$port/" 2>/dev/null && { echo "something already answers on port $port"; exit 1; } || true

echo "== fresh HAPI servers"
"$root/workbench-demo/demo.sh" down
"$root/workbench-demo/demo.sh" hapi

echo "== the demo workspace, copied to $workspace"
rm -rf "$workspace"
mkdir -p "$workspace/.workbench"
cp -R "$root/testdata" "$root/workbench-demo" "$workspace/"
cp "$root/.workbench/workbench.yml" "$workspace/.workbench/"

echo "== the workbench on port $port"
java -jar "$jar" --workspace="$workspace" --server.port="$port" --workbench.token="$token" \
  --workbench.validation.validator-jar="$validator" > "$workspace/workbench.log" 2>&1 &
workbench=$!
trap 'kill "$workbench" 2>/dev/null || true' EXIT
for _ in $(seq 1 60); do
  # any answer will do: without the token it is a 401
  curl -s -o /dev/null "http://127.0.0.1:$port/" && break
  kill -0 "$workbench" 2>/dev/null || { echo "the workbench did not start: $workspace/workbench.log"; exit 1; }
  sleep 1
done

echo "== the tour, in a browser"
rm -rf "$out"
mkdir -p "$out"
cd "$root"
WORKBENCH_DOCS_LINK="http://127.0.0.1:$port/?token=$token" WORKBENCH_DOCS_OUT="$out" WORKBENCH_DOCS_WORKSPACE="$workspace" \
  "${MVN:-mvn}" -B -ntp -pl testrunner-workbench-e2e -am verify -Dfrontend.skip=true \
  -Dworkbench.e2e.browser="${WORKBENCH_E2E_BROWSER:-chrome}" \
  -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Dit.test=WorkbenchDocsIT -Dfailsafe.failIfNoSpecifiedTests=false

echo "== done: $(ls "$out" | wc -l | tr -d ' ') pictures in $out"
echo "   the HAPI servers are still up (workbench-demo/demo.sh down stops them)"

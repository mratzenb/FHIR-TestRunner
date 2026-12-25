# The workbench demo

HAPI FHIR R4 and R5 with the HL7 Austria **AT Core** profiles, and the workbench with the AT Core TestScripts as its workspace – for trying the workbench and for a workshop.
New to testing? Start with [Testing a FHIR server](../docs/wiki/fhir-testing.md): the idea on one page, and a first exercise in the workbench.
The guided tour, with screenshots and the script of a workshop, is [docs/wiki/workbench.md](../docs/wiki/workbench.md).

**With Docker, nothing else is needed** – published images, one file ([ADR-0040](../docs/adr/0040-workbench-container-image.md)); the link to open is in the log:

```sh
docker compose up                       # in this folder, or with the file downloaded; ~1-2 minutes the first time, the Docker VM needs about 6 GB
docker compose down -v                  # stop, and forget the workspace and the servers' data
```

The FHIR packages of the validator are in the image: after `docker compose pull` the demo runs without the internet.

**From a clone, with the jar of the working tree** (for developers of the workbench):

```sh
mvn -DskipTests package                 # once
workbench-demo/demo.sh check            # what is missing on this machine
workbench-demo/demo.sh hapi             # HAPI R4 :8090 and R5 :8091, AT Core installed
workbench-demo/demo.sh workbench        # the workbench :8100 – open the link it prints
workbench-demo/demo.sh down             # stop the servers, forget their data
```

| | |
|---|---|
| `docker-compose.yml` | the demo for Docker: `pack`, `hapi`, `hapi-r5`, `ready`, `workbench`; published images only, the port on the loopback of the host only |
| `Dockerfile`, `Dockerfile.dockerignore` | the demo image: the workbench with the validator, plus the FHIR packages it needs, `testdata/` and the workspace seed (build context: the repository root; `docker build -f workbench-demo/Dockerfile .`) |
| `workspace/.workbench/workbench.yml` | the workspace seed of the demo image: the servers of the compose network (`http://hapi:8080/fhir`, `http://hapi-r5:8080/fhir`); it differs from the repository's own file in these addresses only – a test checks it |
| `docker/pack-at-core` | packs the AT Core profiles into the IG packages that HAPI installs at its start (the first service of the compose file) |
| `docker/fill-package-cache` | fills the package cache of the demo image when it is built, and proves without a network that nothing is missing |
| `demo.sh` | starts and stops the servers (the compose file of the [server lab](../docs/wiki/server-lab.md)) and the workbench from the working tree |
| `screenshots.sh` | makes the pictures of the tour again, from a clean start (`WorkbenchDocsIT`) |
| `first-failure/` | a small TestScript with two mistakes on purpose, for the exercise of [Testing a FHIR server](../docs/wiki/fhir-testing.md#your-first-failure) |
| `workshop-r4/` | an empty suite: what you generate or write in the workshop is saved here |
| [`../.workbench/workbench.yml`](../.workbench/workbench.yml) | the servers, IG entries and suites of the demo for a run on the host (`localhost`; the workspace is the repository root) |
| [`../config/lab.yml`](../config/lab.yml), [`lab-negative-control.yml`](../config/lab-negative-control.yml) | the same suites for the command line |

What the workbench writes while it runs (`runs/`, `.workbench/explore/`, `.workbench/drafts/`) is git-ignored; to start over see *Reset between two sessions* in the tour.

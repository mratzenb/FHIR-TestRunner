# The workbench demo

HAPI FHIR R4 and R5 with the HL7 Austria **AT Core** profiles, and the workbench on this repository as its workspace – for trying the workbench and for a workshop.
The guided tour, with screenshots and the script of a workshop, is [docs/wiki/workbench.md](../docs/wiki/workbench.md).

```sh
mvn -DskipTests package                 # once
workbench-demo/demo.sh check            # what is missing on this machine
workbench-demo/demo.sh hapi             # HAPI R4 :8090 and R5 :8091, AT Core installed
workbench-demo/demo.sh workbench        # the workbench :8100 – open the link it prints
workbench-demo/demo.sh down             # stop the servers, forget their data
```

| | |
|---|---|
| `demo.sh` | starts and stops the servers (the compose file of the [server lab](../docs/wiki/server-lab.md)) and the workbench |
| `screenshots.sh` | makes the pictures of the tour again, from a clean start (`WorkbenchDocsIT`) |
| `workshop-r4/` | an empty suite: what you generate or write in the workshop is saved here |
| [`../.workbench/workbench.yml`](../.workbench/workbench.yml) | the servers, IG entries and suites of the demo (the workspace is the repository root) |
| [`../config/lab.yml`](../config/lab.yml), [`lab-negative-control.yml`](../config/lab-negative-control.yml) | the same suites for the command line |

What the workbench writes while it runs (`runs/`, `.workbench/explore/`, `.workbench/drafts/`) is git-ignored; to start over see *Reset between two sessions* in the tour.

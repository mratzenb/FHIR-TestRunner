# Next steps

[Home](README.md) › Next steps

What is open and worth doing. When something here is done, delete it: what changed is in the
[CHANGELOG](../../CHANGELOG.md), why it is that way in an [ADR](../adr/README.md).

## Planned

| What | State |
|---|---|
| **TestPlan** (F11): run FHIR `TestPlan` resources (R5 and later), report per plan and case | [planned](testplan-plan.md), not started. First decide [D1–D6](testplan-plan.md#open-decisions) |
| **Releases**: Conventional Commits, a generated CHANGELOG, versions, a release script | [planned](release-plan.md), not started. First the [open decisions](release-plan.md#open-decisions) |
| **FHIR R6** (F10) | waits for a HAPI release with `hapi-fhir-structures-r6`, then [the recipe](../fhir-versions.md#adding-r6) |

## Smaller things

* **Protect `main`** in the settings of the repository: a pull request with green checks before a merge. The
  [release plan](release-plan.md#part-1-conventional-commits-on-the-pr-pipeline) needs it too.
* **Workbench, accessibility**: every field has a name (`labels.test.ts`), but no scan (`axe`) runs in the
  [browser tests](modules/testrunner-workbench-e2e.md).
* **Workbench, history**: paging (the newest 200 folders are listed), and the events of runs of an earlier start
  ([ADR-0030](../adr/0030-workbench-api-and-live-events.md)).
* **Workbench, fixtures**: a link from a failed `autocreate` to its fixture, and renaming a fixture together with its
  references ([ADR-0038](../adr/0038-fixture-management-in-the-workbench.md)).
* **Workbench, configuration**: import and export of a runner configuration
  ([ADR-0032](../adr/0032-workspace-and-server-configuration.md)).
* **Workbench, generators**: an adapter for an external generator, once its API is known
  ([ADR-0037](../adr/0037-external-generators.md)); generation from a profile.
* **Workbench, container**: an offline demo and what else [ADR-0040](../adr/0040-workbench-container-image.md#not-done-and-open)
  lists.

## Not planned

What the runner does not do on purpose, and why, is in
[architecture.md › Open points](../architecture.md#open-points).

## Reviews

* [Architecture review of 2026-11](review-2026-11.md) – defects, findings and features D1 to F11, all done but F10 and F11.

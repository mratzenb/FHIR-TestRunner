# FHIR TestScript Runner

Runs FHIR TestScripts (R4, R5) against a FHIR server. Java 25, Maven multi-module; the workbench is a local web application on
top of it. Load the skill `testrunner-overview` first: it says where things are and which skill to load next.

## Rules for every change

**Behaviour**

* `fail` means checked and wrong, `error` means it could not be checked. Nothing that was not checked is a pass.
* Teardown and autodelete always run. What is wrong with a TestScript is reported before anything is sent.
* No global state: run state is in `RunContext`, results are immutable records ([ADR-0004](docs/adr/0004-no-global-state.md)).

**Code**

* Import classes, do not write their full name in the code. No unused imports. (`SourceStyleTest`)
* The public API says where null is allowed: `@Nonnull` or `@Nullable` of `jakarta.annotation` on every reference type, `Optional`
  for a returned value that may be absent, never for a parameter or a component. Internal classes have no annotations.
  (`ArchitectureTest`, [ADR-0017](docs/adr/0017-nullness.md))
* The core uses no Spring and no HAPI, and other modules use only its public API. A new type of that API is added to the lists
  in `ArchitectureTest` and `WorkbenchArchitectureTest` on purpose.
* A compiler warning fails the build. Fix it, or suppress it with a reason.

**Tests**

* JUnit 5 and AssertJ. The name of a test says what happens, e.g.
  `crashedServerFallsBackToOneProcessPerValidationAndIsNotRestarted`.
* Order threads with latches that have a time limit, never with `sleep` or a delay.
* `mvn -B verify` must pass. Tests that need Docker, a browser or the real validator are skipped without them: read the
  `Skipped:` count before you say that something was tested.

**Documentation**

* A change of behaviour changes the page in `docs/`, the ADR, the matching skill and the `CHANGELOG.md` in the same commit.
* `docs/` explains, a skill says what is needed to work here and links to `docs/` for the rest. A `SKILL.md` has at most
  10,000 characters and is about what every task of its topic needs; the rest is in `references/` next to it, linked from the skill.
* Do not write down what changes by itself: numbers of tests, times, versions. Name the place that has them. No paths of one
  machine. (`DocumentationTest` checks links, names, paths, versions and the size of a skill.)

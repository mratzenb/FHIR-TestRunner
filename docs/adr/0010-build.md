# ADR-0010: Maven build

## Decision
* Maven (Artifactory mirrors), parent `at.hl7.testing:testrunner-parent`, Java 25 (`maven.compiler.release`).
* **Versions only in properties**: third-party libraries come from two imported BOMs whose versions are properties
  (`spring-boot.version`, `hapi-fhir.version`); the few artefacts not covered by them (`hapi-fhir-caching-caffeine`,
  `archunit-junit5`) are managed once in the parent with a property. Plugin versions are properties too. Module
  POMs declare no versions.
* `maven-enforcer-plugin` requires Java ≥ 25 and Maven ≥ 3.9, and allows `testrunner-test-support` only in test
  scope (`bannedDependencies`, [ADR-0009](0009-testing.md)).
* The app module builds a plain jar (library) and `testrunner-app-<version>-exec.jar` (Spring Boot executable,
  classifier `exec`), so failsafe tests and library users use plain classes.
* A CycloneDX SBOM of the executable jar (`testrunner-app/target/bom.json`), the license of the runner in every jar and
  `THIRD-PARTY-NOTICES.txt` in the executable jar ([ADR-0020](0020-published-images.md)), and Dependabot pull requests for
  dependency, plugin and GitHub Actions updates; major Spring Boot and HAPI FHIR upgrades stay manual.
* Coverage with JaCoCo: the agent runs in every module's unit and integration tests, `testrunner-app` aggregates one
  report at `verify`. A report, not a gate: thresholds would reward tests written for the number.
* `-Xlint:all` without warnings, enforced: the compiler plugin sets `failOnWarning` (`-Werror`), so a warning fails
  the build instead of relying on a convention.
* `--limit-modules java.se` for main and test code: the compiler sees only Java SE, so `com.sun.*`, `sun.*` and other
  `jdk.*` APIs do not compile (they may be missing or change in other JDKs). Jetty serves HTTP in tests.
* `testrunner-test-support` is published as test-jar (classifier `tests`); its type and classifier are part of the
  parent's `dependencyManagement` entry ([ADR-0009](0009-testing.md)).

## Consequences
* Upgrading Spring Boot or HAPI is a one-property change; BOM alignment keeps Jackson, SLF4J, JUnit consistent.
* Build: `mvn verify` (tests + ITs), `mvn -DskipTests package` for the jar.

## Update 2026-12 (proposed with [ADR-0029](0029-workbench-modules-and-layering.md)): an npm project in one module
The workbench's front end (`testrunner-workbench-ui`) is an npm project built by Maven. The rules above hold for it, in these forms;
they apply once that module exists and to no other module:
* **The build stays `mvn verify`.** `frontend-maven-plugin` installs a Node version pinned in a property of the root POM, runs
  `npm ci --ignore-scripts` and the module's build and tests, and writes into `META-INF/resources/`. The Node download root and the
  npm registry are properties, for the Artifactory mirrors. The plugin's version is a property like every plugin's.
* **Dependabot** gets an `npm` entry for `/testrunner-workbench-ui` on the committed lockfile, with groups; the plugin joins the group
  `maven-plugins`. Major versions of Lit, CodeMirror and Vite are a decision of their own, like Spring Boot and HAPI. The Node
  version is raised by hand.
* **An SBOM per shipped artifact**: the one of the app as before, and one for the workbench's executable jar from two parts – the Java
  libraries (`cyclonedx-maven-plugin`) and the production dependencies of the front end (`@cyclonedx/cyclonedx-npm --omit dev`).
* Nothing else changes: no other module uses Node, and the CLI application and its images have no front-end build.

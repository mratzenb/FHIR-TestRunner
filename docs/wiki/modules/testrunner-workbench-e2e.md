# testrunner-workbench-e2e

[Home](../README.md) › [Modules](README.md) › testrunner-workbench-e2e

The workbench **in a real browser** ([ADR-0039](../../adr/0039-browser-tests-of-the-workbench.md)): [Playwright for Java](https://playwright.dev/java/) drives
Chromium (or the installed Chrome) through what a person does – the link with the token, exploring a server, pasting and saving a TestScript, fixtures, validators,
generating from an exchange – against the application started in the test's JVM, with the test doubles of [test-support](testrunner-test-support.md) behind it.
Test code only (`src/test/java`, like the [server lab](testrunner-server-lab.md)); nothing depends on it, nothing is shipped. Package `at.hl7.testing.runner.workbench.e2e`.

## Run it

The module is **part of every build** (so it is in your IDE project and compiles with every change; the 230 MB driver bundle of Playwright is downloaded once with the other dependencies), but its **tests run only
when asked** – otherwise every test is *skipped*, with the reason in the report. Any of these asks:

| Switch | |
|---|---|
| `-Pe2e` | the Maven profile: `mvn -Pe2e verify` |
| `-Pfull` | **every test there is** in one command: these browser tests and `RealValidatorIT` ([build and test](../build-and-test.md#commands)) |
| `-Dworkbench.e2e=true` | the same, as a property – also for the VM options of an IDE run configuration |
| `WORKBENCH_E2E=true` | the same, as an environment variable – what the run configurations of the IDE set |
| `-Dworkbench.e2e.browser=` / `WORKBENCH_E2E_BROWSER` | `chromium` (default: Playwright's own, downloaded once to its cache), `chrome` or `msedge` (installed), `firefox`, `webkit` |
| `-Dworkbench.e2e.headed=true` / `WORKBENCH_E2E_HEADED=true` | show the window – to watch a test or to debug one |
| `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1` | Playwright downloads no browser (CI, with `chrome`) |

**From the command line** – the tests of this module only, in the Chrome that is installed here (about 40 s of tests after the build):

```sh
mvn -B -pl testrunner-workbench-e2e -am verify -Pe2e -Dworkbench.e2e.browser=chrome \
    -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false \
    -Dit.test='at.hl7.testing.runner.workbench.e2e.*IT' -Dfailsafe.failIfNoSpecifiedTests=false
```

The `-Dtest`/`-Dit.test` pair leaves the tests of the modules it builds on (`-am`) out; add `-Dfrontend.skip=true` when the front end has not changed (the bundle of the last build is reused). One test class:
`-Dit.test=FixturesIT`. A full `mvn verify` builds the module and skips its tests. To leave the module (and the download) out: `-pl '!testrunner-workbench-e2e'`.

**From the IDE** – the reason the module is in every build. After importing the Maven project (the front end must have been built once: `mvn -pl testrunner-workbench-ui compile`, which puts the bundle
into the module's `target/classes`), the run configurations of the folder *Browser tests* in `.run/` are there: **all tests**, **all tests in a visible Chrome window** (`WORKBENCH_E2E=true`, `WORKBENCH_E2E_BROWSER=chrome`,
`WORKBENCH_E2E_HEADED=true`) and **`mvn verify`** (with the profile). To run a single class or method with the gutter's play button, the run configuration needs the switch too – set it once for every JUnit run of
the project: *Run › Edit Configurations › Edit configuration templates › JUnit › Environment variables* `WORKBENCH_E2E=true`. A test that is *skipped* in the IDE with "browser tests are opt-in" means the switch is not set.

A **failed test** writes a trace and a screenshot to `target/e2e/<Class>.<method>.zip|png` (relative to the module: the working directory `$MODULE_WORKING_DIR$` of the run configurations). Open the trace with
`npx playwright show-trace <file>.zip` (every action, the DOM and the network at that moment) or by dropping it on trace.playwright.dev, which reads it in your browser. CI keeps them as the artifact `browser-traces`.

## What is in it

| Class | |
|---|---|
| `E2E` | whether the tests run and with which browser |
| `RunningWorkbench` | the application on a free port with a temporary workspace, a package registry (`FakePackageServer`), a FHIR server (`InMemoryFhirServer`, `Patient/pat-1`) and – on demand – a running validator (`FakeValidatorServer`); `api(...)` for what must exist before the page is opened (a suite, a server profile, a validator); one per run |
| `BrowserTest` | the base class: a fresh browser context and page per test, **and what every test is held to** – no violation of the content security policy, no uncaught exception, no console error; a failed request is not one. `open()`, `paste(editor, text)` (CodeMirror), `field(form, "Label")` (the input after a label), `takeViolations()`. Dialogs (`window.confirm`) are accepted and kept in `dialogs` |
| `Samples` | small R4 TestScripts and resources (none is AT Core) |
| `ShellIT` | the link and the token, a wrong or missing token, every page, the policy header, an injected script and handler that the browser refuses |
| `ServersAndExploreIT` | add and check a server, send a request, evaluate as you type; a credential that is no reference is refused and never repeated |
| `AuthorTestScriptsIT` | paste → check → add (the file is the text pasted); a TestScript a run would reject; a name that is no file name; delete; a read-only suite |
| `FixturesIT` | who uses a fixture, add, delete of a used one, "meant to be invalid" |
| `ValidatorsIT` | attach, the negative control (the fake validator is *not ready* – it validates nothing), invalid is marked and not written, valid is saved with the validator's answer |
| `GenerateFromExchangeIT` | a POST of the explorer → suggestions → generation → draft → saved to a suite → its check is `ok` |
| `WorkbenchDocsIT` | **not a test of the product**: makes the screenshots of [the workbench tour](../workbench.md) against a workbench that is already running, with HAPI R4 and R5 and the real validator (`WORKBENCH_DOCS_LINK`, `WORKBENCH_DOCS_OUT`; skipped without them) – `workbench-demo/screenshots.sh` runs it |
| `SeveralServersIT` | the page *Suites* maps the destinations of a TestScript to two servers (the preview warns while one is not mapped and names both when they are); the run sends each request to its own server |
| `GenerateFromCapabilityIT` | a CapabilityStatement pasted → generation → draft with a TestScript for the type and one for the server → saved to the suite |
| `StructuredEditIT` | a TestScript opened in *Operations and assertions*: a value changed, an assertion added, one the runner does not support says so, the saved file keeps what the runner ignores; XML is not editable |
| `RunsIT` | preview → start → live → result → an exchange, the report in a sandboxed frame, the effective configuration, the history; the selection and a check; a variable that is not set, given for one run and written nowhere; a run that is cancelled |

## Writing a test

```java
class MyIT extends BrowserTest {

    @Test
    void aTestScriptIsAdded() throws IOException {
        String suite = RunningWorkbench.unique("mine");
        Path folder = workbench.suite(suite, "R4");          // made through the API: not what is tested
        open("#/author/" + suite + "/testscripts");

        page.locator("wb-testscripts button.new").click();   // CSS pierces the open shadow roots of Lit
        paste(page.locator("wb-testscript-edit wb-editor"), text);
        assertThat(page.locator("wb-check-panel")).containsText("No problems");   // PlaywrightAssertions: retries
        page.locator("wb-testscript-edit button.save").click();

        assertThat(Files.readString(folder.resolve("Test_Scripts/TestScript-x.json"))).isEqualTo(text);   // AssertJ: the disk
    }
}
```

* **Assert with `PlaywrightAssertions.assertThat(locator)`** – it retries until the page has caught up. `locator.innerText()` right after a click is a race; two tests of the first version were.
  Both `assertThat`s are imported statically: Playwright's for locators and pages, AssertJ's for everything else.
* **No `sleep`.** Wait for something a person would see.
* **Unique names** (`RunningWorkbench.unique`): the application and its workspace are shared by all tests.
* **Scope a locator** to its component: `wb-testscripts section` is the list, the editor that opens beside it is another element in the same shadow root, and `tbody tr` of the outer
  element matches both. `.first()` where the page has two `wb-problem`.
* **A test that expects a violation or an error** calls `takeViolations()`, which returns and clears them (see `ShellIT`).
* **Keep it small.** The validation of one form field is a Vitest test; a browser test is a flow through several components, or something only a browser knows (the policy, the editor, events).
* **The classes and elements of the components are the hooks**, and they are not an API: when a refactor renames one, the test follows. Labels are not associated with their fields (a finding, see the ADR), so
  `field(...)` looks for the field *after* the label.

## Build

A test-scope dependency on `testrunner-workbench-web` (the application, with the bundle of `testrunner-workbench-ui` and the FHIR versions at run time), on the test-jar of `testrunner-test-support`, on
`com.microsoft.playwright:playwright` (`playwright.version` in the root POM) and on JUnit, AssertJ and Logback. The ITs run by failsafe, which is given `workbench.e2e` – the property of the root POM that the profiles `e2e` and `full` set to `true`. CI: the job `browser` of `.github/workflows/build.yml` (the Chrome of
`ubuntu-latest`).

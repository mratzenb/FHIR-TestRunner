# testrunner-workbench-e2e

[Home](../README.md) › [Modules](README.md) › testrunner-workbench-e2e

The workbench **in a real browser** ([ADR-0039](../../adr/0039-browser-tests-of-the-workbench.md)): [Playwright for Java](https://playwright.dev/java/) drives
Chromium (or the installed Chrome) through what a person does – the link with the token, exploring a server, pasting and saving a TestScript, fixtures, validators,
generating from an exchange – against the application started in the test's JVM, with the test doubles of [test-support](testrunner-test-support.md) behind it.
Test code only (`src/test/java`, like the [server lab](testrunner-server-lab.md)); nothing depends on it. Package `at.hl7.testing.runner.workbench.e2e`.

## Run it

It is **opt-in twice**: the module is in the Maven profile `e2e` (the driver bundle of Playwright is 230 MB, which a build without browser tests must not download), and the tests
run only when asked.

```sh
# the whole thing, in the Chrome that is installed here (nothing to download); about 40 s of tests after the build
mvn -B -Pe2e -pl testrunner-workbench-e2e -am verify -Dworkbench.e2e=true -Dworkbench.e2e.browser=chrome \
    -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false \
    -Dit.test='at.hl7.testing.runner.workbench.e2e.*IT' -Dfailsafe.failIfNoSpecifiedTests=false
```

The `-Dtest`/`-Dit.test` pair leaves the tests of the modules it builds on (`-am`) out; add `-Dfrontend.skip=true` when the front end has not changed (the bundle of the last build is reused).
One test class: `-Dit.test=FixturesIT`. Without `-Dworkbench.e2e=true` every test is *skipped* with that reason.

| Switch | |
|---|---|
| `-Dworkbench.e2e=true` or `WORKBENCH_E2E=true` | run the tests |
| `-Dworkbench.e2e.browser=` | `chromium` (default: Playwright's own, downloaded once to its cache), `chrome` or `msedge` (installed), `firefox`, `webkit` |
| `-Dworkbench.e2e.headed=true` | show the window – to watch a test or to debug one |
| `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1` | Playwright downloads no browser (CI, with `chrome`) |

In IntelliJ, enable the profile `e2e` in the Maven tool window, and add `-Dworkbench.e2e=true` to the VM options of the run configuration.

A **failed test** writes a trace and a screenshot to `target/e2e/<Class>.<method>.zip|png`. Open the trace with `npx playwright show-trace <file>.zip` (every action, the DOM and
the network at that moment) or by dropping it on trace.playwright.dev, which reads it in your browser. CI keeps them as the artifact `browser-traces`.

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
`com.microsoft.playwright:playwright` (`playwright.version` in the root POM) and on JUnit, AssertJ and Logback. The ITs run by failsafe. CI: the job `browser` of `.github/workflows/build.yml` (the Chrome of
`ubuntu-latest`).

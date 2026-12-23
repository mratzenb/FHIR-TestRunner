# ADR-0039: Browser tests of the workbench – Playwright for Java, in a module of its own, opt-in

**Status: proposed; implemented 2026-12.** Part of the [workbench vision](0028-workbench-vision-and-scope.md). Complements the front-end stack of
[ADR-0029](0029-workbench-modules-and-layering.md) and the security rules of [ADR-0031](0031-workbench-security.md), whose strict content security
policy is what only a browser can prove. Test levels in general: [ADR-0009](0009-testing.md) and the [testing skill](../../.claude/skills/testrunner-testing/SKILL.md).

## Context
The workbench has three levels of tests: the services (JUnit), the API over real HTTP (`ApiTest`, `AuthoringApiTest`, `OpenApiContractTest`), and the
front end in Vitest with jsdom. What none of them can see is **the whole thing in a browser**:

* jsdom has no content security policy. The page is served with a strict one (`script-src 'self'`, styles by nonce, no `eval`, ADR-0031), and the build
  checks the *bundle* for inline code ([`check-dist.mjs`](../wiki/modules/testrunner-workbench-ui.md#build)) – but whether the *running* page triggers a
  violation – a style CodeMirror inserts without the nonce, a handler a library adds – is a thing only a browser tells.
* the editor (CodeMirror) is stood in for in the component tests, so "paste a TestScript, see the check, save, find the file" has never run as one flow;
  server-sent events (a generation that is followed), shadow DOM, cookies set by a redirect, `window.confirm` – all behave differently in jsdom.
* P1 was verified once by hand with `puppeteer-core` and Chrome, P2 not at all ([ADR-0028](0028-workbench-vision-and-scope.md#update-2026-12-p2-author-is-implemented)).
  A manual check is not a test: the next change of a screen would not repeat it.

The front end is growing (about 5,400 lines of TypeScript in 51 files after P2, 30 components), and P3 adds live run views. A few tests of what a person
does, run in CI, are worth more now than later.

## Decision
* **Playwright for Java** (`com.microsoft.playwright:playwright`, Apache-2.0), driving Chromium – or the installed Chrome – through the pages. *Why Java and not
  `@playwright/test` in the front-end project:* the tests need what the Java side already has – `InMemoryFhirServer` for the FHIR server behind the explorer,
  `FakeValidatorServer` for an attached validator, `FakePackageServer` for the IG registry – and the application itself, started in the test's JVM. With the Node
  runner the doubles would have to be rewritten or started as processes, and `mvn verify` would run a second test harness with its own lifecycle. The cost is that
  the Java binding trails the Node one by a little and its documentation is thinner; the API is the same.
* **A module of its own, `testrunner-workbench-e2e`** – test code only (`src/test/java`), like the [server lab](0027-server-lab-module.md): nothing depends on it, it
  is not shipped, it adds no dependency to any other module. It depends on `testrunner-workbench-web` (the application and, with it, the front end and the FHIR
  versions) and on the test-jar of `testrunner-test-support`. Package `at.hl7.testing.runner.workbench.e2e`.
* **Opt-in twice.** The module is in the Maven profile **`e2e`**, not in `<modules>`: the driver bundle of Playwright is 230 MB, and a build that never runs a
  browser test must not download it (`mvn -Pe2e verify`). And the tests run only with `-Dworkbench.e2e=true` (or `WORKBENCH_E2E=true`), else every test is skipped with
  that reason – so a person who activates the profile in the IDE does not open a browser by surprise. `workbench.e2e.browser` chooses `chromium` (Playwright's own,
  downloaded once), `chrome` or `msedge` (the installed one: nothing to download – what CI uses), `firefox` or `webkit`; `workbench.e2e.headed=true` shows the window.
  CI has its own job (`browser` in `build.yml`), next to `real-validator`, and keeps the traces of a failed test.
* **The application runs in the test's JVM** on a free port with a temporary workspace, a package registry of its own and the same bundle, filters and policy as the
  executable jar (the bundle comes from `testrunner-workbench-ui`'s jar). One start for the whole run; the tests keep apart by the names they use. This is not a test
  of the *packaged* jar: that stays a smoke test by hand (`curl` against the printed link), as after any change of dependencies.
* **What a test does:** what must exist beforehand is made through the **API** (a suite, a server profile, an attached validator – `RunningWorkbench.api`), the flow
  under test is driven through the **page** as a person does it (click, type, paste), and the outcome is read from the **page and from the disk**: the file in the suite
  is the text that was pasted, nothing is written when a gate refuses, a read-only suite is untouched.
* **Every test is also a test of the policy.** A browser context records `securitypolicyviolation` events, uncaught exceptions and console errors (a *failed request* is
  not one: a test that expects a refusal sees it on the page); a test that ends with one fails, whatever it asserted. A test that provokes one asks for it
  (`takeViolations()`) – `ShellIT` does: it injects an inline script and an inline handler and expects the browser to refuse both.
* **The flows** (25 tests, about 40 s): the way in – the link with the token, a wrong or missing token, every page from the navigation, the policy header and what it refuses
  (`ShellIT`); servers and the explorer – add, check, send, evaluate as you type, a credential that is not a reference is refused and never repeated (`ServersAndExploreIT`);
  authoring – paste, check, add, a name that is no file name, a TestScript a run would reject, delete, a read-only suite (`AuthorTestScriptsIT`); fixtures – who uses each, add,
  delete of a used one, "meant to be invalid" with its reason (`FixturesIT`); validators – attach, the negative control, a TestScript called invalid is marked and not written
  (`ValidatorsIT`); an exchange becomes a draft that is saved to a suite and passes its check (`GenerateFromExchangeIT`).
* **How a test is written** (the rules are in the module's page and the testing skill): **web-first assertions** (`PlaywrightAssertions.assertThat(locator)…` retry; a plain
  `innerText()` read right after a click is a race – the first version of two tests was exactly that); **no `sleep`**; locators by the **CSS classes and elements** of the
  components (`wb-testscripts button.new`) – CSS selectors pierce the open shadow roots of Lit – and by role or text where that is what a person sees; a **small number** of
  tests per screen (a form field's validation is a Vitest test, not a browser test); no screenshots compared.

## Consequences
* The next change of a screen is checked in a real browser in CI, and the policy of ADR-0031 has a test that runs the page, not only the bundle.
* The tests depend on the **CSS classes and the structure** of the front end, which are not an API. A refactor of a component may mean a selector to change; if that
  becomes frequent, `data-testid` attributes are the answer, not more elaborate selectors.
* **A finding that the first tests made:** the forms put a `<label>` *next to* its field, not *for* it (no `for`/`id`, no wrapping). A screen reader cannot tell what the
  field is, and Playwright's `getByLabel` cannot find it – the tests use an adjacent-sibling selector (`BrowserTest.field`). Associating them is a small, separate change of the
  front end; it would also make the pages accessible.
* Costs: 230 MB once (Maven Central, cached), a browser on the machine or Playwright's download, 40 s of tests, a CI job. The dependency is in the root POM
  (`playwright.version`) and Dependabot raises it like any other.
* The Playwright version fixes the browser build it downloads; with `chrome` the installed browser is used and a newer Chrome is a possible source of a failure that is not
  the workbench's. The traces (`target/e2e/*.zip`, `npx playwright show-trace`) are how that is told apart.

## Alternatives rejected
* *`@playwright/test` (Node) in `testrunner-workbench-ui`* – the standard and best documented, with the nicest runner. It would need the application and every double as
  processes, a fixture protocol between them and Maven, and a second place where "the tests" live. Revisit if the doubles are ever needed less than the runner.
* *Cypress or Selenium* – Cypress runs in the page and has a poor story for several tabs, downloads and a strict CSP; Selenium has no auto-waiting, which is what makes
  browser tests flaky.
* *Keeping `puppeteer-core` by hand* – what P1 had: not repeated, not in CI.
* *More jsdom tests* – cheaper, and they stay the right place for logic and for each component's states; they cannot see the policy, the editor or the events.
* *The module in the default build with the tests skipped* – the build would download 230 MB on every fresh checkout to run nothing.

## Not done, and open
* **Firefox and WebKit** are supported by the switch and run by nobody; Chromium is where the CodeMirror and CSP behaviour was proven.
* **The `browser` job of CI has not run yet** (it uses the Chrome of `ubuntu-latest` and `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD`); the tests ran on macOS with the installed Chrome and with
  Playwright's Chromium, three times in a row without a failure.
* **The runs of P3** (live events of a run in a browser) will need a test of their own; the harness (`RunningWorkbench`, `BrowserTest`) is built for it.
* Visual regressions, accessibility checks (`axe`) and performance are not covered; an accessibility scan is the natural next use once the labels are associated.

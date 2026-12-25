package at.hl7.testing.runner.workbench.e2e;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.options.BoundingBox;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.assertions.PlaywrightAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/**
 * Makes the screenshots of the wiki page <i>The workbench</i> ({@code docs/wiki/workbench.md}) – and, because it drives the workbench
 * as a person does against a real HAPI FHIR server with the AT Core profiles, proves that the tour of the page works. It is not a
 * test of the product and runs only when it is pointed at a workbench that is already running:
 *
 * <ul>
 *   <li>{@code WORKBENCH_DOCS_LINK}: the link the workbench printed, with its token</li>
 *   <li>{@code WORKBENCH_DOCS_OUT}: the folder the PNG files are written to</li>
 * </ul>
 *
 * {@code workbench-demo/screenshots.sh} prepares all of it – the HAPI servers, a copy of the demo workspace at a neutral path, the
 * workbench – and runs this class; run by hand it only needs those two variables. The steps are numbered as the page tells them and
 * each is a test of its own that can run alone ({@code -Dit.test=WorkbenchDocsIT#explore}), but a later one may need what an earlier one
 * made in the workspace (the bound IG, the generated TestScript): run the class as a whole to make them all.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@EnabledIfEnvironmentVariable(named = "WORKBENCH_DOCS_LINK", matches = ".+")
class WorkbenchDocsIT {

    private static final String PATIENT_CREATE = "Patient-HL7ATCorePatientCreateTestExample.json";
    private static final String PATIENT_NON_CONFORMANT = "Patient-HL7ATCorePatientNonConformantTestExample.json";

    private static Playwright playwright;
    private static Browser browser;
    private static Path out;
    private static String link;
    private static Path workspaceCopy;

    private BrowserContext context;
    private Page page;

    @BeforeAll
    static void start() throws IOException {
        link = System.getenv("WORKBENCH_DOCS_LINK");
        out = Path.of(System.getenv().getOrDefault("WORKBENCH_DOCS_OUT", "target/docs-screenshots")).toAbsolutePath();
        Files.createDirectories(out);
        // where the demo's example instances are, to paste them as a person copies them from a file
        workspaceCopy = Path.of(System.getenv().getOrDefault("WORKBENCH_DOCS_WORKSPACE", "/tmp/workshop"));
        playwright = Playwright.create();
        BrowserType type = switch (E2E.browser()) {
            case "firefox" -> playwright.firefox();
            case "webkit" -> playwright.webkit();
            default -> playwright.chromium();
        };
        BrowserType.LaunchOptions options = new BrowserType.LaunchOptions().setHeadless(!E2E.headed());
        if (E2E.browser().equals("chrome") || E2E.browser().equals("msedge")) {
            options.setChannel(E2E.browser());
        }
        browser = type.launch(options);
    }

    @AfterAll
    static void stop() {
        browser.close();
        playwright.close();
    }

    @BeforeEach
    void page() {
        context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1180, 820).setLocale("en-US"));
        context.setDefaultTimeout(60_000);
        // a real validator starts on its first use, and a run against a real server takes seconds
        PlaywrightAssertions.setDefaultAssertionTimeout(90_000);
        page = context.newPage();
        page.navigate(link);
        page.locator("wb-app header strong").waitFor();
    }

    @AfterEach
    void close() {
        context.close();
    }

    // ---- helpers

    void open(String hash) {
        page.evaluate("hash => { window.location.hash = hash; }", hash);
    }

    /** The whole page as it is, from its top. */
    void shot(String name) {
        page.evaluate("() => window.scrollTo(0, 0)");
        page.screenshot(new Page.ScreenshotOptions().setPath(out.resolve(name + ".png")).setFullPage(true));
    }

    /** The page from its top down to the bottom of {@code end}: a long page stops after the part that matters. */
    void shotUpTo(String name, Locator end) {
        page.evaluate("() => window.scrollTo(0, 0)");
        BoundingBox box = end.boundingBox();
        page.screenshot(new Page.ScreenshotOptions().setPath(out.resolve(name + ".png")).setFullPage(true)
                .setClip(0, 0, page.viewportSize().width, box.y + box.height + 14));
    }

    /** One part of the page from its top down to the bottom of {@code end}, which is in it: a long list shows how it begins. */
    void shotUpTo(String name, Locator part, Locator end) {
        page.evaluate("() => window.scrollTo(0, 0)");
        BoundingBox box = part.boundingBox();
        BoundingBox last = end.boundingBox();
        page.screenshot(new Page.ScreenshotOptions().setPath(out.resolve(name + ".png")).setFullPage(true)
                .setClip(box.x, box.y, box.width, last.y + last.height - box.y));
    }

    /** One part of the page. */
    void shot(String name, Locator part) {
        part.scrollIntoViewIfNeeded();
        part.screenshot(new Locator.ScreenshotOptions().setPath(out.resolve(name + ".png")));
    }

    String example(String file) throws IOException {
        return Files.readString(workspaceCopy.resolve("testdata/r4/Example_Instances").resolve(file));
    }

    /** Replaces everything in a CodeMirror editor, as a person does who selects all and pastes. */
    void paste(Locator editor, String text) {
        editor.locator(".cm-content").click();
        page.keyboard().press("ControlOrMeta+A");
        page.keyboard().insertText(text);
        page.keyboard().press("ControlOrMeta+Home"); // what was pasted is read from its top
    }

    Locator field(Locator within, String label) {
        String regex = label.replaceAll("[\\\\^$.*+?()\\[\\]{}|]", "\\\\\\\\$0");
        String start = ":text-matches(\"^" + regex + "\")";
        return within.locator("label" + start + " + input, label" + start + " + textarea, label" + start + " + select").first();
    }

    /** The explorer: a request to a server of the workspace. */
    void send(String server, String method, String path, String body) {
        open("#/explore");
        page.locator("wb-explore select[title='The server it is sent to']").selectOption(server);
        page.locator("wb-explore select:not([title])").first().selectOption(method);
        page.locator("wb-explore input[placeholder^='Patient?']").fill(path);
        if (body != null) {
            paste(page.locator("wb-explore > wb-editor, wb-explore section wb-editor").first(), body);
        }
        page.locator("wb-explore button.primary:text-is('Send')").click();
    }

    // ---- the tour

    @Test
    @Order(1)
    void servers() {
        open("#/servers");
        Locator rows = page.locator("wb-servers tbody tr");
        assertThat(rows).hasCount(2);
        rows.filter(new Locator.FilterOptions().setHasText("hapi-r4")).locator("button:text-is('Check')").click();
        assertThat(page.locator("wb-servers section").last()).containsText("Check of hapi-r4");
        rows.filter(new Locator.FilterOptions().setHasText("hapi-r5")).locator("button:text-is('Check')").click();
        assertThat(page.locator("wb-servers section").last()).containsText("Check of hapi-r5");
        assertThat(page.locator("wb-servers section").last()).containsText("FHIR R5");
        assertThat(rows.first()).containsText("answered");
        assertThat(rows.last()).containsText("answered");
        // the check goes on with everything the server declares: its first line is enough
        Locator check = page.locator("wb-servers section").filter(new Locator.FilterOptions().setHasText("Check of hapi-r4"));
        shotUpTo("01-servers", check.locator("p").first());
    }

    @Test
    @Order(2)
    void explore() throws IOException {
        // a Patient that claims the AT Core profile: HAPI validates it when it is written, and accepts it
        send("hapi-r4", "POST", "Patient", example(PATIENT_CREATE));
        Locator exchange = page.locator("wb-exchange");
        assertThat(exchange).containsText("201");
        Locator evaluation = page.locator("wb-evaluation");
        evaluation.locator("input.mono").fill("Patient.name.family");
        assertThat(evaluation.locator("tbody")).containsText("Bucher");
        shotUpTo("02-explore", evaluation);

        // the same, written wrongly on purpose: the answer is an OperationOutcome the server's validation wrote, and the
        // expression says what it found wrong
        send("hapi-r4", "POST", "Patient", example(PATIENT_NON_CONFORMANT));
        assertThat(page.locator("wb-exchange")).containsText("422");
        assertThat(page.locator("wb-exchange")).containsText("OperationOutcome");
        evaluation = page.locator("wb-evaluation");
        evaluation.locator("input.mono").fill("OperationOutcome.issue.first().diagnostics");
        assertThat(evaluation.locator("tbody")).containsText("max allowed = 1");
        shotUpTo("03-explore-refused", evaluation);
    }

    @Test
    @Order(3)
    void igs() {
        open("#/igs");
        Locator row = page.locator("wb-igs tbody tr").filter(new Locator.FilterOptions().setHasText("at-core-r4-published"));
        row.locator("button:text-is('Check')").click();
        assertThat(page.locator("wb-igs section").last()).containsText("Check of at-core-r4-published");
        assertThat(page.locator("wb-igs section").last()).containsText("2.0.0");
        shot("04-igs");
    }

    @Test
    @Order(4)
    void suites() {
        open("#/suites");
        assertThat(page.locator("wb-suites tbody tr")).hasCount(4);
        // an IG is bound to a suite on the suite's form; what it costs is said before a run
        Locator row = page.locator("wb-suites tbody tr").filter(new Locator.FilterOptions().setHasText("workshop-r4"));
        row.locator("button:text-is('Edit')").click();
        Locator form = page.locator("wb-suites form");
        form.locator("label:has-text('AT Core R4 2.0.0') input[type=checkbox]").check();
        shot("05-suites-bind", form);
        form.locator("button.primary").click();
        row = page.locator("wb-suites tbody tr").filter(new Locator.FilterOptions().setHasText("workshop-r4"));
        row.locator("button:text-is('Resolve IGs')").click();
        assertThat(page.locator("wb-suites section").last()).containsText("IGs of workshop-r4");
        assertThat(page.locator("wb-suites section").last()).containsText("managed validator for FHIR R4");
        shotUpTo("06-suites", page.locator("wb-suites section").last());
    }

    @Test
    @Order(5)
    void validators() {
        open("#/validators");
        Locator managed = page.locator("wb-validators tbody tr").filter(new Locator.FilterOptions().setHasText("managed"));
        managed.locator("button:text-is('Check')").click();
        assertThat(page.locator("wb-validators .readiness")).hasText("READY");
        shotUpTo("07-validators", page.locator("wb-validators section.control"));
    }

    @Test
    @Order(6)
    void authorTestScripts() {
        open("#/author/at-core-r4/testscripts");
        Locator rows = page.locator("wb-testscripts section").first().locator("tbody tr");
        assertThat(rows).hasCount(3);
        assertThat(rows.first().locator(".pill").first()).hasText("ok");
        shotUpTo("08-testscripts", page.locator("wb-testscripts button.new"));

        rows.filter(new Locator.FilterOptions().setHasText("patient-create-at-core.json")).locator("button.open").click();
        Locator edit = page.locator("wb-testscript-edit");
        assertThat(edit.locator("wb-check-panel")).containsText("No problems");
        edit.locator("button.validate").click();
        assertThat(edit.locator("wb-validation")).containsText("valid");
        shot("09-testscript-edit", edit);
    }

    @Test
    @Order(7)
    void fixtures() {
        open("#/author/at-core-r4/fixtures");
        // the example that is non-conformant on purpose: the validator says so, and the author says that this is meant
        Locator row = page.locator("wb-fixtures tbody tr").filter(new Locator.FilterOptions()
                .setHasText(PATIENT_NON_CONFORMANT));
        row.locator("button.open").click();
        Locator edit = page.locator("wb-fixture-edit");
        assertThat(edit.locator("wb-fixture-check")).containsText("invalid");
        edit.locator("select.expectation-select").selectOption("invalid");
        edit.locator("input.reason").fill("Negative control: two social security numbers, and AT Core allows one");
        edit.locator("button.set-expectation").click();
        assertThat(edit.locator("wb-fixture-check")).containsText("as meant");
        shot("10-fixture", edit);
    }

    @Test
    @Order(8)
    void generateFromAnExchange() throws IOException {
        send("hapi-r4", "POST", "Patient", example(PATIENT_CREATE));
        assertThat(page.locator("wb-exchange")).containsText("201");
        Locator suggestions = page.locator("wb-suggestions");
        assertThat(suggestions.locator("li.suggestion").first()).isVisible();
        suggestions.locator("select.suite").selectOption("workshop-r4");
        shotUpTo("11-generate", suggestions, suggestions.locator("li.suggestion").nth(4));
        suggestions.locator("button.start").click();

        suggestions.locator("a.draft-link").click();
        Locator draft = page.locator("wb-draft");
        assertThat(draft.locator("input.name").first()).isVisible();
        shotUpTo("12-draft", draft.locator("section.artifact").first());
        draft.locator("button.save-to-suite").click();
        page.locator("wb-draft-save button.confirm").click();
        assertThat(page.locator("wb-draft-save")).containsText("Saved to the suite workshop-r4");
        shot("13-draft-saved", page.locator("wb-draft-save"));

        open("#/author/workshop-r4/testscripts");
        assertThat(page.locator("wb-testscripts section").first().locator("tbody tr")).hasCount(1);
        shotUpTo("14-workshop-testscripts", page.locator("wb-testscripts button.new"));
    }

    // ---- running

    void chooseSuites(String... suites) {
        for (String suite : suites) {
            page.locator("wb-run-start input.run-suite[value='" + suite + "']").check();
        }
    }

    @Test
    @Order(9)
    void runs() {
        open("#/runs");
        chooseSuites("at-core-r4", "at-core-r5");
        // the negative control is in the suite on purpose; this run leaves it out by the names of the TestScripts
        page.locator("wb-run-start input.run-testscripts").fill("*Create, *Update");
        page.locator("wb-run-start input.run-parallelism").fill("2");
        page.locator("wb-run-start button.preview").click();
        Locator preview = page.locator("wb-run-start div.preview");
        assertThat(preview.locator("ol.listed li")).hasCount(4);
        assertThat(preview.locator("ul.problems li")).hasCount(0);
        preview.locator("details.effective-config summary").click();
        shot("15-run-preview", page.locator("wb-run-start"));

        page.locator("wb-run-start button.start").click();
        Locator detail = page.locator("wb-run-detail");
        assertThat(detail.locator(".run-state")).hasText("running");
        assertThat(detail.locator("ul.feed li").first()).isVisible();
        shot("16-run-live", detail);

        assertThat(detail.locator(".run-state")).hasText("finished");
        assertThat(detail.locator(".run-outcome")).hasText("pass");
        assertThat(detail.locator(".testscript")).hasCount(4);
        Locator first = detail.locator(".testscript").first();
        first.locator("details.phases summary").first().click();
        assertThat(first.locator(".action").first()).isVisible();
        shot("17-run-result", detail);

        // down to the bytes: the request id of an action is a button that shows the exchange as text
        first.locator("button.request-id").first().click();
        assertThat(first.locator(".exchange").first().locator("pre.response")).containsText("201");
        shot("18-run-exchange", first.locator(".exchange").first());
        first.locator("button.request-id").first().click();

        detail.locator("button.show-report").click();
        assertThat(detail.locator("iframe.report")).isVisible();
        page.waitForCondition(() -> page.frames().stream().anyMatch(f -> f.url().endsWith("/report")));
        shot("19-run-report", detail.locator("iframe.report"));
        detail.locator("button.show-report").click();

        detail.locator("button.show-config").click();
        assertThat(detail.locator("pre.effective-config")).containsText("testrunner:");
        shot("20-run-config", detail.locator("pre.effective-config"));

        open("#/runs");
        assertThat(page.locator("table.history tr.run").first()).containsText("pass");
        shot("21-run-history", page.locator("table.history"));
    }

    @Test
    @Order(10)
    void theNegativeControlFailsOnPurpose() {
        open("#/runs");
        chooseSuites("at-core-r4");
        page.locator("wb-run-start input.run-testscripts").fill("*Negative*");
        page.locator("wb-run-start button.start").click();
        Locator detail = page.locator("wb-run-detail");
        assertThat(detail.locator(".run-state")).hasText("finished");
        assertThat(detail.locator(".run-outcome")).hasText("fail");
        Locator script = detail.locator(".testscript").first();
        script.locator("details.phases summary").first().click();
        assertThat(script.locator(".action .outcome").filter(new Locator.FilterOptions().setHasText("fail")).first()).isVisible();
        shot("22-run-negative-control", detail);
    }
}

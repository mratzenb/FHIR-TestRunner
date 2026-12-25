package at.hl7.testing.runner.workbench.e2e;

import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import com.microsoft.playwright.Locator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Running TestScripts as a person does (ADR-0028 P3): choose suites and a server, see what would run, start, watch it, cancel
 * it, read the result down to the exchange, the report in its frame, the configuration the run ran with – and give a value for a
 * variable that is not set without it being written anywhere.
 */
class RunsIT extends BrowserTest {

    String suite;
    Path folder;

    @BeforeEach
    void suite() {
        suite = RunningWorkbench.unique("runs");
        folder = workbench.suite(suite, "R4");
        Samples.write(folder.resolve("Example_Instances"), "Patient-pat-1.json", Samples.PATIENT);
        Samples.write(folder.resolve("Test_Scripts"), "TestScript-one.json", Samples.testScript("one", "Patient/pat-1"));
        Samples.write(folder.resolve("Test_Scripts"), "TestScript-two.json", Samples.testScript("two", "Patient/pat-1"));
    }

    Locator form() {
        return page.locator("wb-run-start");
    }

    Locator detail() {
        return page.locator("wb-run-detail");
    }

    /** Ticks the suite of this test in the form; the other suites of the shared workspace stay as they are. */
    void chooseSuite() {
        form().locator("input.run-suite[value='" + suite + "']").check();
    }

    @Test
    void aRunIsPreviewedStartedWatchedAndReadDownToTheExchangeTheReportAndTheConfiguration() throws IOException {
        String server = RunningWorkbench.unique("fhir");
        workbench.server(server);

        open("#/runs");
        chooseSuite();
        form().locator("select.run-server").selectOption(server);
        form().locator("button.preview").click();

        Locator preview = form().locator(".preview");
        assertThat(preview.locator("ul.problems li")).hasCount(0);
        assertThat(preview.locator("ol.listed li")).hasCount(2);
        assertThat(preview.locator("ol.listed li").first()).containsText("TestScript-one.json");
        preview.locator("details.effective-config summary").click();
        assertThat(preview.locator("details.effective-config pre")).containsText("base-url");

        form().locator("button.start").click();

        assertThat(detail().locator(".run-state")).hasText("finished");
        assertThat(detail().locator(".run-outcome")).hasText("pass");
        assertThat(detail().locator(".counts")).containsText("2 of 2");
        assertThat(detail().locator(".testscript")).hasCount(2);
        assertThat(detail().locator(".testscript .outcome").first()).hasText("pass");
        String id = detail().locator(".run-id").innerText().trim();
        assertThat(id).startsWith("run_");
        assertThat(page).hasURL(Pattern.compile(".*#/runs/" + id + "$"));

        // down to the bytes of the first request
        detail().locator(".testscript").first().locator("details.phases summary").first().click();
        detail().locator(".testscript").first().locator("button.request-id").first().click();
        Locator exchange = detail().locator(".exchange").first();
        assertThat(exchange.locator("pre.request")).containsText("POST ");
        assertThat(exchange.locator("pre.response")).containsText("201");

        // the report in a frame that allows nothing, which only this application may frame
        detail().locator("button.show-report").click();
        Locator frame = detail().locator("iframe.report");
        assertThat(frame).isVisible();
        assertThat(frame).hasAttribute("sandbox", "");
        // loaded, not refused by the frame policy (a refused frame is chrome-error://…). Nothing is evaluated inside it:
        // the sandbox allows no script, and a locator would inject one – the page itself has none
        String report = "/api/v1/runs/" + id + "/report";
        page.waitForCondition(() -> page.frames().stream().anyMatch(f -> f.url().endsWith(report)));
        assertThat(page.frames()).noneMatch(f -> f.url().startsWith("chrome-error:"));
        assertThat(workbench.api("GET", "/runs/" + id + "/report", null).body()).contains("TestScript-one");
        // the browser logs that the sandbox refused a script in that frame: the one of this harness (BrowserTest's init script
        // runs in every frame). The report has none – nothing else may be blocked or logged
        assertThat(takeViolations()).allMatch(m -> m.startsWith("Console error: Blocked script execution in")
                && m.contains(report) && m.contains("sandboxed"));

        detail().locator("button.show-config").click();
        assertThat(detail().locator("pre.effective-config")).containsText("testrunner:");
        assertThat(detail().locator("pre.effective-config")).containsText(suite);

        Path run = workbench.workspace.resolve("runs").resolve(id);
        assertThat(run.resolve("result.json")).exists();
        assertThat(run.resolve("report.html")).exists();
        assertThat(run.resolve("effective-config.yml")).exists();
        assertThat(workbench.fhir.requestLines()).contains("POST /Patient");

        // the history is the folder, and a click on its row opens the run
        open("#/runs");
        Locator row = page.locator("table.history tr.run[data-id='" + id + "']");
        assertThat(row).isVisible();
        assertThat(row).containsText("pass");
        row.locator("a.run-link").click();
        assertThat(detail().locator(".run-id")).hasText(id);
    }

    @Test
    void theSelectionNarrowsARunAndACheckSendsNothing() {
        String server = RunningWorkbench.unique("fhir");
        workbench.server(server);
        int before = workbench.fhir.requests().size();

        open("#/runs");
        chooseSuite();
        form().locator("select.run-mode").selectOption("check");
        form().locator("input.run-testscripts").fill("*two*");
        form().locator("button.preview").click();
        assertThat(form().locator(".preview ol.listed li")).hasCount(1);
        assertThat(form().locator(".preview ol.listed li")).containsText("TestScript-two.json");
        form().locator("select.run-server").selectOption(server);
        form().locator("button.start").click();

        assertThat(detail().locator(".run-id")).containsText("check_");
        assertThat(detail().locator(".run-state")).hasText("finished");
        assertThat(detail().locator(".testscript")).hasCount(1);
        assertThat(workbench.fhir.requests()).as("a check sends nothing").hasSize(before);
    }

    @Test
    void whatKeepsARunFromStartingIsSaidAndAVariableThatIsNotSetCanBeGivenForThisRunOnly() throws IOException {
        String server = RunningWorkbench.unique("fhir");
        String variable = "E2E_UNSET_" + Math.abs(server.hashCode());
        String secret = "typed-for-this-run-" + server;
        Map<String, Object> profile = Map.of("id", server, "name", server, "baseUrl", workbench.fhir.baseUrl(), "headers",
                Map.of("Authorization", "Bearer ${" + variable + "}"), "fhirVersion", "R4");
        assertThat(workbench.api("POST", "/servers", profile).status()).isEqualTo(201);

        open("#/runs");
        form().locator("button.preview").click();
        assertThat(form().locator(".preview ul.problems li")).containsText("Choose at least one suite");

        chooseSuite();
        form().locator("select.run-server").selectOption(server);
        form().locator("button.preview").click();
        assertThat(form().locator(".preview ul.problems li")).containsText(variable);
        Locator input = form().locator(".preview .missing input.secret[data-name='" + variable + "']");
        assertThat(input).isVisible();
        assertThat(input).hasAttribute("type", "password");
        input.fill(secret);
        form().locator("button.start").click();

        assertThat(detail().locator(".run-state")).hasText("finished");
        assertThat(detail().locator(".run-outcome")).hasText("pass");
        assertThat(workbench.fhir.requests()).anyMatch(r -> ("Bearer " + secret).equals(r.header("Authorization")));
        assertThat(page.content()).as("a value that was typed is not shown again").doesNotContain(secret);
        detail().locator("button.show-config").click();
        assertThat(detail().locator("pre.effective-config")).containsText("Bearer ${" + variable + "}");
        assertThat(everythingBelow(workbench.workspace.resolve("runs"))).as("what the run wrote").noneMatch(t -> t.contains(secret));
    }

    @Test
    void aRunThatIsGoingCanBeCancelledAndEndsAsStoppedWithItsReports() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (InMemoryFhirServer slow = InMemoryFhirServer.start("4.0.1")) {
            slow.beforeAnswer(request -> {
                entered.countDown();
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            String server = RunningWorkbench.unique("slow");
            assertThat(workbench.api("POST", "/servers", Map.of("id", server, "name", server, "baseUrl", slow.baseUrl(),
                    "headers", Map.of(), "fhirVersion", "R4")).status()).isEqualTo(201);

            open("#/runs");
            chooseSuite();
            form().locator("select.run-server").selectOption(server);
            form().locator("button.start").click();

            assertThat(detail().locator(".run-state")).hasText("running");
            assertThat(detail().locator("ul.feed li").first()).isVisible();
            assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
            assertThat(form().locator("button.start")).isDisabled();
            detail().locator("button.cancel").click();
            assertThat(detail().locator(".run-state")).hasText("stopping");
            assertThat(detail()).containsText("the running request finishes first");
            release.countDown();

            assertThat(detail().locator(".run-state")).hasText("stopped");
            assertThat(detail().locator("button.cancel")).hasCount(0);
            assertThat(detail().locator("button.show-report")).isVisible();
            assertThat(form().locator("button.start")).isEnabled();
        } finally {
            release.countDown();
        }
    }

    private static List<String> everythingBelow(Path folder) throws IOException {
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(Files::isRegularFile).map(f -> {
                try {
                    return new String(Files.readAllBytes(f), StandardCharsets.ISO_8859_1);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }).toList();
        }
    }
}

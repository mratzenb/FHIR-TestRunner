package at.hl7.testing.runner.workbench.e2e;

import at.hl7.testing.runner.testsupport.InMemoryFhirServer;
import com.microsoft.playwright.Locator;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * TestScripts for several servers as a person meets them (ADR-0019, ADR-0028 P4): the suite's page offers the destinations its
 * TestScripts name, the person maps each to a server, the run preview says what would be sent where – and says before the mapping
 * exists that the run would report the TestScript as an error – and each request reaches the server of its destination.
 */
class SeveralServersIT extends BrowserTest {

    @Test
    void theDestinationsOfATestScriptAreMappedToServersInTheSuitesPageAndARunSendsEachRequestToItsServer() throws IOException {
        String suite = RunningWorkbench.unique("several");
        String first = RunningWorkbench.unique("first");
        String second = RunningWorkbench.unique("second");
        Path folder = workbench.suite(suite, "R4");
        Samples.write(folder.resolve("Test_Scripts"), "TestScript-both.json", Samples.twoServersTestScript("both"));
        workbench.server(first);
        try (InMemoryFhirServer other = InMemoryFhirServer.start("4.0.1")) {
            Map<String, Object> profile = Map.of("id", second, "name", second, "baseUrl", other.baseUrl(), "headers", Map.of(),
                    "fhirVersion", "R4");
            assertThat(workbench.api("POST", "/servers", profile).status()).isEqualTo(201);
            int before = workbench.fhir.requestLines().size();

            // before the mapping: a warning, not a problem
            open("#/runs");
            Locator form = page.locator("wb-run-start");
            form.locator("input.run-suite[value='" + suite + "']").check();
            form.locator("select.run-server").selectOption(first);
            form.locator("button.preview").click();
            assertThat(form.locator(".preview ul.warnings li").filter(new Locator.FilterOptions()
                    .setHasText("destinations [1, 2] are not mapped"))).hasCount(1);
            assertThat(form.locator(".preview ol.listed li").filter(new Locator.FilterOptions().setHasText("servers 1, 2")))
                    .hasCount(1);

            // the suite's page offers the destinations the TestScript names
            open("#/suites");
            Locator row = page.locator("wb-suites tbody tr").filter(new Locator.FilterOptions().setHasText(suite));
            row.locator("button:text-is('Edit')").click();
            Locator destinations = page.locator("wb-suites .destinations-form");
            assertThat(destinations.locator("tbody tr")).hasCount(2);
            assertThat(destinations.locator("tbody tr").first()).containsText("TestScript-both.json");
            assertThat(destinations.locator(".unmapped")).containsText("1, 2");
            destinations.locator("tbody tr[data-index='1'] select").selectOption(first);
            destinations.locator("tbody tr[data-index='2'] select").selectOption(second);
            assertThat(destinations.locator(".unmapped")).hasCount(0);
            page.locator("wb-suites form button:text-is('Save')").click();
            assertThat(row.locator(".destinations")).hasText("1 → " + first + ", 2 → " + second);
            assertThat(Files.readString(workbench.workspace.resolve(".workbench").resolve("workbench.yml")))
                    .contains("fhirServers:").contains("\"2\": " + second);

            // the run
            open("#/runs");
            form = page.locator("wb-run-start");
            form.locator("input.run-suite[value='" + suite + "']").check();
            form.locator("button.preview").click();
            assertThat(form.locator(".preview ul.problems li")).hasCount(0);
            assertThat(form.locator(".preview ul.warnings li").filter(new Locator.FilterOptions().setHasText("not mapped")))
                    .hasCount(0);
            assertThat(form.locator(".preview .suites .destinations")).containsText("2 → " + second);
            form.locator("button.start").click();

            Locator detail = page.locator("wb-run-detail");
            assertThat(detail.locator(".run-outcome")).hasText("pass");
            List<String> lines = workbench.fhir.requestLines();
            assertThat(lines.subList(before, lines.size())).containsExactly("GET /metadata");
            assertThat(other.requestLines()).containsExactly("GET /metadata");
        }
    }
}

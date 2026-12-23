package at.hl7.testing.runner.workbench.e2e;

import com.microsoft.playwright.Locator;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * From an exchange of the explorer to a TestScript in a suite (ADR-0034, ADR-0037): suggestions with what the runner would
 * decide, a generation that is followed, a draft that is checked again, and a save that writes the fixtures first.
 */
class GenerateFromExchangeIT extends BrowserTest {

    @Test
    void anExchangeBecomesADraftWhichIsSavedToTheSuiteAndPassesItsCheck() throws IOException {
        String server = RunningWorkbench.unique("fhir");
        String suite = RunningWorkbench.unique("generated");
        workbench.server(server);
        Path folder = workbench.suite(suite, "R4");

        // a request that creates a patient: its body becomes a fixture, its answer the assertions
        open("#/explore");
        page.locator("wb-explore select[title='The server it is sent to']").selectOption(server);
        page.locator("wb-explore select:not([title])").first().selectOption("POST");
        page.locator("wb-explore input[placeholder^='Patient?']").fill("Patient");
        paste(page.locator("wb-explore > wb-editor, wb-explore section wb-editor").first(),
                "{\"resourceType\":\"Patient\",\"name\":[{\"family\":\"Generated\"}]}");
        page.locator("wb-explore button.primary:text-is('Send')").click();
        assertThat(page.locator("wb-exchange")).containsText("201");

        Locator suggestions = page.locator("wb-suggestions");
        assertThat(suggestions.locator("li.suggestion").first()).isVisible();
        assertThat(suggestions.locator("li.suggestion input:checked")).hasCount(1);
        suggestions.locator("select.suite").selectOption(suite);
        suggestions.locator("button.start").click();

        suggestions.locator("a.draft-link").click();
        Locator draft = page.locator("wb-draft");
        assertThat(draft.locator("input.name").first()).hasValue("TestScript-post-patient-201.json");
        assertThat(draft.locator("input.name")).hasCount(2);
        draft.locator("button.save-to-suite").click();
        page.locator("wb-draft-save button.confirm").click();

        assertThat(page.locator("wb-draft-save")).containsText("Saved to the suite " + suite);
        try (Stream<Path> fixtures = Files.list(folder.resolve("Example_Instances"))) {
            assertThat(fixtures).singleElement().satisfies(f -> assertThat(f.getFileName().toString()).startsWith("Patient-"));
        }
        assertThat(folder.resolve("Test_Scripts/TestScript-post-patient-201.json")).exists();

        open("#/author/" + suite + "/testscripts");
        Locator row = page.locator("wb-testscripts section").first().locator("tbody tr");
        assertThat(row).containsText("TestScript-post-patient-201.json");
        assertThat(row.locator(".pill").first()).hasText("ok");
    }
}

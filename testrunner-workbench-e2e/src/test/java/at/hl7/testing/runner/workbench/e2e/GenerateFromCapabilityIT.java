package at.hl7.testing.runner.workbench.e2e;

import com.microsoft.playwright.Locator;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * From the CapabilityStatement of a server to TestScripts in a suite (ADR-0034, ADR-0028 P4): the statement pasted as text, a
 * generation that is followed, a draft whose TestScripts use the suite's Example Instance and say what they leave out, saved and
 * checked.
 */
class GenerateFromCapabilityIT extends BrowserTest {

    static final String STATEMENT = """
            {"resourceType":"CapabilityStatement","status":"active","fhirVersion":"4.0.1","kind":"instance",
             "rest":[{"mode":"server","resource":[{"type":"Patient","interaction":[{"code":"read"},{"code":"search-type"},
               {"code":"create"},{"code":"delete"}],"searchParam":[{"name":"family","type":"string"}]}]}]}""";

    @Test
    void aStatementBecomesTestScriptsThatUseTheSuitesExampleInstancesAndAreSavedToTheSuite() throws IOException {
        String suite = RunningWorkbench.unique("capability");
        Path folder = workbench.suite(suite, "R4");
        Samples.write(folder.resolve("Example_Instances"), "Patient-pat-1.json", Samples.PATIENT);

        open("#/author/" + suite + "/generate");
        Locator generate = page.locator("wb-generate");
        generate.locator("select.generator").selectOption("capability");
        assertThat(generate.locator(".generator-info")).containsText("CapabilityStatement");
        Locator start = generate.locator("button.start");
        assertThat(start).isDisabled();
        generate.locator("textarea.target-text").fill(STATEMENT);
        assertThat(start).isEnabled();
        start.click();

        generate.locator("a.draft-link").click();
        Locator draft = page.locator("wb-draft");
        assertThat(draft.locator("input.name")).hasCount(2);
        assertThat(draft.locator("input.name").first()).hasValue("TestScript-capability-patient.json");
        assertThat(draft.locator("input.name").nth(1)).hasValue("TestScript-capability-server.json");
        draft.locator("button.save-to-suite").click();
        page.locator("wb-draft-save button.confirm").click();

        assertThat(page.locator("wb-draft-save")).containsText("Saved to the suite " + suite);
        Path patient = folder.resolve("Test_Scripts/TestScript-capability-patient.json");
        assertThat(patient).exists();
        assertThat(Files.readString(patient)).contains("Patient/pat-1").contains("\"autocreate\": true");

        open("#/author/" + suite + "/testscripts");
        Locator rows = page.locator("wb-testscripts section").first().locator("tbody tr");
        assertThat(rows).hasCount(2);
        assertThat(rows.locator(".pill:text-is('ok')")).hasCount(2);
    }
}

package at.hl7.testing.runner.workbench.e2e;

import at.hl7.testing.runner.testsupport.FakeValidatorJar;
import com.microsoft.playwright.Locator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Validators (ADR-0035): an attached validator is proven before it is trusted, and a TestScript it calls invalid is marked in
 * the editor and does not enter the suite. The validator is the fake of the test doubles, which answers by markers.
 */
class ValidatorsIT extends BrowserTest {

    String suite;
    Path folder;

    @BeforeEach
    void suite() {
        suite = RunningWorkbench.unique("validated");
        folder = workbench.suite(suite, "R4");
        Samples.write(folder.resolve("Example_Instances"), "Patient-pat-1.json", Samples.PATIENT);
    }

    /** An attached validator for R4, as a person would add it on the page of the validators. */
    String attach() {
        String id = RunningWorkbench.unique("validator");
        RunningWorkbench.Reply created = workbench.api("POST", "/validators", Map.of("id", id, "name", id, "mode", "attach",
                "fhirVersion", "R4", "url", workbench.validator().url().toString(), "igs", List.of(), "allowRemote", false));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return id;
    }

    @Test
    void aValidatorIsAttachedFromThePageAndItsNegativeControlSaysItValidatesNothing() {
        String id = RunningWorkbench.unique("attached");
        open("#/validators");

        page.locator("wb-validators button:text-is('Attach a validator')").click();
        Locator form = page.locator("wb-validators form");
        field(form, "Name").fill(id);
        field(form, "URL of the running validator").fill(workbench.validator().url().toString());
        form.locator("button.primary").click();

        Locator row = page.locator("wb-validators tbody tr").filter(new Locator.FilterOptions().setHasText(id));
        assertThat(row).containsText("attached");
        row.locator("button:text-is('Check')").click();

        // the fake says "valid" to everything without its marker, so it cannot tell a TestScript without a name from one with
        assertThat(page.locator("wb-validators .readiness")).hasText("NOT READY");
        assertThat(page.locator("wb-validators section.control")).containsText("Do not rely on what it says");
    }

    @Test
    void aTestScriptTheValidatorCallsInvalidIsMarkedAndNotWritten() {
        attach();
        open("#/author/" + suite + "/testscripts");
        page.locator("wb-testscripts button.new").click();
        Locator edit = page.locator("wb-testscript-edit");
        String text = Samples.testScript("invalid", "Patient/pat-1").replace("\"status\":\"draft\",",
                "\"status\":\"draft\",\"description\":\"" + FakeValidatorJar.INVALID_MARKER + "\",");

        paste(edit.locator("wb-editor"), text);
        edit.locator("button.validate").click();

        assertThat(edit.locator("wb-validation")).containsText("invalid");
        assertThat(edit.locator("wb-validation table tbody tr").first()).isVisible();
        edit.locator("input.name").fill("TestScript-invalid.json");
        edit.locator("button.save").click();

        assertThat(edit.locator("wb-problem").first()).containsText("Validate:");
        assertThat(folder.resolve("Test_Scripts")).doesNotExist();
    }

    @Test
    void aTestScriptTheValidatorCallsValidIsSavedWithTheValidatorsAnswer() {
        String validator = attach();
        open("#/author/" + suite + "/testscripts");
        page.locator("wb-testscripts button.new").click();
        Locator edit = page.locator("wb-testscript-edit");

        paste(edit.locator("wb-editor"), Samples.testScript("fine", "Patient/pat-1"));
        edit.locator("select[title='The validator']").selectOption(validator);
        edit.locator("button.validate").click();

        assertThat(edit.locator("wb-validation")).containsText("valid");
        assertThat(edit.locator("wb-validation")).containsText("validator " + validator);
        edit.locator("button.save").click();

        assertThat(edit.locator(".saved")).containsText("Saved TestScript-fine.json");
        assertThat(folder.resolve("Test_Scripts/TestScript-fine.json")).exists();
    }
}

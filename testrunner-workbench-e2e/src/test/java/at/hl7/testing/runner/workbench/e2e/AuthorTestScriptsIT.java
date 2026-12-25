package at.hl7.testing.runner.workbench.e2e;

import com.microsoft.playwright.Locator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Add, check, save and delete a TestScript as a person does (ADR-0034): the page says what a run would say before anything
 * is written, and what is written is the text as it was pasted.
 */
class AuthorTestScriptsIT extends BrowserTest {

    String suite;
    Path folder;

    @BeforeEach
    void suite() {
        suite = RunningWorkbench.unique("scripts");
        folder = workbench.suite(suite, "R4");
        Samples.write(folder.resolve("Example_Instances"), "Patient-pat-1.json", Samples.PATIENT);
    }

    Locator list() {
        return page.locator("wb-testscripts");
    }

    /** The rows of the table of TestScripts – not those of the editor that opens beside it. */
    Locator rows() {
        return list().locator("section").first().locator("tbody tr");
    }

    Locator editor() {
        return page.locator("wb-testscript-edit");
    }

    @Test
    void aTestScriptIsPastedCheckedAndAddedToTheSuiteAsItWasPasted() throws IOException {
        open("#/author/" + suite + "/testscripts");
        assertThat(list()).containsText("No TestScript in this suite yet");
        String text = Samples.testScript("created", "Patient/pat-1");

        list().locator("button.new").click();
        paste(editor().locator("wb-editor"), text);

        assertThat(editor().locator("wb-check-panel")).containsText("No problems: a run would not stop before it sends");
        assertThat(editor().locator("input.name")).hasValue("TestScript-created.json");
        editor().locator("button.save").click();

        assertThat(editor().locator(".saved")).containsText("Saved TestScript-created.json");
        assertThat(rows()).hasCount(1);
        assertThat(rows()).containsText("TestScript-created.json");
        assertThat(Files.readString(folder.resolve("Test_Scripts/TestScript-created.json"))).isEqualTo(text);
    }

    @Test
    void aTestScriptThatARunWouldRejectSaysWhereAndIsNotWritten() {
        open("#/author/" + suite + "/testscripts");

        list().locator("button.new").click();
        paste(editor().locator("wb-editor"), Samples.testScript("rejected", "Patient/nobody"));

        assertThat(editor().locator("wb-check-panel")).containsText("No Example Instance found");
        editor().locator("input.name").fill("TestScript-rejected.json");
        editor().locator("button.save").click();

        assertThat(editor().locator("wb-problem").first()).containsText("No Example Instance found");
        assertThat(editor().locator("button.keep").first()).isVisible();
        assertThat(folder.resolve("Test_Scripts")).doesNotExist();
    }

    @Test
    void aNameThatIsNoFileNameIsSaidAndCannotBeSaved() {
        open("#/author/" + suite + "/testscripts");

        list().locator("button.new").click();
        paste(editor().locator("wb-editor"), Samples.testScript("named", "Patient/pat-1"));
        editor().locator("input.name").fill("../../escape.json");

        assertThat(editor().locator("p.warn")).isVisible();
        assertThat(editor().locator("button.save")).isDisabled();
        assertThat(folder.resolveSibling("escape.json")).doesNotExist();
    }

    @Test
    void aTestScriptIsDeletedAfterTheConfirmation() {
        Samples.write(folder.resolve("Test_Scripts"), "TestScript-old.json", Samples.testScript("old", "Patient/pat-1"));
        open("#/author/" + suite + "/testscripts");
        assertThat(rows()).containsText("TestScript-old.json");

        rows().locator("button.danger").click();

        assertThat(list()).containsText("No TestScript in this suite yet");
        assertThat(dialogs).singleElement().asString().contains("TestScript-old.json");
        assertThat(folder.resolve("Test_Scripts/TestScript-old.json")).doesNotExist();
    }

    @Test
    void aSuiteOutsideTheWorkspaceIsReadOnlyAndNothingIsOfferedThatWouldBeRefused() throws IOException {
        Path outside = Files.createDirectories(workbench.workspace.resolveSibling("outside-" + suite));
        String name = RunningWorkbench.unique("external");
        assertThat(workbench.api("POST", "/suites", Map.of("name", name, "path", outside.toString(), "fhirVersion", "R4",
                "igs", List.of())).status()).isEqualTo(201);

        open("#/author/" + name + "/testscripts");

        assertThat(page.locator("wb-author .read-only-pill")).isVisible();
        assertThat(list().locator("button.new")).isDisabled();
        assertThat(list().locator("wb-import input.path")).isDisabled();
        try (var files = Files.list(outside)) {
            assertThat(files).isEmpty();
        }
    }
}

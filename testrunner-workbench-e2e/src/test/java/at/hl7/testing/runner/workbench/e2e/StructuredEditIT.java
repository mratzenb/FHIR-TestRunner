package at.hl7.testing.runner.workbench.e2e;

import com.microsoft.playwright.Locator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Editing the operations and assertions of a TestScript as forms (ADR-0034, ADR-0028 P4): the parts of a TestScript of the suite, a
 * change of an element, a new assertion, what the runner would say about the result – and the file that is written is the text, with
 * what the runner ignores still in it.
 */
class StructuredEditIT extends BrowserTest {

    String suite;
    Path folder;

    @BeforeEach
    void suite() {
        suite = RunningWorkbench.unique("structured");
        folder = workbench.suite(suite, "R4");
        Samples.write(folder.resolve("Example_Instances"), "Patient-pat-1.json", Samples.PATIENT);
        Samples.write(folder.resolve("Test_Scripts"), "TestScript-edited.json", Samples.testScript("edited", "Patient/pat-1")
                .replace("\"status\":\"draft\",", "\"status\":\"draft\",\"publisher\":\"kept although the runner ignores it\","));
    }

    Locator editor() {
        return page.locator("wb-testscript-edit");
    }

    Locator structure() {
        return editor().locator("wb-structure");
    }

    @Test
    void anAssertionIsChangedAndAnotherAddedInTheFormsAndTheSavedFileIsTheTextWithEverythingElseKept() throws IOException {
        open("#/author/" + suite + "/testscripts");
        page.locator("wb-testscripts tbody tr button.open").click();
        editor().locator("button.mode-structure").click();

        Locator parts = structure().locator(".action");
        assertThat(parts).hasCount(2);
        assertThat(parts.first()).containsText("create Patient with patient");
        assertThat(parts.last().locator("select.check")).hasValue("responseCode");
        assertThat(parts.last().locator(".check-value input")).hasValue("201");

        // a change of an element is made in the text, and checked as typing is
        parts.last().locator(".check-value input").fill("200");
        parts.last().locator(".check-value input").press("Tab");
        assertThat(parts.last().locator(".check-value input")).hasValue("200");
        assertThat(editor().locator("wb-check-panel")).containsText("No problems");

        // a new assertion about the type of the resource, starting with the example of that check
        structure().locator(".part.test .add-assertion").click();
        assertThat(parts).hasCount(3);
        parts.last().locator("select.check").selectOption("resource");
        assertThat(parts.last().locator(".check-value input")).hasValue("Patient");
        assertThat(parts.last().locator("select.operator")).isVisible();

        // an assertion that checks a request is a thing the runner cannot do, and it says so
        parts.last().locator("select.check").selectOption("requestMethod");
        assertThat(parts.last().locator(".unsupported")).containsText("not supported");
        parts.last().locator("select.check").selectOption("resource");

        editor().locator("button.save").click();
        assertThat(editor().locator(".saved")).containsText("Saved TestScript-edited.json");

        String saved = Files.readString(folder.resolve("Test_Scripts/TestScript-edited.json"));
        assertThat(saved).contains("\"responseCode\": \"200\"").contains("\"resource\": \"Patient\"")
                .contains("\"publisher\": \"kept although the runner ignores it\"");

        // back in the text, the same text
        editor().locator("button.mode-text").click();
        assertThat(editorText(editor().locator("wb-editor"))).contains("\"responseCode\": \"200\"");
    }

    @Test
    void aTestScriptInXmlIsNotEditedAsPartsAndSaysWhy() {
        Samples.write(folder.resolve("Test_Scripts"), "TestScript-xml.xml", "<TestScript xmlns=\"http://hl7.org/fhir\"><id value=\"x\"/>"
                + "<url value=\"http://example.org/TestScript/x\"/><name value=\"X\"/><status value=\"draft\"/></TestScript>");
        open("#/author/" + suite + "/testscripts");
        page.locator("wb-testscripts tbody tr").filter(new Locator.FilterOptions().setHasText("TestScript-xml.xml"))
                .locator("button.open").click();

        editor().locator("button.mode-structure").click();

        assertThat(structure().locator(".not-editable")).containsText("edited as text");
        assertThat(structure().locator(".action")).hasCount(0);
    }
}

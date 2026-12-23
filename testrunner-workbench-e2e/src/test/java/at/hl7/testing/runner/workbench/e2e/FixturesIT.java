package at.hl7.testing.runner.workbench.e2e;

import com.microsoft.playwright.Locator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/** Fixtures of a suite (ADR-0038): who uses each, what is meant of it, and a delete that says who is affected. */
class FixturesIT extends BrowserTest {

    String suite;
    Path folder;

    @BeforeEach
    void suite() {
        suite = RunningWorkbench.unique("fixtures");
        folder = workbench.suite(suite, "R4");
        Samples.write(folder.resolve("Example_Instances"), "Patient-pat-1.json", Samples.PATIENT);
        Samples.write(folder.resolve("Test_Scripts"), "TestScript-uses.json", Samples.testScript("uses", "Patient/pat-1"));
    }

    Locator list() {
        return page.locator("wb-fixtures");
    }

    Locator row(String file) {
        return list().locator("tbody tr").filter(new Locator.FilterOptions().setHasText(file));
    }

    @Test
    void theListSaysWhichTestScriptUsesAFixtureAndWhichFixtureIsUnused() {
        Samples.write(folder.resolve("Example_Instances"), "Organization-org-1.json", Samples.ORGANIZATION);

        open("#/author/" + suite + "/fixtures");

        assertThat(row("Patient-pat-1.json")).containsText("TestScript-uses");
        assertThat(row("Organization-org-1.json").locator(".unused")).isVisible();
    }

    @Test
    void aFixtureIsPastedAndAddedUnderTheNameItsResourceSuggests() throws IOException {
        open("#/author/" + suite + "/fixtures");

        list().locator("button.new").click();
        paste(page.locator("wb-fixture-edit wb-editor"), Samples.ORGANIZATION);

        assertThat(page.locator("wb-fixture-edit input.name")).hasValue("Organization-org-1.json");
        page.locator("wb-fixture-edit button.save").click();

        assertThat(row("Organization-org-1.json")).isVisible();
        assertThat(Files.readString(folder.resolve("Example_Instances/Organization-org-1.json"))).isEqualTo(Samples.ORGANIZATION);
    }

    @Test
    void deletingAFixtureThatIsUsedNamesTheTestScriptAndIsOnlyDoneOnPurpose() {
        open("#/author/" + suite + "/fixtures");

        row("Patient-pat-1.json").locator("button.danger").click();

        assertThat(list().locator(".conflict")).containsText("TestScript-uses");
        list().locator(".conflict button:text-is('Keep it')").click();
        assertThat(list().locator(".conflict")).hasCount(0);
        assertThat(folder.resolve("Example_Instances/Patient-pat-1.json")).exists();

        row("Patient-pat-1.json").locator("button.danger").click();
        list().locator(".conflict button.force").click();

        assertThat(list()).containsText("No fixture in this suite yet");
        assertThat(folder.resolve("Example_Instances/Patient-pat-1.json")).doesNotExist();
    }

    @Test
    void aFixtureMeantToBeInvalidNeedsAReasonAndTheListShowsIt() {
        open("#/author/" + suite + "/fixtures");
        row("Patient-pat-1.json").locator("button.open").click();
        Locator edit = page.locator("wb-fixture-edit");

        edit.locator("select.expectation-select").selectOption("invalid");

        assertThat(edit.locator("button.set-expectation")).isDisabled();
        edit.locator("input.reason").fill("it is the negative test of the profile");
        edit.locator("button.set-expectation").click();
        edit.locator("button:text-is('Close')").click();

        assertThat(row("Patient-pat-1.json")).containsText("it is the negative test of the profile");
    }
}

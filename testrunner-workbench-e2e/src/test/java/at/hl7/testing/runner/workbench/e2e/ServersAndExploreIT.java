package at.hl7.testing.runner.workbench.e2e;

import com.microsoft.playwright.Locator;
import org.junit.jupiter.api.Test;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/** Configure a server and explore it (P1): what the server answers, and what an expression makes of it. */
class ServersAndExploreIT extends BrowserTest {

    @Test
    void aServerIsAddedCheckedAndExplored() {
        String id = RunningWorkbench.unique("fhir");
        open("#/servers");

        page.locator("wb-servers button:text-is('New server')").click();
        Locator form = page.locator("wb-servers form");
        field(form, "Name").fill(id);
        field(form, "Base URL").fill(workbench.fhir.baseUrl());
        form.locator("button.primary").click();

        Locator row = page.locator("wb-servers tbody tr").filter(new Locator.FilterOptions().setHasText(id));
        assertThat(row).containsText(workbench.fhir.baseUrl());
        row.locator("button:text-is('Check')").click();
        assertThat(page.locator("wb-servers section").last()).containsText("Check of " + id);
        assertThat(page.locator("wb-servers section").last()).containsText("FHIR R4");

        open("#/explore");
        page.locator("wb-explore select[title='The server it is sent to']").selectOption(id);
        page.locator("wb-explore input[placeholder^='Patient?']").fill("Patient/pat-1");
        page.locator("wb-explore button.primary:text-is('Send')").click();

        Locator exchange = page.locator("wb-exchange");
        assertThat(exchange).containsText("200 OK");
        assertThat(exchange.locator("wb-editor").first()).containsText("Bucher");
        Locator evaluation = page.locator("wb-evaluation");
        evaluation.locator("input.mono").fill("Patient.name.family");
        assertThat(evaluation.locator("tbody")).containsText("Bucher");
        assertThat(evaluation.locator("tbody .pill")).hasText("string");
    }

    @Test
    void aCredentialThatIsNotAReferenceIsRefusedAndNeverRepeatedOnThePage() {
        String id = RunningWorkbench.unique("secret");
        open("#/servers");

        page.locator("wb-servers button:text-is('New server')").click();
        Locator form = page.locator("wb-servers form");
        field(form, "Name").fill(id);
        field(form, "Base URL").fill(workbench.fhir.baseUrl());
        form.locator("wb-header-rows input[placeholder='Header']").first().fill("Authorization");
        form.locator("wb-header-rows input[placeholder^='value or']").first().fill("Bearer s3cr3t-plain-token");
        form.locator("button.primary").click();

        assertThat(page.locator("wb-servers wb-problem")).containsText("reference");
        assertThat(page.locator("wb-servers wb-problem")).not().containsText("s3cr3t-plain-token");
        assertThat(workbench.api("GET", "/servers", null).body()).doesNotContain(id);
    }
}

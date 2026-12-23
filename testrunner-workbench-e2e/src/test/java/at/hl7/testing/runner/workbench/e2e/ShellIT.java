package at.hl7.testing.runner.workbench.e2e;

import com.microsoft.playwright.Response;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/** The way in (ADR-0031) and the pages of the workbench: each opens, and the browser blocks nothing. */
class ShellIT extends BrowserTest {

    @Test
    void theLinkWithTheTokenOpensTheWorkbenchAndTheTokenIsGoneFromTheAddress() {
        open();

        assertThat(page.url()).isEqualTo(workbench.url("/"));
        assertThat(page.locator("wb-app header").innerText()).contains("FHIR TestScript Runner workbench")
                .contains(workbench.workspace.toString());
    }

    @Test
    void withoutTheTokenNothingIsServed() {
        Response page = this.page.navigate(workbench.url("/"));

        assertThat(page.status()).isEqualTo(401);
        assertThat(this.page.request().get(workbench.url("/api/v1/workbench")).status()).isEqualTo(401);
    }

    @Test
    void aWrongTokenIsRefusedAndSetsNoCookie() {
        Response response = page.navigate(workbench.url("/?token=not-the-token-0123456789"));

        assertThat(response.status()).isEqualTo(401);
        assertThat(context.cookies()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"explore,Explore", "author,Author", "validators,Validators", "servers,Servers", "igs,IGs", "suites,Suites"})
    void everyPageOpensFromTheNavigationWithoutAnError(String route, String title) {
        open();

        page.locator("wb-app nav a:text-is('" + title + "')").click();

        assertThat(page.url()).endsWith("#/" + route);
        assertThat(page.locator("wb-app header nav a.ok")).hasText(title);
        assertThat(page.locator("wb-app main h2").first()).isVisible();
    }

    @Test
    void theBrowserHoldsThePageToAStrictPolicyAndRefusesWhatIsNotThePagesOwn() {
        Response index = page.navigate(workbench.link());
        page.locator("wb-app header strong").waitFor();

        assertThat(index.headers().get("content-security-policy")).contains("default-src 'self'", "script-src 'self'")
                .contains("style-src 'self' 'nonce-").doesNotContain("unsafe-inline").doesNotContain("unsafe-eval");
        page.evaluate("""
                () => {
                  const script = document.createElement('script');
                  script.textContent = 'window.__injected = true';
                  document.body.appendChild(script);
                  const button = document.createElement('button');
                  button.setAttribute('onclick', 'window.__handled = true');
                  document.body.appendChild(button);
                  button.click();
                }""");

        assertThat(page.evaluate("() => window.__injected")).as("the inline script did not run").isNull();
        assertThat(page.evaluate("() => window.__handled")).as("the inline handler did not run").isNull();
        assertThat(takeViolations()).filteredOn(v -> v.contains("script-src")).hasSizeGreaterThanOrEqualTo(2);
    }
}

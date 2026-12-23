package at.hl7.testing.runner.workbench.web.ui;

import jakarta.annotation.Nonnull;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Serves {@code index.html}, the one resource that is not a static file (ADR-0031): the strict CSP has a nonce for
 * {@code style-src} – CodeMirror inserts {@code <style>} elements – and it differs at every response. The nonce goes into
 * the header and into the page's {@code <meta name="csp-nonce">}, where the front end reads it. Scripts have no nonce:
 * the front end is a bundle of files, so there is no inline script, no import map and no {@code eval}.
 *
 * <p>Without a built front end (a Java-only build) there is nothing to serve, and the page says so.
 */
@RestController
class IndexController {

    /** Where the front end's build puts the page, in {@code META-INF/resources} of the UI jar. */
    static final String PAGE = "META-INF/resources/index.html";
    /** What the page has in place of the nonce. */
    static final String PLACEHOLDER = "__CSP_NONCE__";

    private final SecureRandom random = new SecureRandom();

    @GetMapping(value = {"/", "/index.html"}, produces = MediaType.TEXT_HTML_VALUE)
    @Nonnull
    ResponseEntity<String> index() throws IOException {
        ClassPathResource page = new ClassPathResource(PAGE);
        if (!page.exists()) {
            return ResponseEntity.status(404).contentType(MediaType.TEXT_PLAIN)
                    .body("This build of the workbench has no front end (it was built without testrunner-workbench-ui)."
                            + " The API is at /api/v1.");
        }
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String value = Base64.getEncoder().encodeToString(nonce);
        String html;
        try (InputStream in = page.getInputStream()) {
            html = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace(PLACEHOLDER, value);
        }
        return ResponseEntity.ok().header("Content-Security-Policy", policy(value))
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(html);
    }

    /** The policy of the page: its own files, and styles with the nonce. */
    static String policy(String nonce) {
        return "default-src 'self'; script-src 'self'; style-src 'self' 'nonce-" + nonce + "'; img-src 'self' data:;"
                + " connect-src 'self'; font-src 'self'; object-src 'none'; base-uri 'none'; form-action 'self';"
                + " frame-ancestors 'none'";
    }
}

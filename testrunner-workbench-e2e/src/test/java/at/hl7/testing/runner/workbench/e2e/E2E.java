package at.hl7.testing.runner.workbench.e2e;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Whether the browser tests run, and how (ADR-0039). The module is part of every build and every IDE project, but the tests
 * run only when asked – the Maven profile {@code e2e}, {@code -Dworkbench.e2e=true} or the environment variable
 * {@code WORKBENCH_E2E=true} (set it in the run configuration of the IDE) – because they need a browser: otherwise every
 * test is skipped, with that reason.
 *
 * <ul>
 *   <li>{@code workbench.e2e.browser}: {@code chromium} (default; Playwright downloads it once), {@code chrome} or
 *       {@code msedge} (the one installed on this machine, nothing is downloaded), {@code firefox}, {@code webkit}</li>
 *   <li>{@code workbench.e2e.headed=true}: show the window, to watch a test or to debug it</li>
 *   <li>{@code workbench.e2e.output}: where the traces of failed tests are written (a Maven build sets it)</li>
 * </ul>
 */
public final class E2E {

    private E2E() {
    }

    public static boolean enabled() {
        return flag("workbench.e2e", "WORKBENCH_E2E");
    }

    static boolean headed() {
        return flag("workbench.e2e.headed", "WORKBENCH_E2E_HEADED");
    }

    static String browser() {
        String browser = System.getProperty("workbench.e2e.browser", System.getenv("WORKBENCH_E2E_BROWSER"));
        return browser == null || browser.isBlank() ? "chromium" : browser.trim().toLowerCase(Locale.ROOT);
    }

    static Path output() {
        return Path.of(System.getProperty("workbench.e2e.output", "target/e2e"));
    }

    private static boolean flag(String property, String variable) {
        return "true".equalsIgnoreCase(System.getProperty(property)) || "true".equalsIgnoreCase(System.getenv(variable));
    }
}

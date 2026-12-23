package at.hl7.testing.runner.workbench.e2e;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Tracing;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A test that drives the workbench in a browser (ADR-0039): a fresh browser context – so no cookie – and a page per test, the
 * running workbench, and what every test is also held to:
 *
 * <ul>
 *   <li>no violation of the <b>content security policy</b>: the page is served with a strict one (ADR-0031), and a test
 *       that passes while the browser blocks something is a test that hides a bug</li>
 *   <li>no <b>error of the page</b> – an uncaught exception, an error in the console (a failed request is not one: a test that
 *       expects a refusal sees it on the page)</li>
 * </ul>
 *
 * A test that expects either asks for it with {@link #takeViolations()}. The trace of a test that failed is written to
 * {@code target/e2e/}; open it with {@code npx playwright show-trace <file>}.
 */
@ExtendWith(BrowserTest.Lifecycle.class)
abstract class BrowserTest {

    private static Playwright playwright;
    private static Browser browser;

    RunningWorkbench workbench;
    BrowserContext context;
    Page page;
    /** What the page asked a person to confirm – a dialog is accepted, as a person does. */
    final List<String> dialogs = new CopyOnWriteArrayList<>();
    private final List<String> problems = new CopyOnWriteArrayList<>();

    private static synchronized Browser browser() {
        if (browser == null) {
            playwright = Playwright.create();
            BrowserType type = switch (E2E.browser()) {
                case "firefox" -> playwright.firefox();
                case "webkit" -> playwright.webkit();
                default -> playwright.chromium();
            };
            BrowserType.LaunchOptions options = new BrowserType.LaunchOptions().setHeadless(!E2E.headed());
            if (E2E.browser().equals("chrome") || E2E.browser().equals("msedge")) {
                options.setChannel(E2E.browser());
            }
            browser = type.launch(options);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                browser.close();
                playwright.close();
            }));
        }
        return browser;
    }

    /** Opens the workbench by the link it prints – the token is turned into a cookie and dropped from the address. */
    void open() {
        page.navigate(workbench.link());
        page.locator("wb-app header strong").waitFor();
    }

    /** Opens the page of an address inside the workbench, e.g. {@code #/author/my-suite/fixtures}. */
    void open(String hash) {
        open();
        page.evaluate("hash => { window.location.hash = hash; }", hash);
    }

    /**
     * The violations of the content security policy and the errors of the page since the last call – which a test that
     * provokes one asserts, and which no longer fail it.
     */
    List<String> takeViolations() {
        List<String> taken = new ArrayList<>(problems);
        problems.clear();
        Object inPage = page.evaluate("() => { const v = window.__cspViolations || []; window.__cspViolations = []; return v; }");
        if (inPage instanceof List<?> list) {
            list.forEach(v -> taken.add(String.valueOf(v)));
        }
        return taken;
    }

    /** The text of a CodeMirror editor: what is in the document, not what is scrolled into view. */
    static String editorText(Locator editor) {
        return editor.locator(".cm-content").evaluate(
                "el => [...el.querySelectorAll('.cm-line')].map(line => line.textContent).join('\\n')").toString();
    }

    /** Replaces everything in a CodeMirror editor, as a person does who selects all and pastes. */
    void paste(Locator editor, String text) {
        Locator content = editor.locator(".cm-content");
        content.click();
        page.keyboard().press("ControlOrMeta+A");
        page.keyboard().insertText(text);
    }

    /**
     * The input, text area or list that follows the label that starts with this text – the workbench's forms put a label
     * directly before its field.
     */
    Locator field(Locator within, String label) {
        // the selector holds a CSS string around a regular expression: a special character is escaped for both
        String regex = label.replaceAll("[\\\\^$.*+?()\\[\\]{}|]", "\\\\\\\\$0");
        String start = ":text-matches(\"^" + regex + "\")";
        return within.locator("label" + start + " + input, label" + start + " + textarea, label" + start + " + select").first();
    }

    /**
     * Whether the test runs at all – an extension, because {@code @EnabledIf} on this base class is not seen by the classes that
     * extend it – and what wires a page to a context's traces and problems for every test.
     */
    static final class Lifecycle implements ExecutionCondition, BeforeEachCallback, AfterTestExecutionCallback, AfterEachCallback {

        @Override
        public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext extension) {
            return E2E.enabled() ? ConditionEvaluationResult.enabled("browser tests are on")
                    : ConditionEvaluationResult.disabled("browser tests are opt-in: -Dworkbench.e2e=true or WORKBENCH_E2E=true (ADR-0039)");
        }

        @Override
        public void beforeEach(ExtensionContext extension) {
            BrowserTest test = (BrowserTest) extension.getRequiredTestInstance();
            test.workbench = RunningWorkbench.get();
            test.context = browser().newContext(new Browser.NewContextOptions().setViewportSize(1280, 900).setLocale("en-US"));
            test.context.setDefaultTimeout(10_000);
            test.context.tracing().start(new Tracing.StartOptions().setScreenshots(true).setSnapshots(true));
            // the browser tells a page that a script or a style was blocked; a test sees it after what it did
            test.context.addInitScript("""
                    window.__cspViolations = [];
                    document.addEventListener('securitypolicyviolation', e => window.__cspViolations.push(
                        'Content security policy: ' + e.violatedDirective + ' blocked ' + (e.blockedURI || 'inline')
                        + ' at ' + e.sourceFile + ':' + e.lineNumber));
                    """);
            test.page = test.context.newPage();
            test.page.onDialog(dialog -> {
                test.dialogs.add(dialog.message());
                dialog.accept();
            });
            test.page.onPageError(error -> test.problems.add("Page error: " + error));
            test.page.onConsoleMessage(message -> {
                // a refused request is logged by the browser as an error; the page shows it, and a test expects it
                if (message.type().equals("error") && !message.text().startsWith("Failed to load resource")) {
                    test.problems.add("Console error: " + message.text());
                }
            });
        }

        @Override
        public void afterTestExecution(ExtensionContext extension) throws IOException {
            BrowserTest test = (BrowserTest) extension.getRequiredTestInstance();
            boolean failed = extension.getExecutionException().isPresent();
            if (failed) {
                Path output = E2E.output();
                Files.createDirectories(output);
                String name = extension.getRequiredTestClass().getSimpleName() + "." + extension.getRequiredTestMethod().getName();
                test.context.tracing().stop(new Tracing.StopOptions().setPath(output.resolve(name + ".zip")));
                test.page.screenshot(new Page.ScreenshotOptions().setPath(output.resolve(name + ".png")).setFullPage(true));
            } else {
                test.context.tracing().stop();
                assertThat(test.takeViolations()).as("what the browser blocked or logged as an error").isEmpty();
            }
        }

        @Override
        public void afterEach(ExtensionContext extension) {
            BrowserTest test = (BrowserTest) extension.getRequiredTestInstance();
            test.context.close();
        }
    }
}

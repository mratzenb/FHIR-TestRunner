package at.hl7.testing.runner.workbench.web;

import jakarta.annotation.Nonnull;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import java.util.Arrays;

/**
 * The workbench (ADR-0028): a local web application to explore a server, configure servers, IGs and suites, and – in the
 * phases after this one – author and run TestScripts.
 *
 * <pre>
 * java -jar testrunner-workbench-web-exec.jar [--workspace=&lt;dir&gt;] [--server.port=8100] [--workbench.token=…]
 * </pre>
 *
 * It listens on loopback only and prints the link to open, with an access token that is new at every start unless
 * {@code workbench.token} fixes it (ADR-0031).
 */
@SpringBootApplication
@EnableConfigurationProperties(WorkbenchProperties.class)
public class WorkbenchApplication {

    public static void main(@Nonnull String[] args) {
        SpringApplication.run(WorkbenchApplication.class, translate(args));
    }

    /** {@code --workspace=<dir>} and {@code --workspace <dir>} are {@code --workbench.workspace=<dir>}. */
    static String[] translate(String[] args) {
        return Arrays.stream(args).map(arg -> arg.startsWith("--workspace=")
                ? "--workbench.workspace=" + arg.substring("--workspace=".length()) : arg).toArray(String[]::new);
    }
}

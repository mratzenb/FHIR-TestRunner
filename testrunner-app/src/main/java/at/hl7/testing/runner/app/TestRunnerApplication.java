package at.hl7.testing.runner.app;

import at.hl7.testing.runner.core.engine.ConfigurationException;
import jakarta.annotation.Nonnull;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Command line entry point.
 *
 * <pre>
 * java -jar testrunner-app.jar --config=my-run.yml [--check | --list] [--testscript=*patient*] [--test=read]
 *     [--novalidator] [--testrunner.execution.parallelism=4] ...
 * </pre>
 *
 * Short options:
 * <ul>
 *   <li>{@code --config=<file>} adds a configuration file to the Spring Boot configuration
 *       ({@code --spring.config.additional-location=file:<file>});</li>
 *   <li>{@code --novalidator}: {@code --testrunner.validation.enabled=false};</li>
 *   <li>{@code --check}: {@code --testrunner.mode=check} – load and check the TestScripts, send nothing;</li>
 *   <li>{@code --list}: {@code --testrunner.mode=list} – print what would run, send and write nothing;</li>
 *   <li>{@code --testscript=<glob>}: one more entry of {@code testrunner.select.test-scripts} (file name,
 *       {@code TestScript.name} or url); may be repeated, or several globs separated by commas;</li>
 *   <li>{@code --test=<glob>}: one more entry of {@code testrunner.select.tests} (test name); likewise.</li>
 * </ul>
 * Each also works as {@code --option value}. Any other option without a dot in its name, and any argument that is no
 * option, is refused: a misspelled {@code --testscript} would run every TestScript. Any property can also be given as argument, system property or
 * environment variable ({@code TESTRUNNER_FHIRSERVER_BASEURL}).
 *
 * <p>Exit codes: 0 every TestScript passed, 1 at least one failed or had an error, 2 the configuration is invalid or
 * the application does not start, 3 TestScripts were skipped – by default only when every TestScript was, see
 * {@link RunCommand.ExitOnSkip}.
 */
@SpringBootApplication
public class TestRunnerApplication {

    private static final List<String> OPTIONS_WITH_VALUE = List.of("--config", "--testscript", "--test");

    /** The options of Spring Boot without a dot: more of its own log output. */
    private static final Set<String> SPRING_SWITCHES = Set.of("--debug", "--trace");

    public static void main(@Nonnull String[] args) {
        System.exit(run(args));
    }

    /**
     * Runs the application and returns its exit code. An application that does not start – a missing or unreadable
     * configuration file, a value of the wrong type – ran nothing: {@link RunCommand#EXIT_INVALID_CONFIGURATION}, not the
     * 1 of Java and Spring Boot, which says that a test failed. Spring Boot has logged the reason.
     */
    static int run(String... args) {
        String[] properties;
        try {
            properties = translate(args);
        } catch (ConfigurationException e) {
            System.err.println(e.getMessage()); // the logging starts with Spring Boot
            return RunCommand.EXIT_INVALID_CONFIGURATION;
        }
        SpringApplication application = new SpringApplication(TestRunnerApplication.class);
        Started started = new Started();
        application.addListeners(started);
        ConfigurableApplicationContext context;
        try {
            context = application.run(properties);
        } catch (RuntimeException e) {
            return started.published ? RunCommand.EXIT_FAILED : RunCommand.EXIT_INVALID_CONFIGURATION;
        }
        return SpringApplication.exit(context);
    }

    /**
     * Expands the short options into Spring Boot properties.
     *
     * @throws ConfigurationException if an argument is neither an option of the runner nor a property
     */
    static String[] translate(String[] args) {
        List<String> translated = new ArrayList<>();
        List<String> testScripts = new ArrayList<>();
        List<String> tests = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.equals("--config") && i + 1 < args.length) {
                translated.add("--spring.config.additional-location=" + location(args[++i]));
            } else if (arg.startsWith("--config=")) {
                translated.add("--spring.config.additional-location=" + location(arg.substring("--config=".length())));
            } else if (arg.equals("--novalidator")) {
                translated.add("--testrunner.validation.enabled=false");
            } else if (arg.equals("--check")) {
                translated.add("--testrunner.mode=check");
            } else if (arg.equals("--list")) {
                translated.add("--testrunner.mode=list");
            } else if (arg.equals("--testscript") && i + 1 < args.length) {
                testScripts.addAll(patterns(args[++i]));
            } else if (arg.startsWith("--testscript=")) {
                testScripts.addAll(patterns(arg.substring("--testscript=".length())));
            } else if (arg.equals("--test") && i + 1 < args.length) {
                tests.addAll(patterns(args[++i]));
            } else if (arg.startsWith("--test=")) {
                tests.addAll(patterns(arg.substring("--test=".length())));
            } else if (isProperty(arg)) {
                translated.add(arg);
            } else {
                problems.add(problem(arg));
            }
        }
        if (!problems.isEmpty()) {
            throw new ConfigurationException(problems);
        }
        // indexed, so that each glob stays one entry even with a comma inside a property value
        for (int i = 0; i < testScripts.size(); i++) {
            translated.add("--testrunner.select.test-scripts[" + i + "]=" + testScripts.get(i));
        }
        for (int i = 0; i < tests.size(); i++) {
            translated.add("--testrunner.select.tests[" + i + "]=" + tests.get(i));
        }
        return translated.toArray(String[]::new);
    }

    /** Whether Spring Boot reads {@code arg}: {@code --a.property=value}, or one of its switches. */
    private static boolean isProperty(String arg) {
        String name = arg.split("=", 2)[0];
        return SPRING_SWITCHES.contains(name) || name.startsWith("--") && name.contains(".");
    }

    private static String problem(String arg) {
        if (OPTIONS_WITH_VALUE.contains(arg)) {
            return arg + " needs a value: " + arg + "=<value>";
        }
        return "Unknown argument '" + arg + "'; the options are " + String.join("=<value>, ", OPTIONS_WITH_VALUE)
                + "=<value>, --novalidator, --check, --list and --<property>=<value>, e.g. --testrunner.execution.parallelism=4";
    }

    /** The globs of one option value: separated by commas, blanks around them removed. */
    private static List<String> patterns(String value) {
        return Arrays.stream(value.split(",")).map(String::trim).filter(p -> !p.isEmpty()).toList();
    }

    /** Whether the application has started: every bean is there, {@link RunCommand} is called next. */
    private static final class Started implements ApplicationListener<ApplicationStartedEvent> {

        private boolean published;

        @Override
        public void onApplicationEvent(@Nonnull ApplicationStartedEvent event) {
            published = true;
        }
    }

    private static String location(String path) {
        return path.contains(":") && !path.matches("^[A-Za-z]:\\\\.*") ? path : "file:" + path;
    }
}

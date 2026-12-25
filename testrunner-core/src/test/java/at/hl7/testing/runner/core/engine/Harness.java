package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.config.ExecutionConfig;
import at.hl7.testing.runner.core.config.FhirServerConfig;
import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.OAuth2Config;
import at.hl7.testing.runner.core.config.ReferenceRewriting;
import at.hl7.testing.runner.core.config.ReportingConfig;
import at.hl7.testing.runner.core.config.RunConfiguration;
import at.hl7.testing.runner.core.config.SelectConfig;
import at.hl7.testing.runner.core.config.SuiteConfig;
import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.http.JdkHttpTransport;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.report.TestScriptResult;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.ProfileValidator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs TestScript models through the real {@link TestRunner}: each model is written as a file whose content is
 * its key, the {@link StubVersionSupport} hands the model back. Fixture resources go to Example_Instances.
 *
 * <p>The TestScripts added with {@link #add} form the suite {@code suite}; those added with {@link #addSerial} the
 * suite {@code serial}, which has {@code parallel = false} and comes first.
 */
final class Harness {

    private final Path dir;
    private final Map<String, TestScript> scripts = new LinkedHashMap<>();
    private ProfileValidator validator = ProfileValidator.DISABLED;
    private int parallelism = 1;
    private boolean serialSuite;
    private String fhirBase;
    private OAuth2Config oauth2;
    private ReferenceRewriting rewriting;
    private Duration timeout;
    private Duration testScriptTimeout;
    private Boolean failFast;
    private boolean validateTestScripts;
    private List<String> formats = List.of("junit", "summary", "json");
    private SelectConfig select;
    private RunControl control;
    private final Map<Integer, FhirServerConfig> fhirServers = new LinkedHashMap<>();
    private final Map<String, Error> failing = new LinkedHashMap<>();
    private final List<RunListener> listeners = new ArrayList<>();

    Harness(Path dir, String fhirBase) {
        this.dir = dir;
        this.fhirBase = fhirBase;
        try {
            Files.createDirectories(dir.resolve("suite/Test_Scripts"));
            Files.createDirectories(dir.resolve("suite/Example_Instances"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Harness add(String name, TestScript script) {
        scripts.put(name, script);
        write("suite/Test_Scripts/" + name + ".json", name);
        return this;
    }

    /** Adds a TestScript to the suite with {@code parallel = false}; its fixtures are in the same folder. */
    Harness addSerial(String name, TestScript script) {
        serialSuite = true;
        scripts.put(name, script);
        try {
            Files.createDirectories(dir.resolve("serial/Test_Scripts"));
            Files.createDirectories(dir.resolve("serial/Example_Instances"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        write("serial/Test_Scripts/" + name + ".json", name);
        return this;
    }

    /** Writes the resource of fixture {@code fixtureId} (see {@link Scripts.Builder#fixture}). */
    Harness resource(String fixtureId, String json) {
        write("suite/Example_Instances/file-of-" + fixtureId + ".json", json);
        return this;
    }

    /** Writes an Example Instance under its own file name, e.g. {@code CapabilityStatement-needs-read.json}. */
    Harness exampleInstance(String fileName, String json) {
        write("suite/Example_Instances/" + fileName, json);
        return this;
    }

    Harness validator(ProfileValidator validator) {
        this.validator = validator;
        return this;
    }

    Harness parallelism(int parallelism) {
        this.parallelism = parallelism;
        return this;
    }

    Harness rewriteReferences(ReferenceRewriting rewriting) {
        this.rewriting = rewriting;
        return this;
    }

    /** {@code execution.timeout}, {@code execution.test-script-timeout} and {@code execution.fail-fast}. */
    Harness limits(Duration timeout, Duration testScriptTimeout, boolean failFast) {
        this.timeout = timeout;
        this.testScriptTimeout = testScriptTimeout;
        this.failFast = failFast;
        return this;
    }

    /** The control of the next run, e.g. to cancel it from another thread; default a new one per run. */
    Harness control(RunControl control) {
        this.control = control;
        return this;
    }

    /** Loading the TestScript added as {@code name} throws {@code error}, like a bug in a FHIR version module. */
    Harness failingOn(String name, Error error) {
        failing.put(name, error);
        return this;
    }

    Harness listener(RunListener listener) {
        listeners.add(listener);
        return this;
    }

    /** {@code validation.validate-test-scripts}: the validator set with {@link #validator} checks every TestScript. */
    Harness validateTestScripts() {
        this.validateTestScripts = true;
        return this;
    }

    /** {@code select.test-scripts} and {@code select.tests}; {@code null} for all. */
    Harness select(List<String> testScripts, List<String> tests) {
        this.select = new SelectConfig(testScripts, tests);
        return this;
    }

    /** {@code reporting.formats}; default junit, summary and json. */
    Harness formats(String... formats) {
        this.formats = List.of(formats);
        return this;
    }

    Harness oauth2(OAuth2Config oauth2) {
        this.oauth2 = oauth2;
        return this;
    }

    Harness noServer() {
        this.fhirBase = null;
        return this;
    }

    /** {@code suites[n].fhir-servers.<destination>} of the suite {@code suite}. */
    Harness destination(int index, FhirServerConfig server) {
        fhirServers.put(index, server);
        return this;
    }

    RunResult run() {
        return call(TestRunner::run);
    }

    /** What a run would run ({@link TestRunner#list}). */
    List<TestRunner.Listed> list() {
        List<List<TestRunner.Listed>> listed = new ArrayList<>();
        call((runner, configuration, control) -> {
            listed.add(runner.list(configuration));
            return null;
        });
        return listed.getFirst();
    }

    /** Checks the TestScripts instead of running them ({@link TestRunner#check}). */
    RunResult check() {
        return call(TestRunner::check);
    }

    private interface Call {
        RunResult apply(TestRunner runner, RunConfiguration configuration, RunControl control);
    }

    private RunResult call(Call call) {
        List<SuiteConfig> suites = new ArrayList<>();
        if (serialSuite) {
            suites.add(new SuiteConfig(null, "R4", dir.resolve("serial"), null, Path.of("../suite/Example_Instances"),
                    null, null, null, null, false, null, null));
        }
        suites.add(SuiteConfig.of(dir.resolve("suite"), "R4").withFhirServers(fhirServers));
        RunConfiguration configuration = new RunConfiguration(
                new FhirServerConfig(FhirServerConfig.of(fhirBase).baseUrl(), Map.of(), oauth2), suites,
                HttpConfig.defaults(),
                new ExecutionConfig(parallelism, rewriting, timeout, testScriptTimeout, failFast),
                validateTestScripts ? ValidationConfig.defaults() : ValidationConfig.disabled(),
                new ReportingConfig(dir.resolve("results"), formats, true, false, null, null),
                null, select);
        try (JdkHttpTransport transport = new JdkHttpTransport(HttpConfig.defaults())) {
            FhirVersionRegistry versions = new FhirVersionRegistry(List.of(new StubVersionSupport(body -> {
                Error error = failing.get(body.text().trim());
                if (error != null) {
                    throw error;
                }
                return scripts.get(body.text().trim());
            })));
            TestRunner runner = new TestRunner(versions, transport, validator, TestRunners.defaultReportWriters(versions),
                    listeners, Clock.systemDefaultZone());
            RunControl next = control != null ? control : new RunControl();
            control = null;
            return call.apply(runner, configuration, next);
        }
    }

    /** Runs and returns the result of the only TestScript. */
    TestScriptResult runOne() {
        RunResult result = run();
        return result.testScripts().getFirst();
    }

    private void write(String file, String content) {
        try {
            Files.writeString(dir.resolve(file), content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

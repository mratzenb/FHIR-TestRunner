package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.config.ExecutionConfig;
import at.hl7.testing.runner.core.config.FhirServerConfig;
import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import at.hl7.testing.runner.core.config.ReportingConfig;
import at.hl7.testing.runner.core.config.RunConfiguration;
import at.hl7.testing.runner.core.config.SelectConfig;
import at.hl7.testing.runner.core.config.SuiteConfig;
import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.engine.TestRunner;
import at.hl7.testing.runner.core.engine.TestRunners;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.testsupport.SampleData;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Runs TestScripts against the lab server with the real {@link TestRunner}: the same engine, version detection,
 * FHIRPath, JSONPath/XPath, fixtures and reports as the application, with profile validation by the runner switched
 * off (the server validates; that is what the lab looks at).
 *
 * <p>Everything a run writes is below {@code target/lab-results/<name>/run_<timestamp>/} ({@link LabResult}), and
 * {@code target/lab-results/latest} points at the last run. The Example Instances come from
 * {@code testdata/r4/Example_Instances}.
 */
public final class Lab {

    /** Where the results of all runs are written; relative to the working directory, i.e. the module folder. */
    static final Path RESULTS = Path.of("target", "lab-results").toAbsolutePath();

    private final LabServer server;
    private final TestRunner runner = TestRunners.create(HttpConfig.defaults(), ProfileValidator.DISABLED);

    private Lab(LabServer server) {
        this.server = server;
    }

    /** A lab on the lab server; skips the calling test if there is no server ({@link LabServer#connect()}). */
    public static Lab connect() {
        return new Lab(LabServer.connect());
    }

    public LabServer server() {
        return server;
    }

    /** Runs the script: written as a TestScript file of a suite, run, reported on the console. */
    public LabResult run(LabScript script) {
        Path suite = RESULTS.resolve(script.name()).resolve("suite");
        script.writeTo(suite);
        return run(script.name(), suite);
    }

    /**
     * Runs the TestScripts of a suite folder ({@code Test_Scripts/} below {@code suite}), e.g. a hand-written one such as
     * {@code testdata/lab}; Example Instances of the suite itself, or else those of AT Core.
     */
    public LabResult run(String name, Path suite) {
        Path examples = Files.isDirectory(suite.resolve("Example_Instances"))
                ? suite.resolve("Example_Instances") : SampleData.r4().resolve("Example_Instances");
        SuiteConfig suiteConfig = new SuiteConfig(name, "R4", suite.toAbsolutePath(), null, examples, null, null, null,
                null, null, null, null);
        ReportingConfig reporting = new ReportingConfig(RESULTS.resolve(name),
                List.of(ReportingConfig.SUMMARY, ReportingConfig.JSON, ReportingConfig.HTML), true, false, null, null);
        RunConfiguration configuration = new RunConfiguration(FhirServerConfig.of(server.baseUrl().toString()),
                List.of(suiteConfig), HttpConfig.defaults(), ExecutionConfig.defaults(), ValidationConfig.disabled(),
                reporting, PackagesConfig.defaults(), SelectConfig.all());
        RunResult result = runner.run(configuration);
        pointLatestAt(result.runDirectory());
        return new LabResult(name, result).print();
    }

    /** {@code target/lab-results/latest}: a link to the folder of the last run, for a bookmark or a quick look. */
    private static void pointLatestAt(Path runDirectory) {
        Path latest = RESULTS.resolve("latest");
        try {
            Files.deleteIfExists(latest);
            Files.createSymbolicLink(latest, runDirectory);
        } catch (IOException | UnsupportedOperationException e) {
            // a convenience only, e.g. no symbolic links on this file system
        }
    }

    /** Reads a text file, e.g. a response of the communication log. */
    static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }
}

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
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.report.RunResult;
import at.hl7.testing.runner.core.spi.ProfileValidator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Runs TestScripts against the lab server of a FHIR version with the real {@link TestRunner}: the same engine, version
 * detection, FHIRPath, JSONPath/XPath, fixtures and reports as the application, with profile validation by the runner
 * switched off (the server validates; that is what the lab looks at).
 *
 * <p>A {@link LabScript} has no version of its own: {@link #run(LabScript)} writes it as a TestScript of the lab's
 * version, so the same experiment runs on R4 and R5. Everything a run writes is below
 * {@code target/lab-results/<r4|r5>/<name>/run_<timestamp>/} ({@link LabResult}), and {@code target/lab-results/latest}
 * points at the last run. The Example Instances come from {@code testdata/r4/Example_Instances} or
 * {@code testdata/r5/Example_Instances}.
 */
public final class Lab {

    /** Where the results of all runs are written; relative to the working directory, i.e. the module folder. */
    static final Path RESULTS = Path.of("target", "lab-results").toAbsolutePath();

    private final LabServer server;
    private final TestRunner runner = TestRunners.create(HttpConfig.defaults(), ProfileValidator.DISABLED);

    private Lab(LabServer server) {
        this.server = server;
    }

    /** A lab on the R4 lab server; skips the calling test if there is no server ({@link LabServer#connect()}). */
    public static Lab connect() {
        return connect(FhirVersion.R4);
    }

    /** A lab on the lab server of a version; skips the calling test if there is none ({@link LabServer#connect(FhirVersion)}). */
    public static Lab connect(FhirVersion version) {
        return new Lab(LabServer.connect(version));
    }

    public LabServer server() {
        return server;
    }

    public FhirVersion version() {
        return server.version();
    }

    /** Where the results of this version are written: {@code target/lab-results/r4} or {@code …/r5}. */
    static Path results(FhirVersion version) {
        return RESULTS.resolve(version.name().toLowerCase(Locale.ROOT));
    }

    /** Runs the script: written as a TestScript (of the version of this lab) of a suite, run, reported on the console. */
    public LabResult run(LabScript script) {
        Path suite = results(version()).resolve(script.name()).resolve("suite");
        script.writeTo(suite, version());
        return run(script.name(), suite);
    }

    /**
     * Runs the TestScripts of a suite folder ({@code Test_Scripts/} below {@code suite}), e.g. a hand-written one such as
     * {@code testdata/lab}; they must be TestScripts of the version of this lab. Example Instances of the suite itself,
     * or else those of AT Core.
     */
    public LabResult run(String name, Path suite) {
        Path examples = Files.isDirectory(suite.resolve("Example_Instances"))
                ? suite.resolve("Example_Instances") : server.exampleInstances();
        SuiteConfig suiteConfig = new SuiteConfig(name, version().name(), suite.toAbsolutePath(), null, examples, null,
                null, null, null, null, null, null);
        ReportingConfig reporting = new ReportingConfig(results(version()).resolve(name),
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

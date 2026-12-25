package at.hl7.testing.runner.workbench;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.http.JdkHttpTransport;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.testsupport.FakePackageServer;
import at.hl7.testing.runner.workbench.explore.EvaluationLimits;
import at.hl7.testing.runner.workbench.generate.GenerationSettings;
import at.hl7.testing.runner.workbench.generator.Generator;
import at.hl7.testing.runner.workbench.validate.ValidatorBackends;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A workbench on a temporary workspace with a package registry of its own ({@link FakePackageServer}) and two small IGs of
 * the tests' own, {@code example.ig} and {@code other.ig}: none of them is AT Core, so that a hidden dependency on one IG
 * fails here (ADR-0036). The environment of the server profiles is a map the test fills.
 */
public final class WorkbenchFixture implements AutoCloseable {

    public static final String EXAMPLE_PATIENT = "http://example.org/fhir/StructureDefinition/example-patient";
    public static final String EXAMPLE_ADDRESS = "http://example.org/fhir/StructureDefinition/example-address";
    public static final String OTHER_OBSERVATION = "http://other.example.org/fhir/StructureDefinition/other-observation";

    public final Path workspace;
    public final Path cache;
    public final FakePackageServer packages = FakePackageServer.start();
    public final Map<String, String> environment = new ConcurrentHashMap<>();
    public final Workbench workbench;

    public WorkbenchFixture(Path workspace, Path cache) {
        this(workspace, cache, EvaluationLimits.defaults());
    }

    public WorkbenchFixture(Path workspace, Path cache, EvaluationLimits limits) {
        this(workspace, cache, limits, ValidatorBackends.of(ValidationConfig.disabled()), List.of(), null);
    }

    /** A workbench whose validators and generator adapters are the ones given. */
    public WorkbenchFixture(Path workspace, Path cache, ValidatorBackends backends, List<Generator> adapters,
                            GenerationSettings generation) {
        this(workspace, cache, EvaluationLimits.defaults(), backends, adapters, generation);
    }

    /**
     * A workbench with the clock given: the default is a fixed instant, and a run's folder is named after its start, so a test that
     * runs twice needs a clock that moves.
     */
    public WorkbenchFixture(Path workspace, Path cache, ValidatorBackends backends, Clock clock) {
        this(workspace, cache, EvaluationLimits.defaults(), backends, List.of(), null, clock);
    }

    private WorkbenchFixture(Path workspace, Path cache, EvaluationLimits limits, ValidatorBackends backends,
                             List<Generator> adapters, GenerationSettings generation) {
        this(workspace, cache, limits, backends, adapters, generation,
                Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneOffset.UTC));
    }

    private WorkbenchFixture(Path workspace, Path cache, EvaluationLimits limits, ValidatorBackends backends,
                             List<Generator> adapters, GenerationSettings generation, Clock clock) {
        this.workspace = workspace;
        this.cache = cache;
        packages.publish("example.ig", "1.0.0", exampleIg("1.0.0", "4.0.1"));
        packages.publish("example.ig", "2.0.0", exampleIg("2.0.0", "5.0.0"));
        packages.publish("other.ig", "1.0.0", otherIg("1.0.0"));
        WorkbenchConfig config = new WorkbenchConfig(workspace, new PackagesConfig(cache, packages.registry(),
                packages.ciBuild()), HttpConfig.defaults(), null, limits, null, generation);
        JdkHttpTransport transport = new JdkHttpTransport(new HttpConfig(null, null, false));
        workbench = Workbench.create(config, transport, FhirVersionRegistry.fromServiceLoader(), clock, environment::get,
                transport, backends, adapters);
    }

    public static String definition(String id, String url, String name, String type, String kind, String derivation) {
        return """
                {"resourceType":"StructureDefinition","id":"%s","url":"%s","version":"1.0.0","name":"%s",
                 "status":"active","kind":"%s","abstract":false,"type":"%s","derivation":"%s",
                 "snapshot":{"element":[{"id":"%s"}]}}""".formatted(id, url, name, kind, type, derivation, type);
    }

    /** {@code example.ig}: a profile of Patient and one of Address; the version decides the FHIR version. */
    public static byte[] exampleIg(String version, String fhirVersion) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("StructureDefinition-example-patient.json", definition("example-patient", EXAMPLE_PATIENT,
                "ExamplePatient", "Patient", "resource", "constraint"));
        files.put("StructureDefinition-example-address.json", definition("example-address", EXAMPLE_ADDRESS,
                "ExampleAddress", "Address", "complex-type", "constraint"));
        return FakePackageServer.archive("example.ig", version, fhirVersion, Map.of(), files);
    }

    /** {@code other.ig}: a profile of Observation. */
    public static byte[] otherIg(String version) {
        return FakePackageServer.archive("other.ig", version, "4.0.1", Map.of(), Map.of(
                "StructureDefinition-other-observation.json", definition("other-observation", OTHER_OBSERVATION,
                        "OtherObservation", "Observation", "resource", "constraint")));
    }

    /** What an IG folder holds: the same profile of Patient as {@code example.ig}, for a second origin of one URL. */
    public static void writeIgFolder(Path folder, String url) throws IOException {
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("StructureDefinition-local.json"),
                definition("local-patient", url, "LocalPatient", "Patient", "resource", "constraint"));
    }

    @Override
    public void close() {
        workbench.close();
        packages.close();
    }

    /** The ids of a list of strings, for brevity in assertions. */
    public static List<String> ids(String... ids) {
        return List.of(ids);
    }
}

package at.hl7.testing.runner.workbench.generator;

import at.hl7.testing.runner.core.model.Action;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Check;
import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.FixtureDefinition;
import at.hl7.testing.runner.core.model.Operation;
import at.hl7.testing.runner.core.model.TestDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.spi.AuthoringInfo;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.FhirVersionSupport;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * A generator for tests – the reference implementation of the contract, so that the workbench is built and tested without
 * the library of another project (ADR-0037). For a resource type it makes a TestScript that creates {@code count} fixtures
 * and the fixture files it refers to, written with the encoder of the FHIR version; what it makes depends on the seed only.
 *
 * <p>Options for the tests that need something to go wrong or to take time: {@code invalidLast} marks the last fixture as
 * meant to be invalid, {@code delayMillis} makes it work for that long (in slices, checking for cancellation), {@code fail}
 * makes it throw, {@code artifacts} sets how many fixtures there are in the result of a generator that is too big.
 */
public final class FakeGenerator implements Generator {

    public static final String ID = "fake";

    private static final GeneratorInfo INFO = new GeneratorInfo(ID, "Fake generator",
            "Makes a TestScript that creates some fixtures of a resource type, for tests.", "1.0",
            Set.of(TargetKind.RESOURCE_TYPE), Set.of(FhirVersion.R4, FhirVersion.R5), List.of(
            new GeneratorOption("count", "Fixtures", "How many fixtures the TestScript creates.",
                    GeneratorOption.OptionType.INTEGER, "1", List.of(), false),
            new GeneratorOption("invalidLast", "Last fixture invalid", "Mark the last fixture as meant to be invalid.",
                    GeneratorOption.OptionType.BOOLEAN, "false", List.of(), false),
            new GeneratorOption("delayMillis", "Delay", "Work for this long, in milliseconds.",
                    GeneratorOption.OptionType.INTEGER, "0", List.of(), false),
            new GeneratorOption("fail", "Fail", "Throw a GenerationException.", GeneratorOption.OptionType.BOOLEAN,
                    "false", List.of(), false)), true, true);

    private final FhirVersionRegistry versions = FhirVersionRegistry.fromServiceLoader();
    private Map<String, String> settings = Map.of();

    @Override
    public GeneratorInfo info() {
        return INFO;
    }

    @Override
    public void configure(Map<String, String> newSettings) {
        settings = Map.copyOf(newSettings);
    }

    /** The settings the workbench passed in, for tests of the wiring. */
    public Map<String, String> settings() {
        return settings;
    }

    @Override
    public GenerationResult generate(GenerationRequest request, GenerationContext context) {
        context.checkCancelled();
        if (request.flag("fail", false)) {
            throw new GenerationException("The fake generator was told to fail");
        }
        String type = request.target().reference();
        if (request.target().kind() != TargetKind.RESOURCE_TYPE || type == null || !type.matches("[A-Z][A-Za-z]*")) {
            throw new GenerationException("The fake generator takes a resource type, e.g. Patient");
        }
        FhirVersionSupport support = versions.get(request.version()).orElseThrow(() -> new GenerationException(
                "No module for FHIR " + request.version()));
        int count = Integer.parseInt(request.option("count", "1"));
        long delay = Long.parseLong(request.option("delayMillis", "0"));
        for (long waited = 0; waited < delay; waited += 10) {
            context.checkCancelled();
            context.progress("Working", Math.min(1.0, (double) waited / delay));
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GenerationCancelledException();
            }
        }
        Random random = new Random(request.seed() == null ? 0 : request.seed());
        String tag = Integer.toString(random.nextInt(9000) + 1000);
        List<FixtureDefinition> fixtures = new ArrayList<>();
        List<Artifact> artifacts = new ArrayList<>();
        List<Assertion> assertions = new ArrayList<>();
        List<Operation> operations = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            context.checkCancelled();
            String fixtureId = "fixture-" + i;
            fixtures.add(new FixtureDefinition(fixtureId, false, false, type + "/fake-" + tag + "-" + i));
            operations.add(Operation.builder().type("create").resource(type).sourceId(fixtureId)
                    .responseId("created-" + i).build());
            assertions.add(Assertion.builder(new Check.ResponseCode("201")).build());
            Artifact fixture = Artifact.fixture("fixture-" + i, type + "-fake-" + tag + "-" + i + ".json",
                    request.version(), ContentFormat.JSON, "{\"resourceType\":\"" + type + "\",\"id\":\"fake-" + tag
                            + "-" + i + "\"}", List.of("The content is invented: only a resourceType and an id"));
            artifacts.add(i == count && request.flag("invalidLast", false)
                    ? fixture.meantToBeInvalid("A negative example: it has no content a profile would require") : fixture);
        }
        List<Action> actions = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            actions.add(operations.get(i));
            actions.add(assertions.get(i));
        }
        TestScript script = TestScript.builder(request.version()).id("fake-" + tag)
                .url("http://example.org/fhir/TestScript/fake-" + tag).name("Fake" + tag).fixtures(fixtures)
                .tests(List.of(new TestDefinition("create", null, actions))).build();
        String name = "TestScript-fake-" + type.toLowerCase(Locale.ROOT) + "-" + tag + ".json";
        artifacts.addFirst(Artifact.testScript("testscript", name, request.version(), ContentFormat.JSON,
                support.writeTestScript(script, AuthoringInfo.draft().withDescription(
                        "Generated by the fake generator for " + type)).text(),
                List.of("Asserts the status 201 only")));
        context.progress("Done", 1.0);
        if (artifacts.size() > context.maxArtifacts()) {
            throw new GenerationException("The result has " + artifacts.size() + " artifacts, more than the limit of "
                    + context.maxArtifacts() + "; ask for fewer fixtures");
        }
        return new GenerationResult(artifacts, List.of("Everything here is made up for tests"));
    }
}

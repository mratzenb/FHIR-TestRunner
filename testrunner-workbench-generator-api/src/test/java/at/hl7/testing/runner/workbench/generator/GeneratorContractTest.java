package at.hl7.testing.runner.workbench.generator;

import at.hl7.testing.runner.core.engine.TestScriptInspector;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.FhirVersionSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What every generator must do, for the sample requests it gives (ADR-0037). A generator of the workbench and an adapter of
 * another project's library extend this class in their own tests; the workbench's services rely on all of it:
 * <ul>
 *   <li>the declared {@link GeneratorInfo} is complete and consistent;</li>
 *   <li>each artifact is JSON or XML as it says, its name obeys {@link ArtifactNames}, and a TestScript reads with its
 *       version module and passes the checks of a run – including that every fixture it refers to is among the artifacts or is
 *       an Example Instance the request says the suite has ({@link GenerationRequest#existingNames()}, named
 *       {@code Type-id.json}, which the kit stands in for with a minimal resource);</li>
 *   <li>no credential is in a result;</li>
 *   <li>a generator that is cancelled does no work, and the limits of the context are honoured: it stays within them or
 *       throws a {@link GenerationException};</li>
 *   <li>a generator that declares itself deterministic repeats itself.</li>
 * </ul>
 * The class path needs the FHIR version modules the samples use ({@code testrunner-fhir-r4}, {@code -r5}).
 */
public abstract class GeneratorContractTest {

    private static final Pattern SECRET = Pattern.compile("(?i)(authorization\\s*[:=]|bearer\\s+[a-z0-9._~+/=-]{8,}"
            + "|client[_-]?secret|api[_-]?key\\s*[:=])");

    private static final Pattern EXAMPLE_NAME = Pattern.compile("([A-Z][A-Za-z]+)-(.+)\\.(json|xml)");

    @TempDir
    Path folder;

    /** The generator under test, fresh for every test. */
    protected abstract Generator generator();

    /** Requests the generator can answer, at least one; each is run by every test of this class. */
    protected abstract List<GenerationRequest> sampleRequests();

    /** A context with these limits, which the tests can cancel. */
    protected static TestContext context(int maxArtifacts, int maxCharacters) {
        return new TestContext(maxArtifacts, maxCharacters);
    }

    /** What a generator uses while it works, as a test sees it. */
    protected static final class TestContext implements GenerationContext {

        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final List<String> messages = new ArrayList<>();
        private final List<Double> fractions = new ArrayList<>();
        private final int maxArtifacts;
        private final int maxCharacters;

        TestContext(int maxArtifacts, int maxCharacters) {
            this.maxArtifacts = maxArtifacts;
            this.maxCharacters = maxCharacters;
        }

        public void cancel() {
            cancelled.set(true);
        }

        public synchronized List<String> messages() {
            return List.copyOf(messages);
        }

        public synchronized List<Double> fractions() {
            return List.copyOf(fractions);
        }

        @Override
        public synchronized void progress(String message, Double fraction) {
            messages.add(message);
            if (fraction != null) {
                fractions.add(fraction);
            }
        }

        @Override
        public boolean isCancelled() {
            return cancelled.get();
        }

        @Override
        public int maxArtifacts() {
            return maxArtifacts;
        }

        @Override
        public int maxArtifactCharacters() {
            return maxCharacters;
        }
    }

    private GenerationResult run(GenerationRequest request) {
        return generator().generate(request, context(100, 5_000_000));
    }

    @Test
    public void theInfoIsCompleteAndConsistent() {
        GeneratorInfo info = generator().info();

        assertThat(info.id()).matches("[a-z][a-z0-9-]*");
        assertThat(info.label()).isNotBlank();
        assertThat(info.description()).isNotBlank();
        assertThat(info.version()).isNotBlank();
        assertThat(info.accepts()).isNotEmpty();
        assertThat(info.versions()).isNotEmpty();
        Set<String> names = new HashSet<>();
        for (GeneratorOption option : info.options()) {
            assertThat(option.name()).matches("[A-Za-z][A-Za-z0-9]*");
            assertThat(names.add(option.name())).as("option " + option.name() + " is declared once").isTrue();
            assertThat(option.label()).isNotBlank();
            if (option.type() == GeneratorOption.OptionType.CHOICE) {
                assertThat(option.allowedValues()).as("choices of " + option.name()).isNotEmpty();
            }
            assertThat(option.problem(option.defaultValue())).as("the default of " + option.name()).isNull();
        }
        assertThat(generator().info()).as("the same description every time").isEqualTo(info);
    }

    @Test
    public void everySampleRequestIsOneThatTheGeneratorDeclaresItAccepts() {
        GeneratorInfo info = generator().info();

        assertThat(sampleRequests()).isNotEmpty().allSatisfy(request -> {
            assertThat(info.accepts()).contains(request.target().kind());
            assertThat(info.versions()).contains(request.version());
            info.options().forEach(option -> assertThat(option.problem(request.options().get(option.name())))
                    .isNull());
        });
    }

    @Test
    public void everyArtifactIsJsonOrXmlWithAnAcceptableName() {
        for (GenerationRequest request : sampleRequests()) {
            GenerationResult result = run(request);

            assertThat(result.artifacts()).as("a result has artifacts").isNotEmpty();
            Set<String> ids = new HashSet<>();
            Set<String> names = new HashSet<>();
            for (Artifact artifact : result.artifacts()) {
                assertThat(ids.add(artifact.id())).as("artifact id " + artifact.id() + " is unique").isTrue();
                assertThat(names.add(artifact.name())).as("name " + artifact.name() + " is unique").isTrue();
                assertThat(ArtifactNames.problem(artifact.kind(), artifact.name())).isNull();
                assertThat(request.existingNames()).as("no collision with the suite").doesNotContain(artifact.name());
                assertThat(artifact.name().toLowerCase(Locale.ROOT)).endsWith(artifact.format() == ContentFormat.JSON
                        ? ".json" : ".xml");
                String text = artifact.content().stripLeading();
                assertThat(text).as(artifact.name() + " is " + artifact.format())
                        .startsWith(artifact.format() == ContentFormat.JSON ? "{" : "<");
                assertThat(request.version()).as("the version of the artifact").isEqualTo(artifact.version());
                if (artifact.expectation() == Expectation.INVALID) {
                    assertThat(artifact.expectationReason()).as("a fixture meant to be invalid says why").isNotBlank();
                }
            }
        }
    }

    @Test
    public void aTestScriptReadsAndPassesTheChecksOfARunWithItsFixturesAmongTheArtifacts() throws IOException {
        FhirVersionRegistry versions = FhirVersionRegistry.fromServiceLoader();
        for (GenerationRequest request : sampleRequests()) {
            GenerationResult result = run(request);
            Path examples = Files.createTempDirectory(folder, "examples");
            for (String name : request.existingNames()) {
                writeExample(examples, name);
            }
            for (Artifact fixture : result.artifacts()) {
                if (fixture.kind() == ArtifactKind.FIXTURE) {
                    Files.writeString(examples.resolve(fixture.name()), fixture.content());
                }
            }
            for (Artifact artifact : result.artifacts()) {
                if (artifact.kind() != ArtifactKind.TESTSCRIPT) {
                    continue;
                }
                FhirVersionSupport support = versions.get(artifact.version()).orElseThrow();
                Body body = Body.of(artifact.content(), artifact.format().fhirMimeType());
                assertThat(support.check(body).readable()).as(artifact.name() + " is a TestScript of "
                        + artifact.version()).isTrue();

                TestScriptInspector.Inspection inspection = new TestScriptInspector(versions).inspect(body,
                        artifact.version(), List.of(examples));

                assertThat(inspection.problems()).as("what a run would report about " + artifact.name()).isEmpty();
                assertThat(inspection.fixtures()).as("every fixture of " + artifact.name() + " is found").allSatisfy(
                        fixture -> assertThat(fixture.origin()).isNotEqualTo(TestScriptInspector.Origin.MISSING));
            }
        }
    }

    /** The Example Instance of the suite a request names, as a minimal resource: the kit knows its name, not its content. */
    private static void writeExample(Path examples, String name) throws IOException {
        Matcher matcher = EXAMPLE_NAME.matcher(name);
        if (!matcher.matches() || matcher.group(1).equals("TestScript")) {
            return;
        }
        String type = matcher.group(1);
        String id = matcher.group(2);
        Files.writeString(examples.resolve(name), matcher.group(3).equals("json")
                ? "{\"resourceType\":\"" + type + "\",\"id\":\"" + id + "\"}"
                : "<" + type + " xmlns=\"http://hl7.org/fhir\"><id value=\"" + id + "\"/></" + type + ">");
    }

    @Test
    public void noCredentialIsInAResult() {
        for (GenerationRequest request : sampleRequests()) {
            GenerationResult result = run(request);

            List<String> everything = new ArrayList<>(result.notes());
            result.artifacts().forEach(a -> {
                everything.add(a.content());
                everything.add(a.name());
                everything.addAll(a.notes());
            });
            assertThat(everything).noneMatch(text -> SECRET.matcher(text).find());
        }
    }

    @Test
    public void aGeneratorThatIsCancelledDoesNoWork() {
        TestContext context = context(100, 5_000_000);
        context.cancel();
        GenerationRequest request = sampleRequests().getFirst();

        assertThatThrownBy(() -> generator().generate(request, context)).isInstanceOf(GenerationCancelledException.class);
    }

    @Test
    public void theLimitsOfTheContextAreHonoured() {
        GenerationRequest request = sampleRequests().getFirst();
        int count = run(request).artifacts().size();
        if (count < 2) {
            return;
        }

        try {
            GenerationResult limited = generator().generate(request, context(count - 1, 5_000_000));

            assertThat(limited.artifacts()).as("a result within the limit, or no result").hasSizeLessThan(count);
        } catch (GenerationCancelledException e) {
            throw e;
        } catch (GenerationException refused) {
            assertThat(refused.getMessage()).as("a refusal tells the author why").isNotBlank();
        }
    }

    @Test
    public void progressIsReportedWithinZeroAndOne() {
        TestContext context = context(100, 5_000_000);

        generator().generate(sampleRequests().getFirst(), context);

        assertThat(context.fractions()).allSatisfy(fraction -> assertThat(fraction).isBetween(0.0, 1.0));
    }

    @Test
    public void aDeterministicGeneratorGivesTheSameResultForTheSameRequest() {
        if (!generator().info().deterministic()) {
            return;
        }
        for (GenerationRequest request : sampleRequests()) {
            assertThat(run(request)).isEqualTo(run(request));
        }
    }
}

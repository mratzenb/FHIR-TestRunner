package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.content.ResourceContent;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.FixtureDefinition;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.source.ExampleInstanceResolver;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.FhirVersionSupport;
import at.hl7.testing.runner.core.spi.TestScriptFormatException;
import at.hl7.testing.runner.core.spi.TestScriptRead;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Says what a run would say about a TestScript before it sends anything – without a suite, a server or a run folder, so
 * that a text that is being written can be checked, and **all** of what is wrong at once (ADR-0038). It is the runner's own
 * path, not a copy: the file is read by the FHIR version module and its fixtures are found by
 * {@link ExampleInstanceResolver}, as {@code TestScriptLoader} does; what is then wrong with the TestScript is decided by
 * the checks a run applies before sending ({@code TestScriptChecks}: the problems that are a {@code Load} error, the warnings
 * for assertions the runner cannot evaluate and for fixtures that reach the server in the wrong order). Where the loader stops
 * at the first fixture that is missing, this goes on, with the fixture present but empty, so that one missing file does not
 * cause a dozen follow-up messages.
 *
 * <p>Validation against the specification or a profile is not done here – it needs a validator, see
 * {@code ProfileValidator}. Thread-safe.
 */
public final class TestScriptInspector {

    private final FhirVersionRegistry versions;

    public TestScriptInspector(@Nonnull FhirVersionRegistry versions) {
        this.versions = versions;
    }

    /**
     * Checks a TestScript.
     *
     * @param text           the TestScript, JSON or XML
     * @param pinned         the FHIR version to read it as, {@code null} to detect it as a suite with {@code AUTO} does
     * @param exampleFolders where the fixtures are looked for, in this order: the Example Instances of the suite, and in
     *                       front of them, say, the files of a draft; a folder that does not exist holds nothing
     * @return what was found; never throws for a problem of the TestScript, which is in {@link Inspection#problems()}
     */
    @Nonnull
    public Inspection inspect(@Nonnull Body text, @Nullable FhirVersion pinned, @Nonnull List<Path> exampleFolders) {
        FhirVersionSupport support;
        try {
            support = support(text, pinned);
        } catch (TestScriptFormatException e) {
            return Inspection.unreadable(e.getMessage());
        }
        TestScriptRead read;
        try {
            read = support.readTestScript(text);
        } catch (TestScriptFormatException e) {
            return Inspection.unreadable(support.version(), e.getMessage());
        }
        TestScript testScript = read.testScript();
        ExampleInstanceResolver resolver = new ExampleInstanceResolver(exampleFolders);
        List<String> problems = new ArrayList<>();
        List<Fixture> fixtures = new ArrayList<>();
        Map<String, Body> resources = new LinkedHashMap<>();
        for (FixtureDefinition fixture : testScript.fixtures()) {
            fixtures.add(fixture(fixture, text, testScript, resolver, resources, problems));
        }
        problems.addAll(TestScriptChecks.problems(testScript, resources, ExecutionFactory.builtInNames()));
        List<String> warnings = new ArrayList<>(TestScriptChecks.unsupportedWarnings(testScript));
        warnings.addAll(TestScriptChecks.orderWarnings(testScript, resources));
        List<Use> uses = TestScriptChecks.uses(testScript).stream()
                .map(use -> new Use(use.id(), use.where(), use.element())).toList();
        return new Inspection(support.version(), testScript, read.warnings(), problems, warnings, fixtures, uses);
    }

    private Fixture fixture(FixtureDefinition definition, Body text, TestScript testScript,
                            ExampleInstanceResolver resolver, Map<String, Body> resources, List<String> problems) {
        String reference = definition.reference();
        if (reference == null) {
            return new Fixture(definition.id(), definition.autocreate(), definition.autodelete(), null, Origin.NONE,
                    null, List.of(), null, null, List.of(), List.of());
        }
        Body body = null;
        Origin origin;
        Path file = null;
        List<Path> tried = List.of();
        if (reference.startsWith("#")) {
            origin = Origin.CONTAINED;
            String id = reference.substring(1);
            Optional<Body> contained = ResourceContent.contained(text, id);
            if (contained.isPresent()) {
                body = contained.get();
            } else {
                problems.add("Fixture '" + definition.id() + "' references the contained resource '" + reference
                        + "', but TestScript.contained has no resource with the id '" + id + "' (contained: "
                        + ResourceContent.containedIds(text) + ")");
                origin = Origin.MISSING;
            }
        } else {
            Optional<Path> located = resolver.locate(reference);
            if (located.isPresent()) {
                origin = Origin.EXAMPLE_INSTANCE;
                file = located.get();
                try {
                    body = Body.ofFile(file);
                } catch (IOException e) {
                    problems.add("Could not read " + file + ": " + e.getMessage());
                    origin = Origin.MISSING;
                }
            } else {
                origin = Origin.MISSING;
                tried = resolver.files(reference);
                problems.add("No Example Instance found for fixture '" + definition.id() + "' referencing '"
                        + reference + "'. Tried: " + tried);
            }
        }
        // a missing resource is present but empty for the checks, so that it is reported once, where it is missing
        resources.put(definition.id(), body == null ? Body.json("{}") : body);
        String type = null;
        String id = null;
        List<String> placeholders = List.of();
        List<String> references = List.of();
        if (body != null) {
            try {
                type = ResourceContent.resourceType(body);
                id = ResourceContent.id(body);
                references = List.copyOf(ResourceContent.references(body));
            } catch (IllegalArgumentException e) {
                // not a resource (a JSON Patch document, say): the checks that need one say so where it is used
            }
            placeholders = TestScriptChecks.placeholdersOf(body).stream().distinct().toList();
        }
        return new Fixture(definition.id(), definition.autocreate(), definition.autodelete(), reference, origin, file,
                tried, type, id, placeholders, references);
    }

    private FhirVersionSupport support(Body text, FhirVersion pinned) {
        if (pinned != null) {
            return versions.get(pinned).orElseThrow(() -> new TestScriptFormatException("No module supports FHIR "
                    + pinned + " (available: " + versions.versions() + ")"));
        }
        Optional<FhirVersionRegistry.Detection> detected = versions.detect(text);
        if (detected.isEmpty()) {
            String reasons = versions.checkAll(text).entrySet().stream()
                    .map(e -> "\n  " + e.getKey() + ": " + String.join("; ", e.getValue().errors()))
                    .collect(Collectors.joining());
            throw new TestScriptFormatException("The FHIR version could not be determined, the text is no valid"
                    + " TestScript in any available version:" + reasons);
        }
        return detected.get().support();
    }

    /** Where the resource of a fixture was found. */
    public enum Origin {
        /** A file of the Example Instances (or of the other folders given). */
        EXAMPLE_INSTANCE,
        /** A resource in {@code TestScript.contained}. */
        CONTAINED,
        /** The fixture names no resource: it only reserves its id. */
        NONE,
        /** The reference leads nowhere: a run reports it as a {@code Load} error. */
        MISSING
    }

    /**
     * A fixture the TestScript declares, and where its resource is.
     *
     * @param id           the fixture id
     * @param autocreate   whether the runner creates it before the setup
     * @param autodelete   whether the runner deletes it after the teardown
     * @param reference    {@code fixture.resource.reference} as written, {@code null} if there is none
     * @param origin       where the resource was found
     * @param file         the file it resolved to, {@code null} unless the origin is {@link Origin#EXAMPLE_INSTANCE}
     * @param tried        the files looked at, if it is {@link Origin#MISSING} and was an Example Instance
     * @param resourceType the {@code resourceType} of the resource, {@code null} if it has none or is no resource
     * @param resourceId   the {@code id} of the resource, may be {@code null}
     * @param placeholders the {@code ${placeholders}} its text values use: a convenience of this runner
     * @param references   the references the resource makes to other resources: with {@code rewrite-references} the
     *                     runner rewrites those to fixtures it created, another engine does not
     */
    public record Fixture(@Nonnull String id, boolean autocreate, boolean autodelete, @Nullable String reference,
                          @Nonnull Origin origin, @Nullable Path file, @Nonnull List<Path> tried,
                          @Nullable String resourceType, @Nullable String resourceId,
                          @Nonnull List<String> placeholders, @Nonnull List<String> references) {

        public Fixture {
            tried = List.copyOf(tried);
            placeholders = List.copyOf(placeholders);
            references = List.copyOf(references);
        }
    }

    /**
     * A place that names a fixture or a kept response by id.
     *
     * @param id      the id as written, possibly with a placeholder
     * @param where   the place, e.g. {@code Test 'create', action 1}, or {@code Variable 'pid'}
     * @param element the element that names it: {@code sourceId}, {@code targetId}, {@code compareToSourceId},
     *                {@code minimumId} or {@code variable.sourceId} as {@code sourceId}
     */
    public record Use(@Nonnull String id, @Nonnull String where, @Nonnull String element) {
    }

    /**
     * What a run would say about a TestScript before it sends anything.
     *
     * @param fhirVersion  the version it was read in, {@code null} if none could be determined
     * @param testScript   the model, {@code null} if it could not be read
     * @param readWarnings what the version module ignored while reading
     * @param problems     what a run reports as {@code Load} {@code error}: the TestScript cannot run
     * @param warnings     what a run reports before sending and goes on: unsupported assertions, fixture order
     * @param fixtures     the fixtures it declares and where their resources are
     * @param uses         where a fixture or a kept response is named
     */
    public record Inspection(@Nullable FhirVersion fhirVersion, @Nullable TestScript testScript,
                             @Nonnull List<String> readWarnings, @Nonnull List<String> problems,
                             @Nonnull List<String> warnings, @Nonnull List<Fixture> fixtures,
                             @Nonnull List<Use> uses) {

        public Inspection {
            readWarnings = List.copyOf(readWarnings);
            problems = List.copyOf(problems);
            warnings = List.copyOf(warnings);
            fixtures = List.copyOf(fixtures);
            uses = List.copyOf(uses);
        }

        static Inspection unreadable(String problem) {
            return unreadable(null, problem);
        }

        static Inspection unreadable(FhirVersion version, String problem) {
            return new Inspection(version, null, List.of(), List.of(problem), List.of(), List.of(), List.of());
        }

        /** Whether the text was read as a TestScript; if not, {@link #problems()} says why. */
        public boolean readable() {
            return testScript != null;
        }

        /** The places that name the fixture {@code id}. */
        @Nonnull
        public List<Use> usesOf(@Nonnull String id) {
            return uses.stream().filter(use -> use.id().equals(id)).toList();
        }
    }
}

package at.hl7.testing.runner.core.source;

import at.hl7.testing.runner.core.content.ResourceContent;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FixtureDefinition;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Finds the resource of each fixture of a TestScript: {@code #id} in {@code TestScript.contained}, everything else among the
 * Example Instances. The one place that does, for a run and for a check of a text; what is missing is a problem to collect,
 * not an exception, so that every missing resource is reported at once.
 */
public final class FixtureResolver {

    private final Body testScript;
    private final ExampleInstanceResolver examples;

    /** @param testScript the TestScript as written, whose contained resources fixtures may name */
    public FixtureResolver(Body testScript, ExampleInstanceResolver examples) {
        this.testScript = testScript;
        this.examples = examples;
    }

    /**
     * What a fixture resolved to.
     *
     * @param body    its resource, {@code null} if it names none or it was not found
     * @param file    the file of the Example Instances, {@code null} for none
     * @param tried   the files looked at, if no Example Instance was found
     * @param problem why there is no resource, {@code null} if there is one or the fixture names none
     */
    public record Resolved(Body body, Path file, List<Path> tried, String problem) {

        /**
         * The resource for the checks. A missing one is there but empty, so that it is reported once, where it is missing, and
         * not again by everything that uses the fixture.
         */
        public Body forChecks() {
            return body == null ? Body.json("{}") : body;
        }
    }

    public Resolved resolve(FixtureDefinition fixture) {
        String reference = fixture.reference();
        if (reference == null) {
            return new Resolved(null, null, List.of(), null);
        }
        return reference.startsWith("#") ? contained(fixture) : example(fixture);
    }

    private Resolved contained(FixtureDefinition fixture) {
        String id = fixture.reference().substring(1);
        return ResourceContent.contained(testScript, id).map(body -> new Resolved(body, null, List.of(), null))
                .orElseGet(() -> new Resolved(null, null, List.of(), "Fixture '" + fixture.id()
                        + "' references the contained resource '" + fixture.reference() + "', but TestScript.contained has no"
                        + " resource with the id '" + id + "' (contained: " + ResourceContent.containedIds(testScript) + ")"));
    }

    private Resolved example(FixtureDefinition fixture) {
        Optional<Path> file = examples.locate(fixture.reference());
        if (file.isEmpty()) {
            List<Path> tried = examples.files(fixture.reference());
            return new Resolved(null, null, tried, "No Example Instance found for fixture '" + fixture.id()
                    + "' referencing '" + fixture.reference() + "'. Tried: " + tried);
        }
        try {
            return new Resolved(Body.ofFile(file.get()), file.get(), List.of(), null);
        } catch (IOException e) {
            return new Resolved(null, file.get(), List.of(), "Could not read " + file.get() + ": " + e.getMessage());
        }
    }
}

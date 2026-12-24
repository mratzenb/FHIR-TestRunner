package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.core.engine.TestScriptInspector;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.TestScript;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.suite.SuiteUse;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The check every TestScript passes before it enters a suite, whether it was added, edited or generated (ADR-0034): read,
 * check and profiles, by the runner's own {@link TestScriptInspector} – the workbench decides nothing of what is wrong, it
 * arranges what the runner says. Fixtures are looked for in the folders given: the suite's Example Instances, and in front of
 * them, for a draft, the files of the draft.
 */
public final class TestScriptChecker {

    private final TestScriptInspector inspector;
    private final ProfileCoverage coverage;

    public TestScriptChecker(@Nonnull FhirVersionRegistry versions, @Nonnull ProfileCoverage coverage) {
        this.inspector = new TestScriptInspector(versions);
        this.coverage = coverage;
    }

    /**
     * What a check found: the view the API shows, and the runner's inspection for those that need the model.
     *
     * @param view       the check as shown
     * @param inspection what the runner's inspector said
     */
    public record Checked(@Nonnull CheckedTestScript view, @Nonnull TestScriptInspector.Inspection inspection) {
    }

    /**
     * Checks a TestScript text.
     *
     * @param use           the suite, with its IGs, for the version it pins and for profile coverage
     * @param text          the text
     * @param format        {@code json} or {@code xml}
     * @param file          the file name it is checked as, {@code null} if it is not a file of the suite
     * @param exists        whether that name is a file of the suite already
     * @param draftExamples the files of a draft, looked in before the suite's Example Instances; {@code null} for none
     */
    @Nonnull
    public Checked check(@Nonnull SuiteUse use, @Nonnull String text, @Nonnull String format, @Nullable String file,
                         boolean exists, @Nullable Path draftExamples) {
        List<Path> folders = Stream.of(draftExamples, use.folders().examples()).filter(f -> f != null).toList();
        TestScriptInspector.Inspection inspection = inspector.inspect(Body.of(text, "xml".equals(format)
                ? "application/fhir+xml" : "application/fhir+json"), use.folders().pinned(), folders);
        TestScript testScript = inspection.testScript();
        String state = !inspection.readable() ? CheckedTestScript.UNREADABLE
                : inspection.problems().isEmpty() ? CheckedTestScript.OK : CheckedTestScript.PROBLEMS;
        List<FixtureLink> fixtures = new ArrayList<>();
        for (TestScriptInspector.Fixture fixture : inspection.fixtures()) {
            fixtures.add(link(fixture, inspection, draftExamples));
        }
        CheckedTestScript view = new CheckedTestScript(state, testScript == null ? null : testScript.displayName(),
                testScript == null ? null : testScript.url(),
                inspection.fhirVersion() == null ? null : inspection.fhirVersion().name(), format,
                testScript == null ? 0 : testScript.tests().size(),
                testScript == null ? List.of() : List.copyOf(testScript.destinationIndexes()),
                inspection.readWarnings(), inspection.problems(),
                inspection.warnings(), fixtures, testScript == null ? List.of()
                : coverage.of(use, testScript.profiles()), suggestedName(testScript, format), file, exists);
        return new Checked(view, inspection);
    }

    /** The FHIR version a checked TestScript was read in, if it could be read. */
    @Nonnull
    public static Optional<FhirVersion> version(@Nonnull CheckedTestScript checked) {
        return Optional.ofNullable(checked.version()).map(FhirVersion::parse);
    }

    private static FixtureLink link(TestScriptInspector.Fixture fixture, TestScriptInspector.Inspection inspection,
                                    Path draftExamples) {
        List<String> usedBy = inspection.usesOf(fixture.id()).stream().map(u -> u.where() + ": " + u.element()).toList();
        String location = fixture.file() == null ? null
                : draftExamples != null && fixture.file().startsWith(draftExamples) ? "draft" : "suite";
        List<String> notes = new ArrayList<>();
        if (!fixture.placeholders().isEmpty()) {
            notes.add("Uses the placeholder" + (fixture.placeholders().size() > 1 ? "s " : " ")
                    + fixture.placeholders().stream().map(p -> "${" + p + "}").toList() + ", which this runner replaces when"
                    + " the fixture is used. The specification sends a fixture as written, so another test engine will not."
                    + " Portable alternatives: a resource with the id you want, sent with update, or a value kept in a"
                    + " variable");
        }
        for (String reference : fixture.references()) {
            String local = local(reference);
            inspection.fixtures().stream().filter(other -> !other.id().equals(fixture.id())
                    && other.resourceType() != null && other.resourceId() != null
                    && (other.resourceType() + "/" + other.resourceId()).equals(local)).findFirst().ifPresent(other ->
                    notes.add("References " + local + ", the resource of fixture '" + other.id() + "'. With"
                            + " testrunner.execution.rewrite-references (autocreate by default) this runner rewrites the"
                            + " reference to the id the server gave the created resource; the specification does not, and"
                            + " another engine sends it as written. To test without it: rewrite-references=none"));
        }
        return new FixtureLink(fixture.id(), fixture.reference(), fixture.origin().name().toLowerCase(Locale.ROOT)
                .replace('_', '-'), fixture.file() == null ? null : fixture.file().getFileName().toString(), location,
                fixture.tried().stream().map(p -> p.getFileName().toString()).distinct().toList(), fixture.autocreate(),
                fixture.autodelete(), fixture.resourceType(), fixture.resourceId(), usedBy, notes);
    }

    /** {@code Type/id} of a reference: the last two segments, without a version or a fragment. */
    private static String local(String reference) {
        String bare = reference;
        int history = bare.indexOf("/_history/");
        if (history >= 0) {
            bare = bare.substring(0, history);
        }
        int hash = bare.indexOf('#');
        if (hash >= 0) {
            bare = bare.substring(0, hash);
        }
        String[] parts = bare.split("/");
        return parts.length >= 2 ? parts[parts.length - 2] + "/" + parts[parts.length - 1] : bare;
    }

    private static String suggestedName(TestScript testScript, String format) {
        if (testScript == null) {
            return null;
        }
        String basis = testScript.id() != null && !testScript.id().isBlank() ? testScript.id() : testScript.displayName();
        String slug = basis.replaceAll("^TestScript[-/]", "").replaceAll("[^A-Za-z0-9._-]+", "-")
                .replaceAll("^[-._]+|[-._]+$", "");
        if (slug.isEmpty()) {
            return null;
        }
        return "TestScript-" + (slug.length() > 80 ? slug.substring(0, 80) : slug) + "." + format;
    }
}

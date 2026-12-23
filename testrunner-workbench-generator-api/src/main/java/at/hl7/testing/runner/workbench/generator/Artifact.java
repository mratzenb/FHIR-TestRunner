package at.hl7.testing.runner.workbench.generator;

import at.hl7.testing.runner.core.model.ContentFormat;
import at.hl7.testing.runner.core.model.FhirVersion;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A file-to-be of a result, with its content **as text, as the generator produced it** – never passed through the
 * runner's model (ADR-0037). The name is a suggestion: it is checked by the workbench's rules before it is shown, and never
 * used as a path.
 *
 * @param id                 an id of the artifact within its result, for references between the workbench's steps
 * @param kind               TestScript or fixture
 * @param name               the suggested file name, e.g. {@code TestScript-patient-create.json}
 * @param version            the FHIR version of the content
 * @param format             JSON or XML
 * @param content            the text
 * @param expectation        for a fixture: whether it should be valid against the profile it claims
 * @param expectationReason  why a fixture is meant to be invalid, {@code null} otherwise
 * @param notes              what the generator skipped, assumed or invented about this artifact
 */
public record Artifact(@Nonnull String id, @Nonnull ArtifactKind kind, @Nonnull String name,
                       @Nonnull FhirVersion version, @Nonnull ContentFormat format, @Nonnull String content,
                       @Nonnull Expectation expectation, @Nullable String expectationReason,
                       @Nonnull List<String> notes) {

    public Artifact {
        notes = List.copyOf(notes);
        if (format == ContentFormat.OTHER) {
            throw new IllegalArgumentException("An artifact is JSON or XML, not " + format);
        }
    }

    /** A TestScript. */
    @Nonnull
    public static Artifact testScript(@Nonnull String id, @Nonnull String name, @Nonnull FhirVersion version,
                                      @Nonnull ContentFormat format, @Nonnull String content,
                                      @Nonnull List<String> notes) {
        return new Artifact(id, ArtifactKind.TESTSCRIPT, name, version, format, content, Expectation.VALID, null, notes);
    }

    /** A fixture that is meant to be valid. */
    @Nonnull
    public static Artifact fixture(@Nonnull String id, @Nonnull String name, @Nonnull FhirVersion version,
                                   @Nonnull ContentFormat format, @Nonnull String content, @Nonnull List<String> notes) {
        return new Artifact(id, ArtifactKind.FIXTURE, name, version, format, content, Expectation.VALID, null, notes);
    }

    /** A copy that is meant to be invalid, for the reason. */
    @Nonnull
    public Artifact meantToBeInvalid(@Nonnull String reason) {
        return new Artifact(id, kind, name, version, format, content, Expectation.INVALID, reason, notes);
    }
}

package at.hl7.testing.runner.workbench.explore;

import at.hl7.testing.runner.core.evaluate.EvaluationKind;
import at.hl7.testing.runner.core.model.FhirVersion;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nonnull;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * What is known about how an expression behaves in a FHIR version that one would not expect (ADR-0033), found by the
 * server lab (ADR-0027) and kept as data in {@code workbench/evaluation-notes.json}, each with the test that pins it.
 * When a HAPI release changes a behaviour, that test fails and the note goes with it. A note is a hint next to the
 * result; it is not a second evaluator.
 */
final class EvaluationNotes {

    private static final String RESOURCE = "/workbench/evaluation-notes.json";

    private final List<Note> notes;

    private EvaluationNotes(List<Note> notes) {
        this.notes = notes;
    }

    /** The notes of the workbench. */
    static EvaluationNotes load() {
        try (InputStream in = EvaluationNotes.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(RESOURCE + " is missing");
            }
            List<Note> notes = new ArrayList<>();
            for (JsonNode node : new ObjectMapper().readTree(in)) {
                List<FhirVersion> versions = new ArrayList<>();
                node.path("versions").forEach(v -> versions.add(FhirVersion.parse(v.asText())));
                notes.add(new Note(node.path("id").asText(), node.path("kind").asText(), versions,
                        node.path("pattern").asText().isEmpty() ? null : Pattern.compile(node.path("pattern").asText()),
                        node.path("when").asText("always"), node.path("text").asText(),
                        node.path("pinnedBy").asText()));
            }
            return new EvaluationNotes(notes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The notes that apply to an evaluation.
     *
     * @param found how many values it found; the notes that are about what was found ({@code empty}, {@code several})
     *              apply only then
     */
    @Nonnull
    List<NoteView> forEvaluation(@Nonnull EvaluationKind kind, @Nonnull FhirVersion version,
                                 @Nonnull String expression, int found) {
        List<NoteView> applying = new ArrayList<>();
        for (Note note : notes) {
            boolean kindMatches = note.kind.equals("any") || note.kind.equals(kind.name().toLowerCase(Locale.ROOT));
            boolean versionMatches = note.versions.isEmpty() || note.versions.contains(version);
            boolean expressionMatches = note.pattern == null || note.pattern.matcher(expression).find();
            boolean foundMatches = switch (note.when) {
                case "empty" -> found == 0;
                case "several" -> found > 1;
                default -> true;
            };
            if (kindMatches && versionMatches && expressionMatches && foundMatches) {
                applying.add(new NoteView(note.id, note.text, note.pinnedBy));
            }
        }
        return applying;
    }

    private record Note(String id, String kind, List<FhirVersion> versions, Pattern pattern, String when, String text,
                        String pinnedBy) {
    }
}

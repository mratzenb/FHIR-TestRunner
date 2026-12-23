package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What the runner would decide about an assertion on an exchange – by the engine's own evaluation, not a copy of it.
 *
 * @param outcome     {@code pass}, {@code fail} (the server did not behave as asserted) or {@code error} (the assertion
 *                    cannot be evaluated); a failure of an assertion with {@code warningOnly} is a {@code pass} with a
 *                    warning
 * @param description the assertion as a report describes it, e.g. {@code responseCode in '200,201'}
 * @param message     why: what did not hold, why it cannot be evaluated, or the warning; none for a plain pass
 * @param warning     whether {@code message} is a warning of a passed assertion
 * @param requestId   the request whose response or request was checked
 * @param version     the FHIR version the assertion was read in
 * @param notes       what was ignored when the assertion was read, and what a preview cannot know
 */
public record PreviewView(@Nonnull String outcome, @Nonnull String description, @Nullable String message,
                          boolean warning, @Nullable String requestId, @Nonnull String version,
                          @Nonnull List<String> notes) {

    public PreviewView {
        notes = List.copyOf(notes);
    }
}

package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * Text to keep as a draft – a TestScript that did not pass the check, a fixture that is not valid yet – so that nothing is lost
 * and nothing enters the suite (ADR-0034). A text draft: its artifacts are kept as they are.
 *
 * @param suite     the suite it is for
 * @param version   the FHIR version; the suite's pin, else the newest, if absent
 * @param label     what the UI shows; made from the first artifact if absent
 * @param artifacts the texts
 */
public record NewDraft(@Nonnull String suite, @Nullable String version, @Nullable String label,
                       @Nonnull List<NewArtifact> artifacts) {

    /**
     * A text to keep.
     *
     * @param kind        {@code testscript} or {@code fixture}
     * @param name        the file name it would get; made from the content if absent
     * @param content     the text
     * @param expectation for a fixture: {@code valid} (default) or {@code invalid}
     * @param reason      why a fixture is meant to be invalid
     */
    public record NewArtifact(@Nonnull String kind, @Nullable String name, @Nonnull String content,
                              @Nullable String expectation, @Nullable String reason) {
    }
}

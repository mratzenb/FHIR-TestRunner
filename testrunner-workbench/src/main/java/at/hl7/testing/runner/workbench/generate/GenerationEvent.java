package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.workbench.common.StreamEvent;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * An event of a generation, for the stream the web module serves (ADR-0030): {@code generation-started},
 * {@code generation-progress}, and one of the three that end the stream – {@code generation-finished},
 * {@code generation-failed} or {@code generation-stopped}.
 *
 * @param sequence   1, 2, … within the generation
 * @param type       the event
 * @param generation the generation's id
 * @param message    what happened
 * @param fraction   how far it is, if known
 * @param draftId    the draft, with {@code generation-finished}
 */
public record GenerationEvent(long sequence, @Nonnull String type, @Nonnull String generation, @Nonnull String message,
                              @Nullable Double fraction, @Nullable String draftId) implements StreamEvent {

    public static final String STARTED = "generation-started";
    public static final String PROGRESS = "generation-progress";
    public static final String FINISHED = "generation-finished";
    public static final String FAILED = "generation-failed";
    public static final String STOPPED = "generation-stopped";

    @Override
    public boolean endsStream() {
        return type.equals(FINISHED) || type.equals(FAILED) || type.equals(STOPPED);
    }
}

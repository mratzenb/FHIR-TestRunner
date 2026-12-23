package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A generation, running or ended (ADR-0030, ADR-0037): long-running work with progress and cancel, because the generator behind
 * it may be another project's code that takes minutes. When it has finished the result is a draft.
 *
 * @param id        the id
 * @param generator the generator
 * @param suite     the suite
 * @param state     {@code running}, {@code finished} (the result is the draft), {@code failed} or {@code cancelled}
 * @param startedAt when it started
 * @param endedAt   when it ended
 * @param progress  what the generator reported, in order
 * @param fraction  how far it is, 0 to 1, if the generator said
 * @param draftId   the draft that holds the result, once finished
 * @param error     why it failed
 */
public record GenerationView(@Nonnull String id, @Nonnull String generator, @Nonnull String suite, @Nonnull String state,
                             @Nonnull String startedAt, @Nullable String endedAt, @Nonnull List<String> progress,
                             @Nullable Double fraction, @Nullable String draftId, @Nullable String error) {

    public static final String RUNNING = "running";
    public static final String FINISHED = "finished";
    public static final String FAILED = "failed";
    public static final String CANCELLED = "cancelled";

    public GenerationView {
        progress = List.copyOf(progress);
    }
}

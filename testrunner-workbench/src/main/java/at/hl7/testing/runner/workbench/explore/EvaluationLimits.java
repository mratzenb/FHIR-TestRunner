package at.hl7.testing.runner.workbench.explore;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.time.Duration;

/**
 * The bounds of an evaluation (ADR-0030, ADR-0031): FHIRPath and regular expressions can run very long, so an evaluation
 * has a time limit, a bounded pool and a limit on its result.
 *
 * @param timeout       how long an evaluation may take, default 5 s
 * @param threads       how many evaluations run at once, default 4; more are refused
 * @param maxValues     how many values are returned, default 1000
 * @param maxCharacters how many characters of values are returned in all, default 1,000,000
 * @param maxBodyShown  how many characters of a body are shown, default 2,000,000
 */
public record EvaluationLimits(@Nonnull Duration timeout, int threads, int maxValues, int maxCharacters,
                               int maxBodyShown) {

    public EvaluationLimits(@Nullable Duration timeout, int threads, int maxValues, int maxCharacters,
                            int maxBodyShown) {
        this.timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
        this.threads = threads <= 0 ? 4 : threads;
        this.maxValues = maxValues <= 0 ? 1000 : maxValues;
        this.maxCharacters = maxCharacters <= 0 ? 1_000_000 : maxCharacters;
        this.maxBodyShown = maxBodyShown <= 0 ? 2_000_000 : maxBodyShown;
    }

    @Nonnull
    public static EvaluationLimits defaults() {
        return new EvaluationLimits(null, 0, 0, 0, 0);
    }
}

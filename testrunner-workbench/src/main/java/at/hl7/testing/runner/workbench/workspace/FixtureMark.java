package at.hl7.testing.runner.workbench.workspace;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Locale;

/**
 * What the author means a fixture to be (ADR-0038): a fixture for a negative test is meant to be <em>invalid</em> against the
 * profile it claims, and the validator's verdict then reads the other way round. It is workspace state – the runner needs none,
 * and the resource must not carry it, for it would be sent to the server.
 *
 * @param suite       the suite
 * @param file        the file name in the suite's {@code Example_Instances/}
 * @param expectation {@code invalid} – the only mark that is stored; a fixture without one is meant to be valid
 * @param reason      why it is meant to be invalid
 */
public record FixtureMark(@Nonnull String suite, @Nonnull String file, @Nonnull String expectation,
                          @Nullable String reason) {

    public static final String INVALID = "invalid";

    public FixtureMark(@Nonnull String suite, @Nonnull String file, @Nullable String expectation, @Nullable String reason) {
        this.suite = suite;
        this.file = file;
        this.expectation = expectation == null || expectation.isBlank() ? INVALID : expectation.trim()
                .toLowerCase(Locale.ROOT);
        this.reason = reason == null || reason.isBlank() ? null : reason.trim();
    }
}

package at.hl7.testing.runner.workbench.author;

import at.hl7.testing.runner.workbench.validate.ValidationView;
import jakarta.annotation.Nonnull;

/**
 * A TestScript that was written to a suite, with the state it was in: the check it passed and what validation said – which
 * may be <em>not validated</em>, and is then shown as that (ADR-0034).
 *
 * @param file       the file that was written
 * @param check      the check at the time of saving
 * @param validation what validation said
 */
public record SavedTestScript(@Nonnull String file, @Nonnull CheckedTestScript check,
                              @Nonnull ValidationView validation) {
}

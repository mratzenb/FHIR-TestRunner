package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Map;

/**
 * A generation to start (ADR-0030, ADR-0037).
 *
 * @param generator the id of the generator
 * @param suite     the suite the result is for: its IGs are what the generator is told, its files what the result must not
 *                  collide with, and where it can be saved
 * @param version   {@code R4} or {@code R5}; the suite's pin, else the newest the generator and the workbench share, if absent
 * @param target    what to generate for
 * @param options   the values of the generator's options, by name; what is not given has its default
 * @param seed      a seed for a generator that uses random data
 */
public record StartGeneration(@Nonnull String generator, @Nonnull String suite, @Nullable String version,
                              @Nonnull TargetSpec target, @Nullable Map<String, String> options, @Nullable Long seed) {
}

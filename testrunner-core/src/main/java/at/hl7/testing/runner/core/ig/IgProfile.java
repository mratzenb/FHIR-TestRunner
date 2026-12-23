package at.hl7.testing.runner.core.ig;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * A profile an IG defines: one {@code StructureDefinition}.
 *
 * @param url        its canonical URL, what a TestScript names and the validator looks up
 * @param id         its logical id, {@code null} if it has none
 * @param name       its {@code name}, {@code null} if it has none
 * @param type       the type it constrains or defines, e.g. {@code Patient}
 * @param kind       {@code resource}, {@code complex-type}, {@code primitive-type} or {@code logical}
 * @param derivation {@code constraint} for a profile, {@code specialization} for a definition of a type itself
 * @param version    its business version, {@code null} if it has none
 * @param file       the file it is in, relative to the folder of the IG
 */
public record IgProfile(@Nonnull String url, @Nullable String id, @Nullable String name, @Nullable String type,
                        @Nullable String kind, @Nullable String derivation, @Nullable String version,
                        @Nonnull String file) {
}

package at.hl7.testing.runner.workbench.workspace;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Optional;

/**
 * Where an IG comes from, in the forms the runner resolves (ADR-0036): a package id with its version or a path to a
 * folder or file – exactly one of them. A URL is not offered.
 *
 * @param packageId a package with version, e.g. {@code example.ig#2.1.x}, {@code #current}, {@code #dev}
 * @param path      a folder or a file; relative to the workspace if it is inside, else absolute
 */
public record IgSource(@JsonProperty("package") @Nullable String packageId, @Nullable String path) {

    public IgSource(@JsonProperty("package") @Nullable String packageId, @Nullable String path) {
        this.packageId = packageId == null || packageId.isBlank() ? null : packageId.trim();
        this.path = path == null || path.isBlank() ? null : path.trim();
    }

    @Nonnull
    public static IgSource ofPackage(@Nonnull String packageId) {
        return new IgSource(packageId, null);
    }

    @Nonnull
    public static IgSource ofPath(@Nonnull String path) {
        return new IgSource(null, path);
    }

    /** The source as the runner is told: a package id with version, or a path. */
    @Nonnull
    public Optional<String> text() {
        return Optional.ofNullable(packageId != null ? packageId : path);
    }
}

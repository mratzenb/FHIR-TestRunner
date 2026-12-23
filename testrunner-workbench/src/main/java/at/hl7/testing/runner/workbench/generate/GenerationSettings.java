package at.hl7.testing.runner.workbench.generate;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What is global to generation (ADR-0037, ADR-0032): how long a generation may take, how much it may return, and the settings of
 * each generator ({@code workbench.generators.<id>.*}: the path of a command, the URL of a service; {@code enabled} for one that
 * does not work on this machine, which is off until it is turned on).
 *
 * @param timeout              how long a generation may run before it is cancelled and reported as failed, default 2 minutes
 * @param maxArtifacts         the most artifacts a result may have, default 50
 * @param maxArtifactCharacters the most characters one artifact may have, default 1,000,000
 * @param generators           the settings of each generator, by generator id
 */
public record GenerationSettings(@Nonnull Duration timeout, int maxArtifacts, int maxArtifactCharacters,
                                 @Nonnull Map<String, Map<String, String>> generators) {

    public GenerationSettings(@Nullable Duration timeout, int maxArtifacts, int maxArtifactCharacters,
                              @Nullable Map<String, Map<String, String>> generators) {
        this.timeout = timeout == null ? Duration.ofMinutes(2) : timeout;
        this.maxArtifacts = maxArtifacts <= 0 ? 50 : maxArtifacts;
        this.maxArtifactCharacters = maxArtifactCharacters <= 0 ? 1_000_000 : maxArtifactCharacters;
        Map<String, Map<String, String>> copy = new LinkedHashMap<>();
        if (generators != null) {
            generators.forEach((id, settings) -> copy.put(id, Map.copyOf(settings)));
        }
        this.generators = Map.copyOf(copy);
    }

    /** The defaults: no setting for any generator. */
    @Nonnull
    public static GenerationSettings defaults() {
        return new GenerationSettings(null, 0, 0, null);
    }
}

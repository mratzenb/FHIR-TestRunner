package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.time.Instant;
import java.util.List;

/**
 * A TestScript file of a suite, with what reading and checking it says in short. It says nothing about validation: that is
 * done on request, and a TestScript is never shown as valid because it was not.
 *
 * @param file     the file name
 * @param state    {@code ok}, {@code problems} or {@code unreadable}, as {@link CheckedTestScript#state()}
 * @param name     {@code TestScript.name}, title or id, {@code null} if it cannot be read
 * @param url      {@code TestScript.url}
 * @param version  the FHIR version, {@code null} if it could not be determined
 * @param tests    how many tests it has
 * @param destinations the {@code TestScript.destination} indexes it names, as {@link CheckedTestScript#destinations()}
 * @param problems how many problems a run would report
 * @param warnings how many warnings
 * @param message  the first problem, for a list
 * @param size     its size in bytes
 * @param modified when it was last written
 */
public record TestScriptEntry(@Nonnull String file, @Nonnull String state, @Nullable String name, @Nullable String url,
                              @Nullable String version, int tests, @Nonnull List<Integer> destinations, int problems,
                              int warnings, @Nullable String message, long size, @Nonnull Instant modified) {

    public TestScriptEntry {
        destinations = List.copyOf(destinations);
    }
}

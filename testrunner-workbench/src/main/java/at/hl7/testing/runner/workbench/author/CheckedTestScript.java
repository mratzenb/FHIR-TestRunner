package at.hl7.testing.runner.workbench.author;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * What the runner says about a TestScript before it sends anything, in the order of ADR-0034: <em>read</em> (the version and
 * what the version module ignored), <em>check</em> (the messages of the runner's checks, each naming the place) and
 * <em>profiles</em> (whether the profiles it names are defined by the suite's IGs). Validation against the specification is
 * a step of its own, it needs a validator.
 *
 * @param state          {@code ok}, {@code problems} (a run would report a {@code Load} {@code error}) or {@code unreadable}
 * @param name           {@code TestScript.name}, title or id, {@code null} if it cannot be read
 * @param url            {@code TestScript.url}
 * @param version        the FHIR version it was read in; {@code null} if none could be determined
 * @param format         {@code json} or {@code xml}
 * @param tests          how many tests it has
 * @param destinations   the {@code TestScript.destination} indexes it names – declared, used by an operation or required by a
 *                       capability –, in order; more than one means it addresses several servers, which the suite maps to server
 *                       profiles ({@code fhirServers}, ADR-0019); empty if it names none
 * @param readWarnings   what the version module ignored while reading
 * @param problems       what a run reports as {@code error}: it cannot run
 * @param warnings       what a run reports before sending and goes on
 * @param fixtures       its fixtures and where their resources are
 * @param profiles       the profiles it names and whether the suite's IGs define them
 * @param suggestedName  a file name for it in the suite: {@code TestScript-<name>.json|xml}
 * @param file           the file it is checked as, {@code null} for a text that was not read from a file of the suite
 * @param exists         whether the suggested or given file name is a file of the suite already
 */
public record CheckedTestScript(@Nonnull String state, @Nullable String name, @Nullable String url,
                                @Nullable String version, @Nonnull String format, int tests,
                                @Nonnull List<Integer> destinations, @Nonnull List<String> readWarnings, @Nonnull List<String> problems,
                                @Nonnull List<String> warnings, @Nonnull List<FixtureLink> fixtures,
                                @Nonnull List<ProfileCoverageView> profiles, @Nullable String suggestedName,
                                @Nullable String file, boolean exists) {

    public static final String OK = "ok";
    public static final String PROBLEMS = "problems";
    public static final String UNREADABLE = "unreadable";

    public CheckedTestScript {
        destinations = List.copyOf(destinations);
        readWarnings = List.copyOf(readWarnings);
        problems = List.copyOf(problems);
        warnings = List.copyOf(warnings);
        fixtures = List.copyOf(fixtures);
        profiles = List.copyOf(profiles);
    }

    /** Whether it can be saved into a suite as far as reading and checking go. */
    public boolean passes() {
        return OK.equals(state);
    }
}

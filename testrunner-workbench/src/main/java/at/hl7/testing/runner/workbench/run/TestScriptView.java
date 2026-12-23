package at.hl7.testing.runner.workbench.run;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A TestScript in a run, from waiting to ended.
 *
 * @param index      its position in the run, from 1
 * @param suite      the suite it comes from
 * @param file       the file name in the suite's {@code Test_Scripts} folder
 * @param name       its name for reports; none if it could not be read
 * @param url        {@code TestScript.url}, if it has one
 * @param fhirVersion the FHIR version it was read as
 * @param state      {@code waiting}, {@code running} or {@code finished}
 * @param outcome    {@code pass}, {@code fail}, {@code error} or {@code skip}, once it has finished
 * @param durationMs how long it took, once it has finished
 * @param servers    the base URLs of the servers it ran against; empty if it did not run
 * @param phases     what became of each phase, once it has finished
 */
public record TestScriptView(int index, @Nonnull String suite, @Nonnull String file, @Nullable String name,
                             @Nullable String url, @Nullable String fhirVersion, @Nonnull String state,
                             @Nullable String outcome, @Nullable Long durationMs, @Nonnull List<String> servers,
                             @Nonnull List<PhaseView> phases) {

    public static final String WAITING = "waiting";
    public static final String RUNNING = "running";
    public static final String FINISHED = "finished";

    public TestScriptView {
        servers = List.copyOf(servers);
        phases = List.copyOf(phases);
    }
}

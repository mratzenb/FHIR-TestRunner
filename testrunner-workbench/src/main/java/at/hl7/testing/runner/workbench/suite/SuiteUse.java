package at.hl7.testing.runner.workbench.suite;

import at.hl7.testing.runner.workbench.ig.UsedIg;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A suite as authoring and validation use it: its folders and its IGs resolved, with what is wrong with them together. The
 * IGs are resolved as a run would, and the answer is kept for a short while so that a person who is typing is not made to wait
 * for the package cache on every pause.
 *
 * @param folders  where the files are
 * @param igs      the IGs, in the order the suite uses them
 * @param profilesFolder the suite's own {@code Profiles/} folder read as an IG, which the runner hands to the validator as
 *                 one; {@code null} if the suite has none
 * @param problems what is wrong with the IGs together (another FHIR version, a canonical URL two of them define)
 */
public record SuiteUse(@Nonnull SuiteFolders folders, @Nonnull List<UsedIg> igs, @Nullable UsedIg profilesFolder,
                       @Nonnull List<String> problems) {

    public SuiteUse {
        igs = List.copyOf(igs);
        problems = List.copyOf(problems);
    }

    /** What the validator is told to load besides the suite's profiles folder: one entry per IG. */
    @Nonnull
    public List<String> igSources() {
        return igs.stream().map(UsedIg::source).toList();
    }

    /** Whether every IG was found: if not, nothing is validated against the suite's IGs. */
    public boolean resolved() {
        return igs.stream().allMatch(UsedIg::resolved);
    }
}

package at.hl7.testing.runner.workbench.suite;

import at.hl7.testing.runner.core.model.FhirVersion;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.util.List;

/**
 * Where a suite's files are, in the runner's layout ({@code Test_Scripts}, {@code Example_Instances}, {@code Profiles}).
 * A suite outside the workspace is read, never written (ADR-0031).
 *
 * @param name        the suite
 * @param root        its folder
 * @param exists      whether the folder exists
 * @param writable    whether the workbench may write there: the folder is below the workspace
 * @param testScripts the folder of the TestScripts
 * @param examples    the folder of the Example Instances, the fixtures
 * @param profiles    the suite's own profiles folder, which the runner passes to the validator as an IG
 * @param pinned      the FHIR version the suite pins, {@code null} for {@code AUTO}
 * @param igs         the ids of the IG entries it uses, in order
 */
public record SuiteFolders(@Nonnull String name, @Nonnull Path root, boolean exists, boolean writable,
                           @Nonnull Path testScripts, @Nonnull Path examples, @Nonnull Path profiles,
                           @Nullable FhirVersion pinned, @Nonnull List<String> igs) {

    public SuiteFolders {
        igs = List.copyOf(igs);
    }
}

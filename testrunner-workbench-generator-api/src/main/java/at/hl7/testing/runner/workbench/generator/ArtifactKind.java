package at.hl7.testing.runner.workbench.generator;

/** What an artifact of a generation is. */
public enum ArtifactKind {
    /** A TestScript, to be written to {@code Test_Scripts/}. */
    TESTSCRIPT,
    /** An Example Instance a TestScript refers to, to be written to {@code Example_Instances/}. */
    FIXTURE
}

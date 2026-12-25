package at.hl7.testing.runner.core.engine;

/** What a call of the {@link TestRunner} does with the TestScripts. */
enum RunMode {
    /** Run them against the server. */
    RUN,
    /** Load and check them, send nothing. */
    CHECK
}

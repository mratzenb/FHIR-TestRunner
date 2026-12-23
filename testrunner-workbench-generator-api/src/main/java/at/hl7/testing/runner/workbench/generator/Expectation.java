package at.hl7.testing.runner.workbench.generator;

/**
 * What a fixture is meant to be against the profile it claims (ADR-0038). A fixture for a negative test is *meant* to
 * fail validation and must not be flagged for it.
 */
public enum Expectation {
    /** It should be valid. */
    VALID,
    /** It is meant to be invalid; the reason says why. */
    INVALID
}

package at.hl7.testing.runner.lab;

import org.junit.jupiter.api.BeforeAll;

/**
 * Base of the lab tests: connects to the lab server once per class. Without a server (and without Docker to start one)
 * the whole class is skipped with the reason, so a build on a machine without Docker stays green.
 */
abstract class LabIT {

    static Lab lab;

    @BeforeAll
    static void connect() {
        lab = Lab.connect();
    }
}

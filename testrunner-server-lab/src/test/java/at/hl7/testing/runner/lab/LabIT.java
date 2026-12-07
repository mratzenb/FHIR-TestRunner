package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.FhirVersion;
import org.junit.jupiter.params.BeforeParameterizedClassInvocation;
import org.junit.jupiter.params.Parameter;

/**
 * Base of the lab tests: runs the whole class once per FHIR version ({@link EachVersion}) and connects to the lab server
 * of that version. Without a server (and without Docker to start one) the run of that version is skipped with the
 * reason, so a build on a machine without Docker stays green.
 */
@EachVersion
abstract class LabIT {

    /** The lab of the version that is being run. */
    static Lab lab;

    /** The version of this run; JUnit needs a consumer of the argument, the lab is connected from it. */
    @Parameter
    FhirVersion version;

    @BeforeParameterizedClassInvocation
    static void connect(FhirVersion version) {
        lab = Lab.connect(version);
    }
}

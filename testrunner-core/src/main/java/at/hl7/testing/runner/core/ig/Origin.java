package at.hl7.testing.runner.core.ig;

/** Where a package came from when it was resolved. */
public enum Origin {

    /** It was in the package cache already, put there by this runner, the HL7 validator, the IG Publisher or SUSHI. */
    CACHE,

    /** It was downloaded from the package registry. */
    REGISTRY,

    /** It was downloaded from the CI build server ({@code #current}). */
    CI_BUILD
}

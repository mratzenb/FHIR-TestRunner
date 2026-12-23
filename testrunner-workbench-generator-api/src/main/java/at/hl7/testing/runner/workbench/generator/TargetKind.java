package at.hl7.testing.runner.workbench.generator;

/** What a generation is for; a generator declares the kinds it accepts ({@link GeneratorInfo#accepts()}). */
public enum TargetKind {
    /** A profile, named by its canonical URL, of an IG of the suite. */
    PROFILE,
    /** A resource type, e.g. {@code Patient}. */
    RESOURCE_TYPE,
    /** A CapabilityStatement, given as its text in {@link Target#reference()}. */
    CAPABILITY_STATEMENT,
    /** A server profile of the workbench, named by its id; the generator gets no URL and no credential. */
    SERVER,
    /** One or more exchanges the author chose in the explorer. */
    EXCHANGE
}

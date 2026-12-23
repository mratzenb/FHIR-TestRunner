package at.hl7.testing.runner.core.config;

/** How the HL7 FHIR Validator CLI is run. */
public enum ValidatorMode {

    /** One validator process per validation. Slow (packages are loaded every time), but nothing is shared. */
    PROCESS,

    /**
     * One long-running validator server ({@code validator_cli.jar server}) per FHIR version, profiles folder and IGs,
     * started on first use and stopped with the application. Packages are loaded once.
     */
    SERVER,

    /**
     * A validator server that is already running ({@link AttachConfig}): the runner uses it and never starts or stops
     * it, so no validator jar is needed – a slim container next to a validator container, or the validator a person
     * keeps warm with the IGs loaded. It is used only for the FHIR version and the IGs it declares.
     */
    ATTACH
}

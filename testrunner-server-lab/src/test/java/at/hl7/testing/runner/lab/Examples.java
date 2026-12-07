package at.hl7.testing.runner.lab;

/** Example resources the lab writes itself, the same for every FHIR version. */
final class Examples {

    /** The system of the Austrian social security number, the identifier AT Core Patient allows once. */
    static final String SSN_SYSTEM = "urn:oid:1.2.40.0.10.1.4.3.1";

    private Examples() {
    }

    /**
     * A Patient with two social security numbers, which AT Core Patient allows once ({@code Patient.identifier:
     * socialSecurityNumber: max allowed = 1}).
     *
     * @param claimsAtCore whether it claims the AT Core Patient profile of the server's version ({@code meta.profile}):
     *                     the server validates it against the profile and refuses it, else it accepts it
     */
    static String patientWithTwoSocialSecurityNumbers(LabServer server, boolean claimsAtCore) {
        return """
                {"resourceType": "Patient",
                 %s
                 "identifier": [
                   {"type": {"coding": [{"system": "http://terminology.hl7.org/CodeSystem/v2-0203", "code": "SS"}]},
                    "system": "%s", "value": "1234010180"},
                   {"type": {"coding": [{"system": "http://terminology.hl7.org/CodeSystem/v2-0203", "code": "SS"}]},
                    "system": "%s", "value": "5678010180"}],
                 "name": [{"family": "Claim"}]}
                """.formatted(claimsAtCore
                        ? "\"meta\": {\"profile\": [\"" + server.atCoreProfile(LabServer.AT_CORE_PATIENT) + "\"]},"
                        : "", SSN_SYSTEM, SSN_SYSTEM);
    }
}

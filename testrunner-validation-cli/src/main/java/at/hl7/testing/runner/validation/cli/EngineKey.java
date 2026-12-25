package at.hl7.testing.runner.validation.cli;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.ValidationRequest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * What a validator loads: the packages of one FHIR version and the definitions of a suite. A {@link ValidatorServer} is bound
 * to one, and {@link PackageCacheGate} warms the package cache once for each. Two suites with the same definitions have the
 * same key, also if the folder is the profiles folder of one and an IG of the other: the validator is started with the same
 * arguments.
 *
 * @param version     the FHIR version
 * @param definitions what the validator gets as {@code -ig}, in this order: the profiles folder of the suite, if there is one,
 *                    then its IGs
 */
record EngineKey(FhirVersion version, List<String> definitions) {

    static EngineKey of(ValidationRequest request) {
        List<String> definitions = new ArrayList<>();
        Path profilesDir = request.profilesDir() == null ? null : request.profilesDir().toAbsolutePath().normalize();
        if (profilesDir != null && Files.isDirectory(profilesDir)) {
            definitions.add(profilesDir.toString());
        }
        definitions.addAll(request.igs());
        return new EngineKey(request.fhirVersion(), List.copyOf(definitions));
    }

    @Override
    public String toString() {
        return "FHIR " + version + " (IGs " + (definitions.isEmpty() ? "-" : definitions) + ")";
    }
}

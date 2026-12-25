package at.hl7.testing.runner.core.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FhirVersionTest {

    @Test
    void isNamedByEveryFormOfItselfAndByNothingElse() {
        assertThat(new String[] {"R4", "r4", " 4.0 ", "4.0.1"}).allMatch(FhirVersion.R4::isNamedBy);
        assertThat(new String[] {"R5", "4.3.0", "AUTO", ""}).noneMatch(FhirVersion.R4::isNamedBy);
    }
}

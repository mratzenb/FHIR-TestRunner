package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.model.FhirVersion;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The choice of the versions the lab runs on; needs no server. */
class LabVersionsTest {

    @Test
    void theLabHasServersForR4AndR5() {
        assertThat(LabServer.versions()).containsExactlyInAnyOrder(FhirVersion.R4, FhirVersion.R5);
    }

    @Test
    void versionsAreWrittenLikeInTheConfigurationOfTheRunner() {
        assertThat(LabVersions.parse("R5")).containsExactly(FhirVersion.R5);
        assertThat(LabVersions.parse("r5, 4.0")).containsExactly(FhirVersion.R4, FhirVersion.R5);
        assertThat(LabVersions.parse("R5,R4,R5")).containsExactly(FhirVersion.R4, FhirVersion.R5);
    }

    @Test
    void aVersionWithoutAServerIsRefused() {
        assertThatThrownBy(() -> LabVersions.parse("R4,R6")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("R6").hasMessageContaining("R4, R5");
        assertThatThrownBy(() -> LabVersions.parse("R7")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theCanonicalUrlOfAnAtCoreProfileFollowsTheVersion() {
        assertThat(LabServer.atCoreProfile(FhirVersion.R4, "at-core-patient"))
                .isEqualTo("https://fhir.hl7.at/core/r4/StructureDefinition/at-core-patient");
        assertThat(LabServer.atCoreProfile(FhirVersion.R5, "at-core-patient"))
                .isEqualTo("https://fhir.hl7.at/core/r5/StructureDefinition/at-core-patient");
    }

    @Test
    void theTestdataOfAVersionHasTheExampleInstancesAndProfilesTheLabServerNeeds() {
        for (FhirVersion version : LabServer.versions()) {
            assertThat(LabServer.testdata(version).resolve("Profiles")
                    .resolve("StructureDefinition-" + LabServer.AT_CORE_PATIENT + ".json")).as(version.name()).exists();
            assertThat(LabServer.testdata(version).resolve("Example_Instances")
                    .resolve("Patient-HL7ATCorePatientExample01.json")).as(version.name()).exists();
        }
    }
}

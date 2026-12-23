package at.hl7.testing.runner.core.ig;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Package ids and versions as a suite or a dependency names them, and the long names of tar archives. */
class PackageRefTest {

    @Test
    void packageIdsAndVersions() {
        assertThat(PackageRef.parse("hl7.at.fhir.core.r4#2.1.x")).hasValueSatisfying(r -> {
            assertThat(r.isWildcard()).isTrue();
            assertThat(r.matches("2.1.12")).isTrue();
            assertThat(r.matches("2.10.1")).isFalse();
            assertThat(r.matches("2.1.0-ballot")).isFalse();
        });
        assertThat(PackageRef.parse("example.ig#current$feature-1")).hasValueSatisfying(r -> {
            assertThat(r.isCurrent()).isTrue();
            assertThat(r.branch()).contains("feature-1");
        });
        assertThat(PackageRef.parse("hl7.fhir.r4.core#4.0.1")).hasValueSatisfying(r -> assertThat(r.isCore()).isTrue());
        assertThat(PackageRef.parse("hl7.fhir.uv.extensions.r4#5.3.0"))
                .hasValueSatisfying(r -> assertThat(r.isCore()).isFalse());
        assertThat(PackageRef.parse("no-version")).isEmpty();
        assertThat(PackageRef.parse("example.ig#")).isEmpty();
        assertThat(PackageRef.parse("example.ig#.hidden")).isEmpty();
        assertThat(PackageRef.parse("example.ig#1/2")).isEmpty();
    }

    @Test
    void thePathOfAPaxHeaderIsTheNameOfTheNextEntry() {
        assertThat(Tar.paxPath("20 mtime=1700000000\n30 path=package/a/long/name\n")).isEqualTo("package/a/long/name");
        assertThat(Tar.paxPath("20 mtime=1700000000\n")).isNull();
    }

    @Test
    void aPackageIdIsRecognisedForTheCallersOfTheResolver() {
        assertThat(PackageResolver.isPackageId("hl7.at.fhir.core.r4#2.1.0")).isTrue();
        assertThat(PackageResolver.isPackageId("Profiles/folder")).isFalse();
        assertThat(PackageResolver.isPackageId("../evil#1")).isFalse();
    }
}

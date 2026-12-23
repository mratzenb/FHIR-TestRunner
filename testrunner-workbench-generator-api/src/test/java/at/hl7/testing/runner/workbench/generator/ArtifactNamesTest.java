package at.hl7.testing.runner.workbench.generator;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The rules of ADR-0031 for a file name: a name is never a path. */
class ArtifactNamesTest {

    @Test
    void aTestScriptIsNamedTestScriptDashSomethingWithAnExtension() {
        assertThat(ArtifactNames.isTestScript("TestScript-patient-create.json")).isTrue();
        assertThat(ArtifactNames.isTestScript("TestScript-a.xml")).isTrue();
        assertThat(ArtifactNames.isTestScript("patient-create.json")).isFalse();
        assertThat(ArtifactNames.isTestScript("TestScript-.json")).isFalse();
        assertThat(ArtifactNames.isTestScript("TestScript-a.txt")).isFalse();
    }

    @Test
    void aFixtureIsNamedTypeDashIdWithAnExtension() {
        assertThat(ArtifactNames.isFixture("Patient-Example01.json")).isTrue();
        assertThat(ArtifactNames.isFixture("Organization-Organization-example-f001-burgersXML.xml")).isTrue();
        assertThat(ArtifactNames.isFixture("Patient.json")).isFalse();
        assertThat(ArtifactNames.isFixture("-Patient.json")).isFalse();
    }

    @Test
    void noNameLeavesItsFolder() {
        for (String bad : new String[]{"../TestScript-x.json", "TestScript-../x.json", "a/TestScript-x.json",
                "TestScript-x\\y.json", "TestScript-x y.json", "TestScript-x.json\u0000", "/etc/passwd.json", "",
                "TestScript-" + "a".repeat(200) + ".json", "C:TestScript-x.json"}) {
            assertThat(ArtifactNames.isTestScript(bad)).as(bad).isFalse();
            assertThat(ArtifactNames.isFixture(bad)).as(bad).isFalse();
            assertThat(ArtifactNames.isFile(bad)).as(bad).isFalse();
        }
        assertThat(ArtifactNames.isTestScript(null)).isFalse();
    }

    @Test
    void theProblemSaysWhatAnAcceptableNameLooksLike() {
        assertThat(ArtifactNames.problem(ArtifactKind.TESTSCRIPT, "x.json")).contains("TestScript-<name>");
        assertThat(ArtifactNames.problem(ArtifactKind.FIXTURE, "x.json")).contains("<Type>-<id>");
        assertThat(ArtifactNames.problem(ArtifactKind.FIXTURE, "Patient-x.json")).isNull();
    }
}

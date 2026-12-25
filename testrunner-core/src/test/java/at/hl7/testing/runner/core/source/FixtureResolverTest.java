package at.hl7.testing.runner.core.source;

import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FixtureDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FixtureResolverTest {

    @TempDir
    Path dir;
    private FixtureResolver resolver;

    @BeforeEach
    void start() {
        resolver = new FixtureResolver(Body.json("""
                {"resourceType":"TestScript","contained":[{"resourceType":"Patient","id":"in"}]}"""),
                new ExampleInstanceResolver(dir));
    }

    @Test
    void aFixtureIsContainedOrAnExampleInstance() throws Exception {
        Path file = Files.writeString(dir.resolve("Patient-A.json"), "{\"resourceType\":\"Patient\"}");

        assertThat(resolve("#in")).satisfies(r -> {
            assertThat(r.body().text()).contains("\"in\"");
            assertThat(r.file()).isNull();
            assertThat(r.problem()).isNull();
        });
        assertThat(resolve("Patient/A")).satisfies(r -> {
            assertThat(r.body().text()).contains("Patient");
            assertThat(r.file()).isEqualTo(file);
            assertThat(r.problem()).isNull();
        });
        assertThat(resolve(null)).as("it only reserves its id").isEqualTo(
                new FixtureResolver.Resolved(null, null, List.of(), null));
    }

    @Test
    void aMissingResourceIsAProblemThatSaysWhereItWasLookedFor() {
        assertThat(resolve("Patient/X")).satisfies(r -> {
            assertThat(r.body()).isNull();
            assertThat(r.forChecks().text()).isEqualTo("{}");
            assertThat(r.tried()).contains(dir.resolve("Patient-X.json"), dir.resolve("X.xml"));
            assertThat(r.problem()).contains("fixture 'f'", "'Patient/X'", "Patient-X.json", "X.xml");
        });
        assertThat(resolve("#out").problem()).contains("Fixture 'f'", "'#out'", "contained: [in]");
    }

    private FixtureResolver.Resolved resolve(String reference) {
        return resolver.resolve(new FixtureDefinition("f", false, false, reference));
    }
}

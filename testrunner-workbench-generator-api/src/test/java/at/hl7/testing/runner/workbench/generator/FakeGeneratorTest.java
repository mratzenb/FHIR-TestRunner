package at.hl7.testing.runner.workbench.generator;

import at.hl7.testing.runner.core.model.FhirVersion;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The fake generator is the reference of the contract: it passes the kit, for both FHIR versions. */
class FakeGeneratorTest extends GeneratorContractTest {

    @Override
    protected Generator generator() {
        return new FakeGenerator();
    }

    @Override
    protected List<GenerationRequest> sampleRequests() {
        return List.of(request(FhirVersion.R4, Map.of("count", "3", "invalidLast", "true"), 7L),
                request(FhirVersion.R5, Map.of(), 11L));
    }

    private static GenerationRequest request(FhirVersion version, Map<String, String> options, Long seed) {
        return new GenerationRequest(version, List.of(), Target.of(TargetKind.RESOURCE_TYPE, "Patient"), options, seed,
                Set.of("TestScript-existing.json"));
    }

    @Test
    void theSeedDecidesWhatIsMade() {
        GenerationContext context = context(10, 100_000);

        GenerationResult one = new FakeGenerator().generate(request(FhirVersion.R4, Map.of(), 1L), context);
        GenerationResult other = new FakeGenerator().generate(request(FhirVersion.R4, Map.of(), 2L), context);

        assertThat(one).isNotEqualTo(other);
    }

    @Test
    void aFixtureMeantToBeInvalidSaysWhy() {
        GenerationResult result = new FakeGenerator().generate(request(FhirVersion.R4,
                Map.of("count", "2", "invalidLast", "true"), 1L), context(10, 100_000));

        assertThat(result.artifacts()).filteredOn(a -> a.expectation() == Expectation.INVALID).singleElement()
                .satisfies(a -> assertThat(a.expectationReason()).isNotBlank());
    }

    @Test
    void failingIsAGenerationException() {
        assertThatThrownBy(() -> new FakeGenerator().generate(request(FhirVersion.R4, Map.of("fail", "true"), 1L),
                context(10, 100_000))).isInstanceOf(GenerationException.class).hasMessageContaining("told to fail");
    }

    @Test
    void settingsArePassedOn() {
        FakeGenerator generator = new FakeGenerator();

        generator.configure(Map.of("path", "/opt/generator"));

        assertThat(generator.settings()).containsEntry("path", "/opt/generator");
    }
}

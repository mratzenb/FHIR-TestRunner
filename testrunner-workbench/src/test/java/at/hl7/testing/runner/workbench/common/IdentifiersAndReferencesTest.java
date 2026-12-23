package at.hl7.testing.runner.workbench.common;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class IdentifiersAndReferencesTest {

    @Test
    void idsArePlainBecauseTheyAreInUrlsAndFiles() {
        assertThat(Identifiers.isValid("local-hapi.r4_1")).isTrue();
        for (String bad : new String[]{"", "-x", "a b", "a/b", "../x", "ä", "x".repeat(65)}) {
            assertThat(Identifiers.isValid(bad)).as(bad).isFalse();
        }
    }

    @Test
    void aSlugIsMadeFromAName() {
        assertThat(Identifiers.slug("My Local HAPI (R4)")).isEqualTo("my-local-hapi-r4");
        assertThat(Identifiers.slug("  ")).isEqualTo("entry");
        assertThat(Identifiers.isValid(Identifiers.slug("Ünï cödé " + "x".repeat(100)))).isTrue();
        assertThat(Identifiers.unique("a", List.of("a", "a-2"))).isEqualTo("a-3");
    }

    @Test
    void aCredentialIsAReferenceWithAnOptionalSchemeNeverAValue() {
        assertThat(References.isCredential("${TOKEN}")).isTrue();
        assertThat(References.isCredential("Bearer ${FHIR_TOKEN}")).isTrue();
        assertThat(References.isCredential("Bearer abc")).isFalse();
        assertThat(References.isCredential("Bearer ${A}${B}")).isFalse();
        assertThat(References.isCredential("abc${A}")).isFalse();
        assertThat(References.isReference("${A_1}")).isTrue();
        assertThat(References.isReference("Bearer ${A}")).isFalse();
    }

    @Test
    void referencesAreResolvedFromTheEnvironmentAndWhatIsMissingIsNamedNeverShown() {
        Map<String, String> environment = Map.of("A", "1", "EMPTY", "");
        Set<String> missing = new LinkedHashSet<>();

        String resolved = References.resolve("x ${A} ${B} ${EMPTY} $${A}", environment::get, missing);

        assertThat(resolved).isEqualTo("x 1 ${B} ${EMPTY} $1");
        assertThat(missing).containsExactly("B", "EMPTY");
        assertThat(References.resolveOrNull(null, environment::get, missing)).isNull();
    }
}

package at.hl7.testing.runner.core.source;

import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.ContentFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ExampleInstanceResolverTest {

    @Test
    void candidatesForBothReferenceSpellings() {
        assertThat(ExampleInstanceResolver.candidates("Patient/Foo")).containsExactly("Patient-Foo", "Foo");
        assertThat(ExampleInstanceResolver.candidates("Patient-Foo.html")).containsExactly("Patient-Foo");
        assertThat(ExampleInstanceResolver.candidates("http://x/fhir/Patient/Foo")).containsExactly("Patient-Foo", "Foo");
    }

    @Test
    void loadsJsonOrXml(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("Patient-A.json"), "{\"resourceType\":\"Patient\"}");
        Files.writeString(dir.resolve("Patient-B.xml"), "<Patient xmlns=\"http://hl7.org/fhir\"/>");
        ExampleInstanceResolver resolver = new ExampleInstanceResolver(dir);

        assertThat(resolver.find("Patient/A")).map(Body::format).contains(ContentFormat.JSON);
        assertThat(resolver.find("Patient-B.html")).map(Body::format).contains(ContentFormat.XML);
        assertThat(resolver.find("Patient/C")).isEmpty();
    }
}

package at.hl7.testing.runner.core.ig;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.testsupport.FakePackageServer;
import at.hl7.testing.runner.testsupport.SampleData;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Resolving and describing IGs as a run does, with two small IGs of the tests' own ({@code example.ig} and
 * {@code other.ig}) – none of them AT Core, so that a hidden dependency on one IG fails here. Packages come from
 * {@link FakePackageServer} through the real HTTP client, folders and files from a temporary folder.
 */
class ImplementationGuidesTest {

    @TempDir
    Path cache;
    @TempDir
    Path work;
    FakePackageServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.close();
        }
    }

    ImplementationGuides guides() {
        server = server == null ? FakePackageServer.start() : server;
        return new ImplementationGuides(new PackagesConfig(cache, server.registry(), server.ciBuild()),
                HttpConfig.defaults());
    }

    static String definition(String id, String url, String name, String type, String kind, String derivation) {
        return """
                {"resourceType":"StructureDefinition","id":"%s","url":"%s","version":"1.0.0","name":"%s",
                 "status":"active","fhirVersion":"4.0.1","kind":"%s","abstract":false,"type":"%s",
                 "derivation":"%s","snapshot":{"element":[{"id":"%s"}]}}""".formatted(id, url, name, kind, type,
                derivation, type);
    }

    /** What the IG Publisher writes: no name. */
    static String index(String... filenameIdUrlTypeKindDerivation) {
        StringBuilder files = new StringBuilder();
        for (int i = 0; i < filenameIdUrlTypeKindDerivation.length; i += 6) {
            files.append(i > 0 ? "," : "").append("""
                    {"filename":"%s","resourceType":"StructureDefinition","id":"%s","url":"%s","version":"1.0.0",
                     "kind":"%s","type":"%s","derivation":"%s"}""".formatted(filenameIdUrlTypeKindDerivation[i],
                    filenameIdUrlTypeKindDerivation[i + 1], filenameIdUrlTypeKindDerivation[i + 2],
                    filenameIdUrlTypeKindDerivation[i + 4], filenameIdUrlTypeKindDerivation[i + 3],
                    filenameIdUrlTypeKindDerivation[i + 5]));
        }
        return "{\"index-version\":2,\"files\":[{\"filename\":\"ImplementationGuide-x.json\","
                + "\"resourceType\":\"ImplementationGuide\",\"id\":\"x\",\"url\":\"http://example.org/ig\"},"
                + files + "]}";
    }

    byte[] exampleIg(String version, Map<String, String> dependencies) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("StructureDefinition-example-patient.json", definition("example-patient",
                "http://example.org/fhir/StructureDefinition/example-patient", "ExamplePatient", "Patient", "resource",
                "constraint"));
        files.put("StructureDefinition-example-address.json", definition("example-address",
                "http://example.org/fhir/StructureDefinition/example-address", "ExampleAddress", "Address",
                "complex-type", "constraint"));
        files.put("ImplementationGuide-x.json", "{\"resourceType\":\"ImplementationGuide\",\"id\":\"x\"}");
        files.put(".index.json", index(
                "StructureDefinition-example-patient.json", "example-patient",
                "http://example.org/fhir/StructureDefinition/example-patient", "Patient", "resource", "constraint",
                "StructureDefinition-example-address.json", "example-address",
                "http://example.org/fhir/StructureDefinition/example-address", "Address", "complex-type",
                "constraint"));
        return FakePackageServer.archive("example.ig", version, "4.0.1", dependencies, files);
    }

    @Test
    void aPackageFromTheRegistryWithItsProfilesFromTheIndexAndItsDependencies() {
        server = FakePackageServer.start();
        Map<String, String> dependencies = new LinkedHashMap<>();
        dependencies.put("hl7.fhir.r4.core", "4.0.1");
        dependencies.put("other.ig", "2.0.0");
        server.publish("example.ig", "1.0.0", exampleIg("1.0.0", dependencies));
        server.publish("other.ig", "2.0.0", FakePackageServer.archive("other.ig", "2.0.0", "4.0.1",
                Map.of("deep.ig", "3.0.0"), Map.of()));
        server.publish("deep.ig", "3.0.0", FakePackageServer.archive("deep.ig", "3.0.0", "4.0.1", Map.of(), Map.of()));

        try (ImplementationGuides guides = guides()) {
            IgDescription ig = guides.describe("example.ig#1.0.0");

            assertThat(ig.kind()).isEqualTo(IgDescription.Kind.PACKAGE);
            assertThat(ig.resolved()).isTrue();
            assertThat(ig.problems()).isEmpty();
            assertThat(ig.name()).isEqualTo("example.ig");
            assertThat(ig.requestedVersion()).isEqualTo("1.0.0");
            assertThat(ig.version()).isEqualTo("1.0.0");
            assertThat(ig.moving()).isFalse();
            assertThat(ig.origin()).isEqualTo(Origin.REGISTRY);
            assertThat(ig.checksum()).isEqualTo(ChecksumState.VERIFIED);
            assertThat(ig.directory()).isEqualTo(cache.resolve("example.ig#1.0.0/package"));
            assertThat(ig.fhirVersions()).containsExactly("4.0.1");
            assertThat(ig.id()).isEqualTo("example.ig#1.0.0");
            assertThat(ig.isLocalCopy()).isFalse();
            assertThat(ig.dependencies()).as("the core package is left out, the others are resolved transitively")
                    .extracting(PackageDependency::id, PackageDependency::requiredBy, PackageDependency::status)
                    .containsExactly(
                            Tuple.tuple("other.ig#2.0.0", "example.ig#1.0.0",
                                    PackageDependency.Status.RESOLVED),
                            Tuple.tuple("deep.ig#3.0.0", "other.ig#2.0.0",
                                    PackageDependency.Status.RESOLVED));
            assertThat(ig.dependencies().getFirst().resolved().origin()).isEqualTo(Origin.REGISTRY);
            assertThat(ig.dependencies().getFirst().resolved().checksum()).isEqualTo(ChecksumState.VERIFIED);
            assertThat(ig.profiles()).extracting(IgProfile::url, IgProfile::name, IgProfile::type, IgProfile::kind,
                            IgProfile::derivation, IgProfile::file)
                    .as("from .index.json, the name from the definition because the index has none")
                    .containsExactlyInAnyOrder(
                            Tuple.tuple("http://example.org/fhir/StructureDefinition/example-patient",
                                    "ExamplePatient", "Patient", "resource", "constraint",
                                    "StructureDefinition-example-patient.json"),
                            Tuple.tuple("http://example.org/fhir/StructureDefinition/example-address",
                                    "ExampleAddress", "Address", "complex-type", "constraint",
                                    "StructureDefinition-example-address.json"));
            assertThat(ig.notIndexed()).isEmpty();
        }
    }

    @Test
    void aVersionThatMovesIsShownAsMovingWithTheVersionFound() {
        server = FakePackageServer.start();
        server.publish("example.ig", "1.0.2", exampleIg("1.0.2", Map.of()));
        server.publish("example.ig", "1.0.3", exampleIg("1.0.3", Map.of()));

        try (ImplementationGuides guides = guides()) {
            IgDescription wildcard = guides.describe("example.ig#1.0.x");

            assertThat(wildcard.requestedVersion()).isEqualTo("1.0.x");
            assertThat(wildcard.version()).isEqualTo("1.0.3");
            assertThat(wildcard.id()).isEqualTo("example.ig#1.0.3");
            assertThat(wildcard.moving()).isTrue();
            assertThat(wildcard.origin()).isEqualTo(Origin.REGISTRY);

            IgDescription again = guides.describe("example.ig#1.0.x");
            assertThat(again.version()).isEqualTo("1.0.3");
        }
        try (ImplementationGuides later = guides()) {
            IgDescription fromCache = later.describe("example.ig#1.0.x");
            assertThat(fromCache.origin()).as("in the cache from now on").isEqualTo(Origin.CACHE);
            assertThat(fromCache.checksum()).isEqualTo(ChecksumState.NOT_CHECKED);
        }
    }

    @Test
    void aPackageTheRegistryListsWithoutAChecksumHasNoneAndTheCiBuildNeverHas() throws Exception {
        server = FakePackageServer.start();
        server.publish("example.ig", "1.0.0", exampleIg("1.0.0", Map.of()), null);
        server.build("other.ig", "example/other", null, "2026-10-20T04:53:02+00:00", "20261020045302",
                FakePackageServer.archive("other.ig", "2.1.0", "4.0.1", Map.of(), Map.of()));

        try (ImplementationGuides guides = guides()) {
            IgDescription released = guides.describe("example.ig#1.0.0");
            IgDescription ci = guides.describe("other.ig#current");

            assertThat(released.origin()).isEqualTo(Origin.REGISTRY);
            assertThat(released.checksum()).as("downloaded, but nothing to verify it against")
                    .isEqualTo(ChecksumState.ABSENT);
            assertThat(ci.origin()).isEqualTo(Origin.CI_BUILD);
            assertThat(ci.checksum()).isEqualTo(ChecksumState.ABSENT);
            assertThat(ci.requestedVersion()).isEqualTo("current");
            assertThat(ci.version()).as("kept under the version asked for").isEqualTo("current");
            assertThat(ci.moving()).isTrue();
        }
    }

    @Test
    void aCachedCiBuildThatIsTheLatestIsFromTheCache() throws Exception {
        server = FakePackageServer.start();
        server.build("other.ig", "example/other", null, "2026-10-20T04:53:02+00:00", "20261020045302",
                FakePackageServer.archive("other.ig", "2.1.0", "4.0.1", Map.of(), Map.of()));
        try (ImplementationGuides guides = guides()) {
            guides.describe("other.ig#current");
        }
        Path manifest = cache.resolve("other.ig#current/package/package.json");
        Files.writeString(manifest, Files.readString(manifest).replaceFirst("\\{", "{\"date\":\"20261020045302\","));

        try (ImplementationGuides guides = guides()) {
            IgDescription ig = guides.describe("other.ig#current");

            assertThat(ig.origin()).isEqualTo(Origin.CACHE);
            assertThat(ig.date()).as("the build, for reproducibility").isEqualTo("20261020045302");
            assertThat(ig.moving()).isTrue();
        }
    }

    @Test
    void aPackageWithoutAnIndexIsReadFileByFileAndWhatCannotBeReadIsListedNotDropped() {
        server = FakePackageServer.start();
        Map<String, String> files = new LinkedHashMap<>();
        files.put("StructureDefinition-a.json", definition("a", "http://example.org/StructureDefinition/a", "A",
                "Patient", "resource", "constraint"));
        files.put("StructureDefinition-b.xml", "<StructureDefinition xmlns=\"http://hl7.org/fhir\"/>");
        files.put("StructureDefinition-broken.json", "{\"resourceType\":\"StructureDefinition\",");
        files.put("StructureDefinition-nourl.json", "{\"resourceType\":\"StructureDefinition\",\"id\":\"nourl\"}");
        files.put("ValueSet-v.json", "{\"resourceType\":\"ValueSet\",\"url\":\"http://example.org/ValueSet/v\"}");
        server.publish("example.ig", "1.0.0", FakePackageServer.archive("example.ig", "1.0.0", "4.0.1", Map.of(), files));

        try (ImplementationGuides guides = guides()) {
            IgDescription ig = guides.describe("example.ig#1.0.0");

            assertThat(ig.profiles()).extracting(IgProfile::url).containsExactly("http://example.org/StructureDefinition/a");
            assertThat(ig.notIndexed()).hasSize(3)
                    .anySatisfy(n -> assertThat(n).startsWith("StructureDefinition-b.xml: XML is not read"))
                    .anySatisfy(n -> assertThat(n).startsWith("StructureDefinition-broken.json: cannot be read"))
                    .anySatisfy(n -> assertThat(n).isEqualTo("StructureDefinition-nourl.json: the StructureDefinition"
                            + " has no canonical URL"));
            assertThat(ig.problems()).as("it has a profile, so it is not empty").isEmpty();
        }
    }

    @Test
    void aPackageThatCannotBeFoundIsDescribedWithTheProblemNotThrown() {
        server = FakePackageServer.start();
        server.publish("example.ig", "1.0.0", exampleIg("1.0.0", Map.of()));

        try (ImplementationGuides guides = guides()) {
            IgDescription ig = guides.describe("example.ig#9.9.9");

            assertThat(ig.resolved()).isFalse();
            assertThat(ig.kind()).isEqualTo(IgDescription.Kind.PACKAGE);
            assertThat(ig.problems()).singleElement().asString().contains("Package example.ig#9.9.9 is not in the registry");
            assertThat(ig.profiles()).isEmpty();
            assertThat(ig.directory()).isNull();
            assertThat(ig.id()).as("what was written").isEqualTo("example.ig#9.9.9");
        }
    }

    @Test
    void aDependencyThatCannotBeResolvedIsNamedWithThePackageThatNeedsIt() {
        server = FakePackageServer.start();
        server.publish("example.ig", "1.0.0", exampleIg("1.0.0", Map.of("other.ig", "7.7.7", "weird.ig", "^1.0.0")));
        server.publish("other.ig", "2.0.0", FakePackageServer.archive("other.ig", "2.0.0", "4.0.1", Map.of(), Map.of()));

        try (ImplementationGuides guides = guides()) {
            IgDescription ig = guides.describe("example.ig#1.0.0");

            assertThat(ig.resolved()).as("the IG itself was found").isTrue();
            assertThat(ig.dependencies()).extracting(PackageDependency::name, PackageDependency::status)
                    .containsExactlyInAnyOrder(
                            Tuple.tuple("other.ig", PackageDependency.Status.UNRESOLVABLE),
                            Tuple.tuple("weird.ig", PackageDependency.Status.LEFT_TO_VALIDATOR));
            assertThat(ig.problems()).singleElement().asString()
                    .contains("Package other.ig#7.7.7 is not in the registry")
                    .endsWith("(a dependency of example.ig#1.0.0)");
            assertThat(ig.dependencies().stream().filter(d -> d.name().equals("weird.ig")).findFirst().orElseThrow().id())
                    .as("as written, for the validator").isEqualTo("weird.ig#^1.0.0");
        }
    }

    @Test
    void aFolderIsALocalCopyWithItsProfilesAndWhatCouldNotBeRead() throws Exception {
        Path folder = Files.createDirectories(work.resolve("Profiles"));
        Files.writeString(folder.resolve("StructureDefinition-a.json"), definition("a",
                "http://example.org/StructureDefinition/a", "A", "Patient", "resource", "constraint"));
        Files.writeString(folder.resolve("StructureDefinition-b.json"), definition("b",
                "http://example.org/StructureDefinition/b", "B", "Observation", "resource", "constraint"));
        Files.writeString(folder.resolve("StructureDefinition-c.xml"), "<StructureDefinition/>");
        Files.writeString(folder.resolve("notes.txt"), "not a definition");
        Files.writeString(folder.resolve("CodeSystem-x.json"), "{\"resourceType\":\"CodeSystem\"}");

        try (ImplementationGuides guides = guides()) {
            IgDescription ig = guides.describe(folder.toString());

            assertThat(ig.kind()).isEqualTo(IgDescription.Kind.FOLDER);
            assertThat(ig.isLocalCopy()).isTrue();
            assertThat(ig.resolved()).isTrue();
            assertThat(ig.version()).as("a folder has no version").isNull();
            assertThat(ig.origin()).isNull();
            assertThat(ig.checksum()).isEqualTo(ChecksumState.NOT_CHECKED);
            assertThat(ig.fhirVersions()).containsExactly("4.0.1");
            assertThat(ig.profiles()).extracting(IgProfile::name, IgProfile::file)
                    .containsExactly(Tuple.tuple("A", "StructureDefinition-a.json"),
                            Tuple.tuple("B", "StructureDefinition-b.json"));
            assertThat(ig.notIndexed()).containsExactly("StructureDefinition-c.xml: XML is not read, only JSON");
            assertThat(ig.id()).isEqualTo(folder.toAbsolutePath().normalize().toString());
            assertThat(server.requests()).as("a folder needs no registry").isEmpty();
        }
    }

    @Test
    void aFileIsALocalCopyOfOneDefinition() throws Exception {
        Path file = work.resolve("StructureDefinition-a.json");
        Files.writeString(file, definition("a", "http://example.org/StructureDefinition/a", "A", "Patient", "resource",
                "constraint"));

        try (ImplementationGuides guides = guides()) {
            IgDescription ig = guides.describe(file.toString());

            assertThat(ig.kind()).isEqualTo(IgDescription.Kind.FILE);
            assertThat(ig.profiles()).singleElement().satisfies(p -> {
                assertThat(p.url()).isEqualTo("http://example.org/StructureDefinition/a");
                assertThat(p.file()).isEqualTo("StructureDefinition-a.json");
            });
        }
    }

    @Test
    void aRelativeFolderIsLookedForBelowTheGivenBase() throws Exception {
        Path folder = Files.createDirectories(work.resolve("suite/Profiles"));
        Files.writeString(folder.resolve("StructureDefinition-a.json"), definition("a",
                "http://example.org/StructureDefinition/a", "A", "Patient", "resource", "constraint"));

        try (ImplementationGuides guides = guides()) {
            assertThat(guides.describe("suite/Profiles", work).profiles()).hasSize(1);
            assertThat(guides.describe("suite/Profiles", work.resolve("elsewhere")).kind())
                    .isEqualTo(IgDescription.Kind.UNKNOWN);
        }
    }

    @Test
    void aFolderWithoutAnyDefinitionIsAProblem() throws Exception {
        Path folder = Files.createDirectories(work.resolve("empty"));
        Files.writeString(folder.resolve("readme.md"), "nothing here");

        try (ImplementationGuides guides = guides()) {
            IgDescription ig = guides.describe(folder.toString());

            assertThat(ig.resolved()).isTrue();
            assertThat(ig.problems()).singleElement().asString().endsWith("holds no StructureDefinition: there is no"
                    + " profile in it");
        }
    }

    @Test
    void whatIsNeitherAPathNorAPackageIdIsUnknown() {
        try (ImplementationGuides guides = guides()) {
            IgDescription ig = guides.describe("no-such-folder");

            assertThat(ig.kind()).isEqualTo(IgDescription.Kind.UNKNOWN);
            assertThat(ig.resolved()).isFalse();
            assertThat(ig.problems()).singleElement().asString()
                    .contains("'no-such-folder' is neither a folder or file that exists nor a package id with version");
        }
    }

    @Test
    void anIgThatCannotBeUsedAnIgForAnotherVersionAndAnAmbiguousUrlAreProblemsOfTheSuite() throws Exception {
        server = FakePackageServer.start();
        server.publish("example.ig", "1.0.0", exampleIg("1.0.0", Map.of()));
        Path folder = Files.createDirectories(work.resolve("Profiles"));
        Files.writeString(folder.resolve("StructureDefinition-copy.json"), definition("example-patient",
                "http://example.org/fhir/StructureDefinition/example-patient", "Copy", "Patient", "resource",
                "constraint"));
        Path r5 = Files.createDirectories(work.resolve("r5"));
        Files.writeString(r5.resolve("StructureDefinition-r5.json"), definition("r5",
                "http://example.org/StructureDefinition/r5", "R5", "Patient", "resource", "constraint")
                .replace("4.0.1", "5.0.0"));

        try (ImplementationGuides guides = guides()) {
            IgDescription pack = guides.describe("example.ig#1.0.0");
            IgDescription copy = guides.describe(folder.toString());
            IgDescription five = guides.describe(r5.toString());
            IgDescription gone = guides.describe("example.ig#9.9.9");

            assertThat(ImplementationGuides.suiteProblems(List.of(pack, copy), FhirVersion.R4)).singleElement()
                    .asString().contains("The canonical URL http://example.org/fhir/StructureDefinition/example-patient"
                            + " is defined by example.ig#1.0.0 and", "so it is ambiguous");
            assertThat(ImplementationGuides.suiteProblems(List.of(pack, five), FhirVersion.R4)).singleElement()
                    .asString().contains("is for FHIR 5.0.0, the suite is FHIR R4");
            assertThat(ImplementationGuides.suiteProblems(List.of(pack, five), null)).as("AUTO is not checked")
                    .isEmpty();
            assertThat(ImplementationGuides.suiteProblems(List.of(gone), FhirVersion.R4)).singleElement().asString()
                    .startsWith("IG example.ig#9.9.9 cannot be used: Package example.ig#9.9.9 is not in the registry");
            assertThat(ImplementationGuides.suiteProblems(List.of(pack), FhirVersion.R4)).isEmpty();
        }
    }

    @Test
    void theIgApiNamesNoIgOfItsOwn() throws IOException {
        Path folder = SampleData.root().resolveSibling("testrunner-core/src/main/java/at/hl7/testing/runner/core/ig");
        List<String> sources;
        try (Stream<Path> files = Files.list(folder)) {
            sources = files.filter(f -> f.toString().endsWith(".java")).map(f -> {
                try {
                    return f.getFileName() + ":" + Files.readString(f, StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            }).toList();
        }

        assertThat(sources).isNotEmpty().noneMatch(s -> s.contains("hl7.at") || s.contains("at-core")
                || s.contains("AT Core") || s.contains("HL7ATCore"));
    }

    /** What a laptop without a network sees, e.g. in a workshop. */
    @Test
    void aRegistryThatCannotBeReachedIsNamedAsTheReason() {
        URI registry;
        try (FakePackageServer stopped = FakePackageServer.start()) {
            registry = stopped.registry();
        }

        try (ImplementationGuides guides = new ImplementationGuides(new PackagesConfig(cache, registry, registry),
                HttpConfig.defaults())) {
            assertThat(guides.describe("example.ig#1.0.0").problems()).singleElement().asString()
                    .contains("Package example.ig#1.0.0", registry.toString())
                    .endsWith("cannot be read: no connection to " + registry.getHost());
        }
    }
}

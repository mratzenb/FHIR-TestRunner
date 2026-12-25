package at.hl7.testing.runner.workbench;

import at.hl7.testing.runner.testsupport.SampleData;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import at.hl7.testing.runner.workbench.workspace.Section;
import at.hl7.testing.runner.workbench.workspace.Suite;
import at.hl7.testing.runner.workbench.workspace.WorkbenchStore;
import at.hl7.testing.runner.workbench.workspace.Workspace;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The two workspace files of the demo (ADR-0040): the repository's own, {@code .workbench/workbench.yml}, for a run on the host
 * ({@code localhost}), and the seed of the demo image, {@code workbench-demo/workspace/.workbench/workbench.yml}, for the compose network
 * ({@code hapi}, {@code hapi-r5}). They differ in the addresses of the servers and in nothing else. Both are read by the workbench's own
 * reader, so a field that a record learns later is compared too.
 */
class DemoWorkspaceSeedTest {

    private static final Path REPOSITORY = SampleData.root().getParent();

    private final WorkbenchStore host = store(REPOSITORY);
    private final WorkbenchStore container = store(REPOSITORY.resolve("workbench-demo/workspace"));

    @Test
    void theDemoSeedIsTheRepositoryWorkspaceApartFromTheServerAddresses() {
        assertThat(host.list(Section.SERVERS)).as("the servers of the repository's workspace").isNotEmpty();
        assertThat(host.list(Section.IGS)).as("the IGs of the repository's workspace").isNotEmpty();
        assertThat(host.list(Section.SUITES)).as("the suites of the repository's workspace").isNotEmpty();

        assertThat(withoutAddress(container.list(Section.SERVERS)))
                .as("servers, apart from baseUrl").containsExactlyElementsOf(withoutAddress(host.list(Section.SERVERS)));
        assertThat(container.list(Section.IGS)).as("IGs").containsExactlyElementsOf(host.list(Section.IGS));
        assertThat(container.list(Section.SUITES)).as("suites").containsExactlyElementsOf(host.list(Section.SUITES));
        assertThat(container.list(Section.VALIDATORS)).as("validators").containsExactlyElementsOf(host.list(Section.VALIDATORS));
        assertThat(container.list(Section.FIXTURES)).as("fixture marks").containsExactlyElementsOf(host.list(Section.FIXTURES));
    }

    @Test
    void theAddressesAreThoseOfTheirPlace() {
        assertThat(host.list(Section.SERVERS)).as("on the host the servers of the lab are on localhost")
                .extracting(server -> URI.create(server.baseUrl()).getHost()).containsOnly("localhost");
        assertThat(container.list(Section.SERVERS)).as("in the container the servers are the services of workbench-demo/docker-compose.yml")
                .extracting(ServerProfile::baseUrl)
                .containsExactly("http://hapi:8080/fhir", "http://hapi-r5:8080/fhir");
    }

    @Test
    void everySuiteOfTheSeedIsInTheDemoImage() throws IOException {
        String dockerfile = Files.readString(REPOSITORY.resolve("workbench-demo/Dockerfile"));

        List<Suite> suites = container.list(Section.SUITES);
        assertThat(suites).isNotEmpty();
        for (Suite suite : suites) {
            assertThat(REPOSITORY.resolve(suite.path())).as("the folder of suite " + suite.name()).isDirectory();
            assertThat(dockerfile).as("workbench-demo/Dockerfile copies the folder of suite " + suite.name())
                    .contains("COPY " + suite.path() + "/ /opt/demo/workspace/" + suite.path() + "/");
        }
    }

    /** The demo image holds the packages; for {@code #current} the CI server is asked at every use, and {@code #dev} is on one machine only. */
    @Test
    void thePackagesOfTheSeedHaveAFixedVersionSoThatTheDemoNeedsNoNetwork() {
        assertThat(container.list(Section.IGS)).map(ig -> ig.source().packageId()).filteredOn(Objects::nonNull)
                .as("the packages the seed names").isNotEmpty()
                .allMatch(id -> id.matches("[a-z0-9.-]+#\\d+\\.\\d+\\.\\d+(-[A-Za-z0-9.-]+)?"), "a package and its full version");
    }

    private static WorkbenchStore store(Path workspaceFolder) {
        return new WorkbenchStore(new Workspace(workspaceFolder));
    }

    private static List<ServerProfile> withoutAddress(List<ServerProfile> servers) {
        return servers.stream().map(server -> new ServerProfile(server.id(), server.name(), "http://address.invalid/fhir",
                server.headers(), server.oauth2(), server.fhirVersion(), server.note(), server.lastCheck())).toList();
    }
}

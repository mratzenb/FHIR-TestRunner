package at.hl7.testing.runner.workbench;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.http.HttpTransport;
import at.hl7.testing.runner.core.http.JdkHttpTransport;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.explore.Explorer;
import at.hl7.testing.runner.workbench.ig.IgEntries;
import at.hl7.testing.runner.workbench.server.ServerConnection;
import at.hl7.testing.runner.workbench.server.ServerProfiles;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.workspace.WorkbenchStore;
import at.hl7.testing.runner.workbench.workspace.Workspace;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Function;

/**
 * The services of the workbench, wired (ADR-0029): servers, IG entries, suites and the explorer, on one workspace. No
 * Spring and no HTTP server: a front end calls these, and so could a CLI or an IDE plugin. The services have no static
 * state ({@code ADR-0004}); this object owns what has to be closed – the HTTP client and the evaluation pool.
 */
public final class Workbench implements AutoCloseable {

    private static final DateTimeFormatter SESSION = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final Workspace workspace;
    private final FhirVersionRegistry versions;
    private final ServerProfiles servers;
    private final IgEntries igs;
    private final Suites suites;
    private final Explorer explorer;
    private final List<String> redactHeaders;
    private final AutoCloseable transport;

    private Workbench(Workspace workspace, FhirVersionRegistry versions, ServerProfiles servers, IgEntries igs,
                      Suites suites, Explorer explorer, List<String> redactHeaders, AutoCloseable transport) {
        this.workspace = workspace;
        this.versions = versions;
        this.servers = servers;
        this.igs = igs;
        this.suites = suites;
        this.explorer = explorer;
        this.redactHeaders = redactHeaders;
        this.transport = transport;
    }

    /** A workbench that sends with the JDK's HTTP client and finds the FHIR versions with {@code ServiceLoader}. */
    @Nonnull
    public static Workbench create(@Nonnull WorkbenchConfig config) {
        // requests of the explorer are shown as they are answered: a redirect is the user's step (ADR-0031)
        JdkHttpTransport transport = new JdkHttpTransport(new HttpConfig(config.http().connectTimeout(),
                config.http().requestTimeout(), false));
        return create(config, transport, FhirVersionRegistry.fromServiceLoader(), Clock.systemDefaultZone(),
                System::getenv, transport);
    }

    /**
     * A workbench with the parts given, for tests and for an application that has its own.
     *
     * @param transport   sends the requests of the explorer; it must not follow redirects
     * @param environment gives the value of an environment variable that a server profile refers to
     * @param closeable   closed with the workbench, e.g. the transport; may be {@code null}
     */
    @Nonnull
    public static Workbench create(@Nonnull WorkbenchConfig config, @Nonnull HttpTransport transport,
                                   @Nonnull FhirVersionRegistry versions, @Nonnull Clock clock,
                                   @Nonnull Function<String, String> environment, @Nullable AutoCloseable closeable) {
        Workspace workspace = new Workspace(config.workspace());
        WorkbenchStore store = new WorkbenchStore(workspace);
        String session = "session_" + SESSION.format(LocalDateTime.now(clock.withZone(ZoneId.systemDefault())));
        Path sessionFolder = workspace.folder().resolve("explore").resolve(session);
        ServerConnection connection = new ServerConnection(transport, sessionFolder, config.redactHeaders(),
                environment, clock);
        IgEntries igs = new IgEntries(workspace, store, config.packages(), config.http());
        Suites suites = new Suites(workspace, store, igs);
        ServerProfiles servers = new ServerProfiles(store, connection, suites, igs, clock);
        Explorer explorer = new Explorer(connection, servers, versions, config.evaluation());
        return new Workbench(workspace, versions, servers, igs, suites, explorer, config.redactHeaders(), closeable);
    }

    @Nonnull
    public Workspace workspace() {
        return workspace;
    }

    /** The FHIR versions there is a module for, oldest first. */
    @Nonnull
    public List<FhirVersion> fhirVersions() {
        return versions.versions().stream().sorted().toList();
    }

    /** The headers whose values are masked and that a server profile may only set by a reference. */
    @Nonnull
    public List<String> redactHeaders() {
        return redactHeaders;
    }

    @Nonnull
    public ServerProfiles servers() {
        return servers;
    }

    @Nonnull
    public IgEntries igs() {
        return igs;
    }

    @Nonnull
    public Suites suites() {
        return suites;
    }

    @Nonnull
    public Explorer explorer() {
        return explorer;
    }

    @Override
    public void close() {
        explorer.close();
        if (transport != null) {
            try {
                transport.close();
            } catch (Exception e) {
                throw new IllegalStateException("Closing the workbench failed", e);
            }
        }
    }
}

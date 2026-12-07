package at.hl7.testing.runner.lab;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.content.PathEvaluator;
import at.hl7.testing.runner.core.http.CommunicationLog;
import at.hl7.testing.runner.core.http.FhirRequest;
import at.hl7.testing.runner.core.http.FhirResponse;
import at.hl7.testing.runner.core.http.HttpHeaders;
import at.hl7.testing.runner.core.http.JdkHttpTransport;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.HttpMethod;
import at.hl7.testing.runner.core.spi.FhirPathEvaluator;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Looks at the server directly: sends a request, and shows what a FHIRPath expression, a JSONPath or an XPath makes of
 * the response. For finding out <em>what an expression gives</em> before it goes into an assertion; the evaluators are
 * the runner's own ({@code FhirPathEvaluator} of the module of the FHIR version, {@code PathEvaluator}), so the answer is
 * what an assertion would compare.
 *
 * <pre>{@code
 * try (Probe probe = Probe.connect(FhirVersion.R5)) {                           // or Probe.connect() for R4
 *     Probe.Reply patient = probe.create("Patient/HL7ATCorePatientExample01");   // POST an Example Instance
 *     patient.fhirPath("Patient.name.given");                                      // prints and returns [Max]
 *     probe.get("Patient?_summary=count").path("$.total");
 * }
 * }</pre>
 *
 * <p>Every exchange is in {@code target/lab-results/<r4|r5>/probe/exchanges/PROBE-nnnn_<METHOD>_<path>/}, written by the
 * runner's communication log ({@link Reply#folder()}). Resources made with {@link #create} are deleted on
 * {@link #close()}.
 */
public final class Probe implements AutoCloseable {

    private static final String JSON = "application/fhir+json";
    private static final String XML = "application/fhir+xml";
    private static final Pattern RESOURCE_IN_LOCATION = Pattern.compile("/([A-Za-z]+/[A-Za-z0-9.-]+)(/_history/.*)?$");
    private static final Set<FhirVersion> CLEARED = EnumSet.noneOf(FhirVersion.class);

    private final LabServer server;
    private final JdkHttpTransport transport = new JdkHttpTransport(HttpConfig.defaults());
    private final FhirPathEvaluator fhirPath;
    private final Path runFolder;
    private final CommunicationLog communication;
    private final List<String> created = new ArrayList<>();
    private int requests;

    private Probe(LabServer server) {
        this.server = server;
        this.fhirPath = FhirVersionRegistry.fromServiceLoader().get(server.version()).orElseThrow().fhirPath();
        this.runFolder = Lab.results(server.version()).resolve("probe");
        clearOldExchanges(server.version(), runFolder);
        this.communication = CommunicationLog.toFolder(runFolder, "exchanges", server.baseUrl().toString());
        System.out.println("[lab] probe on " + server.version() + ": " + server.baseUrl());
    }

    /** The exchanges of an earlier JVM run would sit between the new ones with the same numbers. */
    private static synchronized void clearOldExchanges(FhirVersion version, Path old) {
        if (!CLEARED.add(version)) {
            return;
        }
        if (Files.isDirectory(old)) {
            try (Stream<Path> files = Files.walk(old)) {
                files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
            } catch (IOException e) {
                System.out.println("[lab] could not clear " + old + ": " + e.getMessage());
            }
        }
    }

    /** A probe on the R4 lab server; skips the calling test if there is no server ({@link LabServer#connect()}). */
    public static Probe connect() {
        return connect(FhirVersion.R4);
    }

    /** A probe on the lab server of a version; skips the calling test if there is none ({@link LabServer#connect(FhirVersion)}). */
    public static Probe connect(FhirVersion version) {
        return new Probe(LabServer.connect(version));
    }

    public FhirVersion version() {
        return server.version();
    }

    /** The lab server this probe talks to. */
    LabServer server() {
        return server;
    }

    /** The canonical URL of an AT Core profile of this version, e.g. {@code atCoreProfile("at-core-patient")}. */
    public String atCoreProfile(String id) {
        return server.atCoreProfile(id);
    }

    /** {@code GET [base]/<path>} asking for JSON. */
    public Reply get(String path) {
        return send(HttpMethod.GET, path, JSON, null);
    }

    /** {@code GET [base]/<path>} asking for XML ({@code Accept: application/fhir+xml}). */
    public Reply getXml(String path) {
        return send(HttpMethod.GET, path, XML, null);
    }

    /** {@code POST [base]/<path>} with a JSON body. */
    public Reply post(String path, String json) {
        return send(HttpMethod.POST, path, JSON, json);
    }

    /**
     * Creates an Example Instance of AT Core ({@code testdata/r4/Example_Instances/<Type>-<id>.json}, or the R5 folder) on
     * the server; the server gives it its own id. Deleted again by {@link #close()}.
     *
     * @param example {@code <Type>/<id>}, e.g. {@code Patient/HL7ATCorePatientExample01}
     */
    public Reply create(String example) {
        Reply reply = post(example.substring(0, example.indexOf('/')), example(example));
        reply.header("Location").map(RESOURCE_IN_LOCATION::matcher).filter(Matcher::find)
                .ifPresent(m -> created.add(m.group(1)));
        return reply;
    }

    /** The JSON of an Example Instance of AT Core of this version, e.g. {@code example("Patient/HL7ATCorePatientExample01")}. */
    public String example(String example) {
        Path file = server.exampleInstances().resolve(example.replace('/', '-') + ".json");
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    private Reply send(HttpMethod method, String path, String accept, String body) {
        URI uri = server.url(path.replace("|", "%7C").replace(" ", "%20"));
        Map<String, List<String>> headers = body == null
                ? Map.of("Accept", List.of(accept))
                : Map.of("Accept", List.of(accept), "Content-Type", List.of(JSON));
        FhirRequest request = new FhirRequest(method, uri, HttpHeaders.of(headers),
                body == null ? null : Body.of(body, JSON));
        String id = "PROBE-%04d".formatted(++requests);
        try {
            FhirResponse response = transport.send(request);
            String folder = communication.record(id, request, response);
            return new Reply(response, folder == null ? null : runFolder.resolve(folder));
        } catch (IOException e) {
            communication.recordFailure(id, request, e);
            throw new UncheckedIOException(method + " " + uri + " got no response", e);
        }
    }

    /** Deletes what {@link #create} made. */
    @Override
    public void close() {
        for (String resource : created) {
            send(HttpMethod.DELETE, resource, JSON, null);
        }
        created.clear();
        transport.close();
    }

    /** The answer of the server. */
    public final class Reply {
        private final FhirResponse response;
        private final Path folder;

        private Reply(FhirResponse response, Path folder) {
            this.response = response;
            this.folder = folder;
        }

        public int status() {
            return response.status();
        }

        /** The first value of a response header. */
        public Optional<String> header(String name) {
            return response.headers().first(name);
        }

        public String body() {
            return response.bodyText();
        }

        /** The folder with {@code request.http} and {@code response.http} of this exchange. */
        public Path folder() {
            return folder;
        }

        /**
         * Evaluates a FHIRPath expression on the body, as an assertion's {@code expression} does.
         *
         * @return the values: text, {@link Boolean}, {@link java.math.BigDecimal}, a date as written, or a complex
         *         element as JSON; printed to the console
         */
        public List<Object> fhirPath(String expression) {
            List<Object> values = Probe.this.fhirPath.evaluate(response.body(), expression);
            System.out.println("FHIRPath " + expression + "  ->  " + values);
            return values;
        }

        /**
         * Like {@link #fhirPath} for an expression that may be wrong: an invalid expression, or one the engine cannot
         * evaluate, is printed instead of thrown, so that the next line of a playground still runs.
         */
        public List<Object> tryFhirPath(String expression) {
            try {
                return fhirPath(expression);
            } catch (IllegalArgumentException e) {
                System.out.println("FHIRPath " + expression + "  ->  ERROR " + e.getMessage());
                return List.of();
            }
        }

        /**
         * Evaluates a JSONPath (JSON body) or an XPath without namespace prefixes (XML body), as an assertion's
         * {@code path} does.
         *
         * @return the values as text; printed to the console
         */
        public List<String> path(String path) {
            List<String> values = PathEvaluator.evaluate(response.body(), path);
            System.out.println("path " + path + "  ->  " + values);
            return values;
        }

        /** Like {@link #path}, printing an invalid path instead of throwing. */
        public List<String> tryPath(String path) {
            try {
                return path(path);
            } catch (IllegalArgumentException e) {
                System.out.println("path " + path + "  ->  ERROR " + e.getMessage());
                return List.of();
            }
        }

        /** Prints status, headers and body to the console. */
        public Reply show() {
            System.out.println(response.status() + " " + response.reason());
            response.headers().asMap().forEach((name, values) -> values.forEach(v -> System.out.println(name + ": " + v)));
            System.out.println();
            System.out.println(response.bodyText());
            return this;
        }
    }
}

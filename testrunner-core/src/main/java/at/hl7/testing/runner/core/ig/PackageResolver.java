package at.hl7.testing.runner.core.ig;

import at.hl7.testing.runner.core.config.HttpConfig;
import at.hl7.testing.runner.core.config.PackagesConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.Nonnull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

/**
 * Finds FHIR packages the way a run does, and says where each came from: the one implementation of resolving a package
 * id, used by the run ({@link at.hl7.testing.runner.core.source.PackageSuites}, the suites read from packages) and by
 * whoever has to show what a run would load ({@link ImplementationGuides}).
 *
 * <p>A package is looked up in the FHIR package cache ({@link PackagesConfig#cacheDir()}, {@code <id>#<version>/
 * package/}), where the HL7 validator, the IG Publisher and SUSHI keep theirs; a locally built IG is there as
 * {@code #dev}. The version decides where a missing package comes from:
 * <ul>
 *   <li>{@code 2.1.0}: the registry ({@code <registry>/<name>/<version>}, a {@code .tgz}), verified against the SHA-1
 *       the registry lists for it ({@code <registry>/<name>}, {@code versions.<version>.dist.shasum});</li>
 *   <li>{@code 2.1.x}: the highest patch release of 2.1 in the cache, else the highest one the registry lists;</li>
 *   <li>{@code current} and {@code current$<branch>}: the latest CI build on {@link PackagesConfig#ciBuild()}, found
 *       as the HL7 validator finds it (the most recent build of the package in {@code ig/qas.json}). A cached build is
 *       used while its {@code date} matches the build's {@code package.manifest.json}; if the CI server cannot be
 *       reached, the cached one is used. CI builds have no checksum;</li>
 *   <li>{@code dev}: only the cache – it is built locally and never published.</li>
 * </ul>
 * A download is unpacked into a folder of its own and then moved into place, so other runs and the validator, which
 * share the cache, never see a half-unpacked package; if one of them puts the package there first, theirs is used.
 *
 * <p>One instance resolves the packages of one run or one inspection, on one thread. Downloads share one HTTP client,
 * created on the first download and closed by {@link #close()}; it follows redirects (registries redirect to their CDN)
 * and uses the connect and request timeout of {@link HttpConfig}, and like the FHIR server's client the JVM's proxy
 * and TLS settings.
 */
public final class PackageResolver implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(PackageResolver.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    /** {@code Fri, 09 Oct, 2026 06:27:26 +0000}, the {@code date} of {@code qas.json}. */
    private static final DateTimeFormatter QA_DATE = DateTimeFormatter.ofPattern("EEE, dd MMM, yyyy HH:mm:ss Z",
            Locale.US);

    private final PackagesConfig config;
    private final PackageDownloader downloader;
    /** The packages resolved so far, by {@code name#version} as written; each is resolved once. */
    private final Map<String, ResolvedPackage> resolved = new HashMap<>();
    /** The registry's entry of each package name ({@code <registry>/<name>}), read once. */
    private final Map<String, JsonNode> registryEntries = new HashMap<>();
    /** The repositories that build each package, newest build first, from {@code qas.json}; read when needed first. */
    private Map<String, List<String>> ciBuilds;

    /** Downloads something from a URL: a package archive ({@code .tgz}) or a JSON document. */
    @FunctionalInterface
    public interface PackageDownloader extends AutoCloseable {

        /**
         * @return the content; the caller closes it
         * @throws IOException if the URL does not answer with the content, e.g. {@code HTTP 404}
         */
        @Nonnull
        InputStream download(@Nonnull URI url) throws IOException;

        /** Releases what the downloads held, e.g. an HTTP client. */
        @Override
        default void close() {
        }
    }

    /** Downloads with a JDK {@link HttpClient} built from {@code http}. */
    public PackageResolver(@Nonnull PackagesConfig config, @Nonnull HttpConfig http) {
        this(config, new JdkDownloader(http));
    }

    /** @param downloader closed by {@link #close()} */
    public PackageResolver(@Nonnull PackagesConfig config, @Nonnull PackageDownloader downloader) {
        this.config = config;
        this.downloader = downloader;
    }

    /** Whether {@code id} is a package and a version, {@code name#version}, that can be resolved. */
    public static boolean isPackageId(@Nonnull String id) {
        return PackageRef.parse(id).isPresent();
    }

    /**
     * Resolves a package, downloading it first if it is not in the cache.
     *
     * @param id {@code name#version}: an exact version, {@code 2.1.x}, {@code current}, {@code current$<branch>} or
     *           {@code dev}
     * @throws PackageException if the id is no package id with version, or the package cannot be found, downloaded,
     *                          verified or read
     */
    @Nonnull
    public ResolvedPackage resolve(@Nonnull String id) {
        PackageRef ref = PackageRef.parse(id).orElseThrow(() -> new PackageException("'" + id + "' is no package id with"
                + " version, e.g. example.ig#2.1.0, #2.1.x, #current or #dev"));
        return resolve(ref);
    }

    /**
     * Every package {@code pkg} depends on, directly or not, in breadth-first order, each once, resolved. A dependency
     * the runner cannot read as a package and version (an npm alias, a version range) is left to the validator, as
     * written. A {@code dev} dependency that is not in the cache is taken from the CI build, as the validator does.
     *
     * @param failFast whether a dependency that cannot be resolved ends the resolution with a {@link PackageException}
     *                 that names the package needing it, as a run does; otherwise it is listed as
     *                 {@link PackageDependency.Status#UNRESOLVABLE} with the reason, and what it needs is not followed
     */
    @Nonnull
    public List<PackageDependency> dependencies(@Nonnull ResolvedPackage pkg, boolean failFast) {
        List<PackageDependency> closure = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>(List.of(pkg.id()));
        Deque<ResolvedPackage> open = new ArrayDeque<>(List.of(pkg));
        while (!open.isEmpty()) {
            ResolvedPackage next = open.poll();
            for (Map.Entry<String, String> listed : next.dependencies().entrySet()) {
                String name = listed.getKey();
                String version = listed.getValue();
                Optional<PackageRef> parsed = PackageRef.of(name, version);
                if (parsed.isEmpty()) {
                    log.warn("Package {} depends on {}#{}, which the runner cannot resolve; it is passed to the"
                            + " validator as written", next.id(), name, version);
                    closure.add(new PackageDependency(name, version, next.id(),
                            PackageDependency.Status.LEFT_TO_VALIDATOR, null, null));
                    continue;
                }
                PackageRef dependency = parsed.get();
                if (dependency.isDev() && cached(dependency).isEmpty()) {
                    log.info("Package {} depends on {}, which is not in the cache; using the CI build, as the HL7"
                            + " validator does", next.id(), dependency);
                    dependency = dependency.withVersion("current");
                }
                ResolvedPackage found;
                try {
                    found = resolve(dependency);
                } catch (PackageException e) {
                    String problem = e.getMessage() + " (a dependency of " + next.id() + ")";
                    if (failFast) {
                        throw new PackageException(problem, e);
                    }
                    closure.add(new PackageDependency(name, version, next.id(),
                            PackageDependency.Status.UNRESOLVABLE, null, problem));
                    continue;
                }
                if (visited.add(found.id())) {
                    closure.add(new PackageDependency(name, version, next.id(), PackageDependency.Status.RESOLVED,
                            found, null));
                    open.add(found);
                }
            }
        }
        return List.copyOf(closure);
    }

    /** Closes the downloader, e.g. its HTTP client. */
    @Override
    public void close() {
        downloader.close();
    }

    /** The package in the cache, downloaded first if needed. */
    private ResolvedPackage resolve(PackageRef ref) {
        ResolvedPackage known = resolved.get(ref.id());
        if (known != null) {
            return known;
        }
        ResolvedPackage result;
        if (ref.isDev()) {
            result = cached(ref).orElseThrow(() -> new PackageException("Package " + ref + " is not in the package cache "
                    + config.cacheDir() + "; a #dev package is built locally (IG Publisher) and never published"));
        } else if (ref.isCurrent()) {
            result = currentBuild(ref);
        } else if (ref.isWildcard()) {
            result = highestPatch(ref);
        } else {
            result = cached(ref).orElseGet(() -> fromRegistry(ref));
        }
        resolved.put(ref.id(), result);
        return result;
    }

    /** The package if it is in the cache, with a readable {@code package.json}; its origin is the cache. */
    private Optional<ResolvedPackage> cached(PackageRef ref) {
        Path dir = config.cacheDir().resolve(ref.id()).resolve("package");
        Path manifest = dir.resolve("package.json");
        if (!Files.isRegularFile(manifest)) {
            return Optional.empty();
        }
        try {
            return Optional.of(read(ref, dir, JSON.readTree(manifest.toFile()), Origin.CACHE, ChecksumState.NOT_CHECKED));
        } catch (IOException e) {
            throw new PackageException("Cannot read " + manifest + ": " + e.getMessage(), e);
        }
    }

    private static ResolvedPackage read(PackageRef ref, Path dir, JsonNode manifest, Origin origin,
                                        ChecksumState checksum) {
        List<String> fhirVersions = new ArrayList<>();
        manifest.path("fhirVersions").forEach(v -> fhirVersions.add(v.asText()));
        Map<String, String> dependencies = new LinkedHashMap<>();
        manifest.path("dependencies").properties().forEach(d -> dependencies.put(d.getKey(), d.getValue().asText()));
        dependencies.keySet().removeIf(name -> PackageRef.of(name, "0").map(PackageRef::isCore).orElse(false));
        return new ResolvedPackage(ref.name(), ref.version(), ref.version(), dir, origin, checksum, fhirVersions,
                dependencies, manifest.path("directories").path("example").asText("example"),
                manifest.path("date").asText(""), manifest.path("canonical").asText(""),
                manifest.path("title").asText(""));
    }

    /** {@code 2.1.x}: the highest patch release in the cache, else the highest one the registry lists. */
    private ResolvedPackage highestPatch(PackageRef ref) {
        Optional<String> inCache;
        try (Stream<Path> folders = Files.isDirectory(config.cacheDir()) ? Files.list(config.cacheDir()) : Stream.empty()) {
            inCache = folders.map(p -> p.getFileName().toString())
                    .filter(name -> name.startsWith(ref.name() + "#"))
                    .map(name -> name.substring(ref.name().length() + 1))
                    .filter(ref::matches)
                    .filter(v -> Files.isRegularFile(config.cacheDir().resolve(ref.name() + "#" + v)
                            .resolve("package/package.json")))
                    .max(Comparator.comparingLong(PackageRef::patch));
        } catch (IOException e) {
            throw new PackageException("Cannot list the package cache " + config.cacheDir() + ": " + e.getMessage(), e);
        }
        if (inCache.isPresent()) {
            log.info("Package {} is {} in the cache", ref, inCache.get());
            return resolve(ref.withVersion(inCache.get())).asRequested(ref.version());
        }
        List<String> versions = new ArrayList<>();
        registryEntry(ref).path("versions").fieldNames().forEachRemaining(versions::add);
        String highest = versions.stream().filter(ref::matches).max(Comparator.comparingLong(PackageRef::patch))
                .orElseThrow(() -> new PackageException("Package " + ref + ": no version in the registry "
                        + config.registry() + " matches, it has " + describe(versions)));
        log.info("Package {} is {} in the registry", ref, highest);
        return resolve(ref.withVersion(highest)).asRequested(ref.version());
    }

    /** An exact version from the registry, verified against the checksum the registry lists for it. */
    private ResolvedPackage fromRegistry(PackageRef ref) {
        JsonNode versions = registryEntry(ref).path("versions");
        JsonNode version = versions.path(ref.version());
        if (version.isMissingNode()) {
            List<String> known = new ArrayList<>();
            versions.fieldNames().forEachRemaining(known::add);
            throw new PackageException("Package " + ref + " is not in the registry " + config.registry() + ", which has "
                    + describe(known));
        }
        String shasum = version.path("dist").path("shasum").asText("");
        if (shasum.isBlank()) {
            log.warn("The registry lists no checksum (dist.shasum) for package {}; its download is not verified", ref);
        }
        URI url = URI.create(base(config.registry()) + "/" + ref.name() + "/" + ref.version());
        install(ref, url, shasum.isBlank() ? null : shasum, false);
        return cached(ref).orElseThrow().from(Origin.REGISTRY, shasum.isBlank() ? ChecksumState.ABSENT
                : ChecksumState.VERIFIED);
    }

    /** {@code <registry>/<name>}: the versions of a package and their checksums, npm style. */
    private JsonNode registryEntry(PackageRef ref) {
        JsonNode entry = registryEntries.get(ref.name());
        if (entry == null) {
            URI url = URI.create(base(config.registry()) + "/" + ref.name());
            log.info("Package {} is not in the cache {}, asking the registry {}", ref, config.cacheDir(), url);
            try {
                entry = json(url);
            } catch (IOException e) {
                throw new PackageException("Package " + ref + ": the registry " + url + " cannot be read: "
                        + e.getMessage(), e);
            }
            registryEntries.put(ref.name(), entry);
        }
        return entry;
    }

    /**
     * {@code current} or {@code current$<branch>}: the CI build in the cache while it is the latest, else downloaded
     * anew. Without the CI server a cached build is used.
     */
    private ResolvedPackage currentBuild(PackageRef ref) {
        Optional<ResolvedPackage> cached = cached(ref);
        String folder;
        String date;
        try {
            String repository = ciBuild(ref);
            List<String> folders = ref.branch().map(b -> List.of(repository + "/branches/" + b))
                    .orElse(List.of(repository, repository + "/branches/main"));
            IOException failed = null;
            folder = null;
            date = null;
            for (String candidate : folders) {
                try {
                    date = json(URI.create(candidate + "/package.manifest.json")).path("date").asText("");
                    folder = candidate;
                    break;
                } catch (IOException e) {
                    failed = e;
                }
            }
            if (folder == null) {
                throw new PackageException("Package " + ref + ": no CI build at " + String.join(" or ", folders)
                        + " (" + failed.getMessage() + ")", failed);
            }
        } catch (PackageException e) {
            if (cached.isPresent()) {
                log.warn("Cannot check whether package {} in the cache is the latest CI build, using it: {}", ref,
                        e.getMessage());
                return cached.get().from(Origin.CACHE, ChecksumState.NOT_CHECKED);
            }
            throw e;
        }
        if (cached.isPresent() && !date.isEmpty() && date.equals(cached.get().date())) {
            log.info("Package {} in the cache is the latest CI build ({}, {})", ref, date, folder);
            return cached.get();
        }
        log.info("Package {}: {} the CI build of {} from {}; CI builds have no checksum, the download is not verified",
                ref, cached.isPresent() ? "replacing the cached build with" : "downloading", date, folder);
        install(ref, URI.create(folder + "/package.tgz"), null, true);
        return cached(ref).orElseThrow().from(Origin.CI_BUILD, ChecksumState.ABSENT);
    }

    /**
     * The folder of the package's builds on the CI server, {@code <ci-build>/ig/<org>/<repository>}: the repository of
     * its most recent build in {@code ig/qas.json}, as the HL7 validator chooses it.
     */
    private String ciBuild(PackageRef ref) {
        if (ciBuilds == null) {
            URI url = URI.create(base(config.ciBuild()) + "/ig/qas.json");
            log.info("Reading the list of CI builds {}", url);
            try {
                ciBuilds = repositories(json(url));
            } catch (IOException e) {
                throw new PackageException("Package " + ref + ": the list of CI builds " + url + " cannot be read: "
                        + e.getMessage(), e);
            }
        }
        List<String> repositories = ciBuilds.getOrDefault(ref.name(), List.of());
        if (repositories.isEmpty()) {
            throw new PackageException("Package " + ref + ": the CI server " + config.ciBuild() + " has no build of "
                    + ref.name() + " (ig/qas.json)");
        }
        if (repositories.size() > 1) {
            log.info("Package {} is built by the repositories {}; using the one with the most recent build", ref.name(),
                    repositories);
        }
        return base(config.ciBuild()) + "/ig/" + repositories.getFirst();
    }

    /**
     * By package name, the repositories ({@code <org>/<repository>}) that built it, the one with the most recent build
     * first.
     */
    static Map<String, List<String>> repositories(JsonNode builds) {
        record Build(String packageId, String repository, OffsetDateTime date) {
        }
        List<Build> found = new ArrayList<>();
        for (JsonNode build : builds) {
            String packageId = build.path("package-id").asText("");
            String[] repo = build.path("repo").asText("").split("/");
            if (!packageId.contains(".") || repo.length < 2 || !build.has("url")) {
                continue;
            }
            found.add(new Build(packageId, repo[0] + "/" + repo[1], date(build)));
        }
        found.sort(Comparator.comparing(Build::date).reversed());
        Map<String, List<String>> repositories = new HashMap<>();
        for (Build build : found) {
            List<String> known = repositories.computeIfAbsent(build.packageId(), id -> new ArrayList<>());
            if (!known.contains(build.repository())) {
                known.add(build.repository());
            }
        }
        return repositories;
    }

    private static OffsetDateTime date(JsonNode build) {
        try {
            if (build.hasNonNull("dateISO8601")) {
                return OffsetDateTime.parse(build.get("dateISO8601").asText());
            }
            return OffsetDateTime.parse(build.path("date").asText(""), QA_DATE);
        } catch (DateTimeParseException e) {
            return OffsetDateTime.MIN;
        }
    }

    /**
     * Downloads the archive at {@code url} and unpacks it into {@code <cache>/<name>#<version>/}.
     *
     * @param sha1    the SHA-1 the archive must have (hex), {@code null} to take it unverified
     * @param replace whether a package already in place is replaced (a newer CI build), else it is kept
     */
    private void install(PackageRef ref, URI url, String sha1, boolean replace) {
        Path target = config.cacheDir().resolve(ref.id());
        Path temporary = null;
        log.info("Downloading package {} from {}", ref, url);
        try {
            Files.createDirectories(config.cacheDir());
            temporary = Files.createTempDirectory(config.cacheDir(), ref.id() + ".download-");
            String actual = unpack(url, temporary);
            if (sha1 != null && !sha1.equalsIgnoreCase(actual)) {
                throw new PackageException("Package " + ref + " from " + url + " does not match the checksum of the"
                        + " registry: SHA-1 " + actual + ", expected " + sha1.toLowerCase(Locale.ROOT)
                        + "; it was not put into the cache");
            }
            Path manifest = temporary.resolve("package/package.json");
            if (!Files.isRegularFile(manifest)) {
                throw new PackageException("The archive " + url + " is no FHIR package (no package/package.json)");
            }
            checkName(ref, url, manifest);
            if (sha1 != null) {
                log.info("Package {} matches the checksum of the registry (SHA-1 {})", ref, actual);
            }
            moveIntoPlace(ref, temporary, target, replace);
        } catch (IOException e) {
            throw new PackageException("Package " + ref + " could not be downloaded from " + url + ": "
                    + e.getMessage(), e);
        } finally {
            deleteQuietly(temporary);
        }
    }

    /** Unpacks the archive into {@code folder}; returns the SHA-1 of every byte received, as hex. */
    private String unpack(URI url, Path folder) throws IOException {
        MessageDigest sha1;
        try {
            sha1 = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-1", e);
        }
        try (DigestInputStream received = new DigestInputStream(downloader.download(url), sha1)) {
            Tar.extract(new GZIPInputStream(new BufferedInputStream(received)), folder);
            received.transferTo(OutputStream.nullOutputStream()); // what follows the end of the tar, for the checksum
        }
        return HexFormat.of().formatHex(sha1.digest());
    }

    /**
     * The archive must hold the package asked for: {@code name}, or {@code name.r4} for a package {@code name} of
     * FHIR R4, as the HL7 validator accepts it. The cache keeps a package under the version it was asked for; as the
     * validator does, {@code package.json} then says so and keeps the version of the build as
     * {@code original-version} – for a CI build {@code current} instead of {@code 2.1.0}.
     */
    private static void checkName(PackageRef ref, URI url, Path manifest) throws IOException {
        ObjectNode content = (ObjectNode) JSON.readTree(manifest.toFile());
        String name = content.path("name").asText("").toLowerCase(Locale.ROOT);
        String wanted = ref.name().toLowerCase(Locale.ROOT);
        if (!wanted.equals(name) && !(wanted.startsWith(name + ".") && wanted.substring(name.length() + 1)
                .matches("r[0-9]+b?"))) {
            throw new PackageException("The archive " + url + " holds the package '" + content.path("name").asText("")
                    + "', not " + ref.name() + "; it was not put into the cache");
        }
        String version = content.path("version").asText("");
        if (!version.equals(ref.version())) {
            content.put("original-version", version);
            content.remove("version");
            content.put("version", ref.version());
            JSON.writerWithDefaultPrettyPrinter().writeValue(manifest.toFile(), content);
        }
    }

    private static void moveIntoPlace(PackageRef ref, Path unpacked, Path target, boolean replace) throws IOException {
        Path previous = null;
        if (replace && Files.exists(target)) {
            previous = target.resolveSibling(target.getFileName() + ".replaced-" + UUID.randomUUID());
            Files.move(target, previous, StandardCopyOption.ATOMIC_MOVE);
        }
        try {
            Files.move(unpacked, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            if (!Files.isRegularFile(target.resolve("package/package.json"))) {
                if (previous != null) {
                    Path restore = previous;
                    previous = null; // kept as it is if it cannot be moved back
                    Files.move(restore, target, StandardCopyOption.ATOMIC_MOVE);
                }
                throw e;
            }
            log.info("Package {} was put into the cache by someone else meanwhile, using that one", ref);
        } finally {
            deleteQuietly(previous);
        }
    }

    private JsonNode json(URI url) throws IOException {
        try (InputStream in = downloader.download(url)) {
            return JSON.readTree(in);
        }
    }

    private static String base(URI url) {
        return url.toString().replaceAll("/+$", "");
    }

    /** The versions for a message: all of them, or the last ten. */
    private static String describe(List<String> versions) {
        if (versions.isEmpty()) {
            return "no version";
        }
        return versions.size() <= 10 ? String.join(", ", versions)
                : "… " + String.join(", ", versions.subList(versions.size() - 10, versions.size()));
    }

    private static void deleteQuietly(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (var paths = Files.walk(path)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        } catch (IOException e) {
            log.debug("Cannot delete {}: {}", path, e.toString());
        }
    }

    /**
     * Downloads with a JDK {@link HttpClient}, created on the first download and shared by all downloads of one
     * resolution. Like the client of the FHIR server ({@code JdkHttpTransport}) it uses the JVM's proxy selector and
     * SSL context and the connect timeout of {@link HttpConfig}; the request timeout limits the wait for the response
     * headers and every later wait for more of the content ({@link StallLimitedStream}). It always follows redirects: registries answer with one to their CDN.
     */
    private static final class JdkDownloader implements PackageDownloader {

        private final HttpConfig http;
        private HttpClient client;

        JdkDownloader(HttpConfig http) {
            this.http = http;
        }

        @Override
        public InputStream download(URI url) throws IOException {
            if (client == null) {
                client = HttpClient.newBuilder().connectTimeout(http.connectTimeout())
                        .followRedirects(HttpClient.Redirect.NORMAL).build();
            }
            HttpRequest request = HttpRequest.newBuilder(url).timeout(http.requestTimeout()).GET().build();
            try {
                HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
                if (response.statusCode() != 200) {
                    response.body().close();
                    throw new IOException("HTTP " + response.statusCode());
                }
                return new StallLimitedStream(response.body(), http.requestTimeout());
            } catch (ConnectException e) {
                // without a message, both for a host that is not known (no network) and for a port nobody listens on
                throw new IOException("no connection to " + url.getHost(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted", e);
            }
        }

        @Override
        public void close() {
            if (client != null) {
                client.close();
            }
        }
    }
}

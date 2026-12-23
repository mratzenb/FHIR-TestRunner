package at.hl7.testing.runner.validation.cli;

import at.hl7.testing.runner.core.config.AttachConfig;
import at.hl7.testing.runner.core.config.ValidationConfig;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.core.spi.ValidationRequest;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import jakarta.annotation.Nonnull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates with a validator server that is already running ({@code testrunner.validation.mode=attach}, ADR-0035):
 * {@code validator_cli.jar server <port> -version … -ig …}, started by a person or a container next to the runner. It
 * speaks the protocol of the managed server ({@code POST /validateResource}) and <b>never starts, stops or restarts
 * it</b>: no jar, no process, nothing to fall back to.
 *
 * <p>A server fixed its FHIR version and its IGs when it started and cannot be asked for them, so the configuration
 * declares them ({@link AttachConfig}) and the validator is used only for what it declares. For a resource of another
 * FHIR version, or of a suite with an IG (or a profiles folder) that the declaration lacks, it throws
 * {@link ValidatorUnavailableException}: <em>not validated</em>, which the runner reports as an {@code error} – never a
 * validation against fewer definitions than the suite has, and never a pass. The declaration is trusted: a profile that
 * the server turns out not to know is answered with an error by the server and is an {@code error} here too.
 */
public final class ValidatorAttachedProfileValidator implements ProfileValidator, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ValidatorAttachedProfileValidator.class);
    private static final String PREFIX = "testrunner.validation.attach";
    private static final Duration REACHABLE_WITHIN = Duration.ofSeconds(2);
    /** {@code name#version} as a package id: what is no path. */
    private static final Pattern PACKAGE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*#[A-Za-z0-9][A-Za-z0-9._$+-]*");

    private final ValidationConfig config;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private volatile boolean closed;

    public ValidatorAttachedProfileValidator(@Nonnull ValidationConfig config) {
        this.config = config;
    }

    @Override
    public boolean isEnabled() {
        return config.enabled();
    }

    @Override
    @Nonnull
    public String description() {
        AttachConfig attach = config.attach();
        return "HL7 validator server that is already running at " + attach.url() + " (FHIR " + attach.fhirVersion()
                + ", IGs " + (attach.igs().isEmpty() ? "-" : attach.igs()) + "); not started or stopped by the runner";
    }

    @Override
    @Nonnull
    public List<String> configurationProblems() {
        return problems(config);
    }

    /**
     * Problems that keep the attached validator from being used: settings that are missing or wrong, a URL on another
     * machine that is not allowed, a server that does not answer; empty if it looks usable.
     */
    @Nonnull
    public static List<String> problems(@Nonnull ValidationConfig config) {
        AttachConfig attach = config.attach();
        List<String> problems = new ArrayList<>(attach.problems(PREFIX));
        if (problems.isEmpty()) {
            reachable(attach.url()).ifPresent(why -> problems.add(PREFIX + ".url " + attach.url()
                    + ": no validator server answers there (" + why + "); it is not started by the runner, start it"
                    + " with validator_cli.jar server <port>"));
        }
        return problems;
    }

    @Override
    @Nonnull
    public ValidationResult validate(@Nonnull ValidationRequest request) {
        if (closed) {
            throw new ValidatorUnavailableException("The validator has been closed");
        }
        AttachConfig attach = config.attach();
        List<String> problems = attach.problems(PREFIX);
        if (!problems.isEmpty()) {
            throw new ValidatorUnavailableException(String.join("; ", problems));
        }
        FhirVersion declared = attach.version().orElseThrow();
        if (request.fhirVersion() != declared) {
            throw new ValidatorUnavailableException("Not validated: the validator at " + attach.url() + " is for FHIR "
                    + declared + " (" + PREFIX + ".fhir-version), there is no validator for FHIR "
                    + request.fhirVersion());
        }
        List<String> missing = missingIgs(request, attach);
        if (!missing.isEmpty()) {
            throw new ValidatorUnavailableException("Not validated: the validator at " + attach.url() + " does not"
                    + " declare " + (missing.size() == 1 ? "the IG " : "the IGs ") + String.join(", ", missing)
                    + " that the suite needs (" + PREFIX + ".igs declares "
                    + (attach.igs().isEmpty() ? "none" : attach.igs()) + "). Start the validator with it and declare it,"
                    + " rather than validating against fewer definitions than the suite has");
        }
        long started = System.nanoTime();
        HttpResponse<String> response;
        try {
            response = http.send(ValidatorHttp.request(attach.url(), request, config.timeout()),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new ValidatorUnavailableException("The validator at " + attach.url() + " did not answer within "
                    + config.timeout() + " (testrunner.validation.timeout); it is not stopped, it is not the runner's");
        } catch (ConnectException e) {
            throw new ValidatorUnavailableException("The validator at " + attach.url() + " cannot be reached: "
                    + e.getMessage() + "; it is not started by the runner", e);
        } catch (IOException e) {
            throw new ValidatorUnavailableException("The request to the validator at " + attach.url() + " failed: " + e,
                    e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ValidatorUnavailableException("Interrupted while waiting for the validator at " + attach.url(), e);
        }
        log.debug("Validator at {} answered HTTP {} in {} ms", attach.url(), response.statusCode(),
                Duration.ofNanos(System.nanoTime() - started).toMillis());
        return ValidatorHttp.result(response, "validator at " + attach.url());
    }

    /** Releases the HTTP client; the validator server keeps running. */
    @Override
    public void close() {
        closed = true;
        http.close();
    }

    /**
     * The IGs the request needs that the server does not declare: the suite's profiles folder (as the runner passes it
     * to a validator it starts: only if it is a folder) and its {@code igs}.
     */
    private static List<String> missingIgs(ValidationRequest request, AttachConfig attach) {
        Set<String> declared = new LinkedHashSet<>();
        attach.igs().forEach(ig -> declared.add(normalize(ig)));
        List<String> needed = new ArrayList<>();
        if (request.profilesDir() != null && Files.isDirectory(request.profilesDir())) {
            needed.add(request.profilesDir().toAbsolutePath().normalize().toString());
        }
        needed.addAll(request.igs());
        return needed.stream().filter(ig -> !declared.contains(normalize(ig))).distinct().toList();
    }

    /** A package id as written, a folder or file by its absolute path: how the same IG is written either way. */
    static String normalize(String ig) {
        String trimmed = ig.trim();
        if (PACKAGE_ID.matcher(trimmed).matches()) {
            return trimmed;
        }
        try {
            return Path.of(trimmed).toAbsolutePath().normalize().toString();
        } catch (InvalidPathException e) {
            return trimmed;
        }
    }

    /** Why nothing answers at {@code url}, or empty if a connection is accepted. */
    private static Optional<String> reachable(URI url) {
        int port = url.getPort() >= 0 ? url.getPort() : "https".equalsIgnoreCase(url.getScheme()) ? 443 : 80;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(url.getHost(), port), (int) REACHABLE_WITHIN.toMillis());
            return Optional.empty();
        } catch (IOException e) {
            return Optional.of(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}

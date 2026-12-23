package at.hl7.testing.runner.core.config;

import at.hl7.testing.runner.core.model.FhirVersion;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Settings of the attach mode ({@code testrunner.validation.mode=attach}): a validator server that is already running,
 * which the runner uses and never starts or stops. The server fixed its FHIR version and its IGs when it was started
 * ({@code validator_cli.jar server <port> -version … -ig …}) and cannot be asked for them, so this says what they are:
 * the runner uses the validator only for TestScripts of that version and for suites whose IGs it has, and otherwise
 * reports that nothing was validated – never a validation against fewer definitions than the suite has.
 *
 * @param url         base URL of the validator server, e.g. {@code http://localhost:8082}; only a loopback host unless
 *                    {@code allowRemote}
 * @param fhirVersion the FHIR version the server was started for ({@code -version}), e.g. {@code R4}
 * @param igs         the IGs the server was started with ({@code -ig}), written as in {@code suites[n].igs}: package ids
 *                    with version, folders, files. A suite's profiles folder counts as an IG, by its absolute path.
 * @param allowRemote whether {@code url} may name another host than this machine, default false: the resources that
 *                    are validated – TestScripts, fixtures, server responses – are sent to it
 */
public record AttachConfig(@Nullable URI url, @Nullable String fhirVersion, @Nonnull List<String> igs,
                           @Nonnull Boolean allowRemote) {

    public AttachConfig(@Nullable URI url, @Nullable String fhirVersion, @Nullable List<String> igs,
                        @Nullable Boolean allowRemote) {
        igs = igs == null ? List.of() : List.copyOf(igs);
        allowRemote = allowRemote != null && allowRemote;
        this.url = url;
        this.fhirVersion = fhirVersion == null || fhirVersion.isBlank() ? null : fhirVersion.trim();
        this.igs = igs;
        this.allowRemote = allowRemote;
    }

    @Nonnull
    public static AttachConfig defaults() {
        return new AttachConfig(null, null, null, null);
    }

    /** The version the server was started for; empty if it is not set or not a FHIR version. */
    @Nonnull
    public Optional<FhirVersion> version() {
        if (fhirVersion == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(FhirVersion.parse(fhirVersion));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * What is wrong with these settings, each problem naming its property; empty if they can be used. Whether the
     * server answers is not checked here.
     *
     * @param prefix the property of this record, e.g. {@code testrunner.validation.attach}
     */
    @Nonnull
    public List<String> problems(@Nonnull String prefix) {
        List<String> problems = new ArrayList<>();
        if (url == null) {
            problems.add(prefix + ".url is not set; set it to the base URL of the validator server that is running,"
                    + " e.g. http://localhost:8082");
        } else if (!"http".equalsIgnoreCase(url.getScheme()) && !"https".equalsIgnoreCase(url.getScheme())
                || url.getHost() == null) {
            problems.add(prefix + ".url '" + url + "' is no http(s) URL with a host");
        } else if (!allowRemote && !isLoopback(url.getHost())) {
            problems.add(prefix + ".url '" + url + "' is not on this machine: the resources that are validated would"
                    + " be sent to " + url.getHost() + ". Set " + prefix + ".allow-remote=true if that is meant");
        }
        if (fhirVersion == null) {
            problems.add(prefix + ".fhir-version is not set; set it to the FHIR version the validator was started"
                    + " for (-version), e.g. R4");
        } else {
            try {
                FhirVersion.parse(fhirVersion);
            } catch (IllegalArgumentException e) {
                problems.add(prefix + ".fhir-version: " + e.getMessage());
            }
        }
        for (int i = 0; i < igs.size(); i++) {
            if (igs.get(i).isBlank()) {
                problems.add(prefix + ".igs[" + i + "] is blank");
            }
        }
        return problems;
    }

    private static boolean isLoopback(String host) {
        if (host.equalsIgnoreCase("localhost")) {
            return true;
        }
        String literal = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        // only IP literals are resolved, so a name never costs a DNS lookup
        if (!literal.matches("[0-9.]+") && !literal.contains(":")) {
            return false;
        }
        try {
            return InetAddress.getByName(literal).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}

package at.hl7.testing.runner.workbench.validate;

import at.hl7.testing.runner.core.config.AttachConfig;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import at.hl7.testing.runner.core.spi.ValidationRequest;
import at.hl7.testing.runner.core.spi.ValidationResult;
import at.hl7.testing.runner.core.spi.ValidatorUnavailableException;
import at.hl7.testing.runner.workbench.common.Identifiers;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.ig.UsedIg;
import at.hl7.testing.runner.workbench.suite.SuiteUse;
import at.hl7.testing.runner.workbench.suite.Suites;
import at.hl7.testing.runner.workbench.workspace.Section;
import at.hl7.testing.runner.workbench.workspace.ValidatorProfile;
import at.hl7.testing.runner.workbench.workspace.WorkbenchStore;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Validation in the workbench (ADR-0035): the validators – the managed one of the settings and the attached ones of the
 * workspace –, routing a request to the one that fits, and the four states a person sees. It reimplements nothing: the
 * managed validator and the attached ones are the runner's own adapters behind the {@link ProfileValidator} port, with the
 * request a run builds (the suite's profiles folder and IGs), so the workbench and a run agree on what <em>valid</em>
 * means.
 *
 * <p><b>Never a silent pass.</b> A validator that cannot answer – another FHIR version, an IG it does not declare, not
 * reachable, a jar that is missing – gives <em>not validated</em> with the reason, never <em>valid</em>, and never a
 * validation against fewer definitions than the suite has (the adapters refuse, the router asks the next).
 *
 * <p>Routing, in this order: the attached validators of the workspace for the request's FHIR version, in the order of the
 * list; then the managed validator if the settings configure one. One request at a time per validator (a server handles
 * one at a time). Thread-safe; {@link #close()} stops what the workbench started.
 */
public final class Validators implements AutoCloseable {

    /** The id of the managed validator of the settings. */
    public static final String MANAGED = "managed";

    private final WorkbenchStore store;
    private final Suites suites;
    private final FhirVersionRegistry versions;
    private final ValidatorBackends backends;
    private final Map<String, ReentrantLock> locks = new ConcurrentHashMap<>();

    public Validators(@Nonnull WorkbenchStore store, @Nonnull Suites suites, @Nonnull FhirVersionRegistry versions,
                      @Nonnull ValidatorBackends backends) {
        this.store = store;
        this.suites = suites;
        this.versions = versions;
        this.backends = backends;
    }

    /** The validators in the order they are tried: the attached ones of the workspace, then the managed one if there is one. */
    @Nonnull
    public List<ValidatorView> list() {
        List<ValidatorView> views = new ArrayList<>(store.list(Section.VALIDATORS).stream().map(this::view).toList());
        if (backends.managedConfigured()) {
            views.add(managedView());
        }
        return views;
    }

    /**
     * Adds an attached validator. One without an id gets one made from its name.
     *
     * @throws WorkbenchException {@code validation} for a validator that is not acceptable, {@code conflict} if the id exists
     */
    @Nonnull
    public ValidatorView create(@Nonnull ValidatorProfile profile) {
        return store.update(document -> {
            List<ValidatorProfile> all = document.list(Section.VALIDATORS);
            String id = profile.id() == null || profile.id().isBlank()
                    ? Identifiers.unique(Identifiers.slug(profile.name() == null ? "" : profile.name()),
                    all.stream().map(ValidatorProfile::id).toList()) : profile.id().trim();
            ValidatorProfile normalized = normalize(profile.withId(id));
            if (id.equals(MANAGED) || all.stream().anyMatch(v -> v.id().equals(id))) {
                throw WorkbenchException.conflict("There is a validator '" + id + "' already");
            }
            all.add(normalized);
            document.set(Section.VALIDATORS, all);
            return view(normalized);
        });
    }

    /** Replaces the validator {@code id}; the id cannot change. */
    @Nonnull
    public ValidatorView update(@Nonnull String id, @Nonnull ValidatorProfile profile) {
        if (profile.id() != null && !profile.id().isBlank() && !profile.id().equals(id)) {
            throw WorkbenchException.invalid("The id of a validator cannot change ('" + id + "' to '" + profile.id()
                    + "'): add a new one instead");
        }
        return store.update(document -> {
            List<ValidatorProfile> all = document.list(Section.VALIDATORS);
            int index = indexOf(all, id);
            ValidatorProfile normalized = normalize(profile.withId(id));
            all.set(index, normalized);
            document.set(Section.VALIDATORS, all);
            return view(normalized);
        });
    }

    /** Takes a validator out of the workspace; the validator itself keeps running, it is not the workbench's. */
    public void delete(@Nonnull String id) {
        store.update(document -> {
            List<ValidatorProfile> all = document.list(Section.VALIDATORS);
            all.remove(indexOf(all, id));
            document.set(Section.VALIDATORS, all);
            return null;
        });
    }

    /**
     * Whether the validator proves that it validates: the negative control, for the validator's FHIR version, or for every
     * version that has a module if it is the managed one (which starts a validator for each).
     *
     * @throws WorkbenchException {@code not-found}
     */
    @Nonnull
    public ValidatorCheck check(@Nonnull String id) {
        Candidate candidate = candidate(id);
        List<FhirVersion> checked = candidate.version() != null ? List.of(candidate.version())
                : versions.versions().stream().sorted().toList();
        List<ValidatorCheck.VersionCheck> results = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (FhirVersion version : checked) {
            ValidationView valid = through(candidate, new ValidationRequest(Body.json(VALID_TESTSCRIPT), version, null,
                    null, List.of()), List.of(), null);
            ValidationView invalid = through(candidate, new ValidationRequest(Body.json(INVALID_TESTSCRIPT), version,
                    null, null, List.of()), List.of(), null);
            boolean ready = valid.isValid() && invalid.isInvalid();
            results.add(new ValidatorCheck.VersionCheck(version.name(), valid, invalid, ready));
            if (!valid.isValid()) {
                problems.add("FHIR " + version + ": a valid TestScript was answered with " + valid.state()
                        + (valid.reason() == null ? "" : " (" + valid.reason() + ")") + issues(valid));
            }
            if (!invalid.isInvalid()) {
                problems.add("FHIR " + version + ": a TestScript without the elements the specification requires was"
                        + " answered with " + invalid.state() + (invalid.reason() == null ? "" : " (" + invalid.reason()
                        + ")") + (invalid.isValid() ? " – this validator validates nothing, do not trust it" : ""));
            }
        }
        return new ValidatorCheck(id, !results.isEmpty() && results.stream().allMatch(ValidatorCheck.VersionCheck::ready),
                results, problems);
    }

    /**
     * Validates a resource as a run would: against the base specification or a profile, with the IGs and the profiles folder
     * of the suite. Never throws for a validation that could not be done: that is <em>not validated</em>, with the reason.
     *
     * @throws WorkbenchException {@code not-found} for a suite or validator that does not exist
     */
    @Nonnull
    public ValidationView validate(@Nonnull ValidationInput input) {
        SuiteUse use = input.suite() == null ? null : suites.use(input.suite());
        List<String> igs = use == null ? List.of() : use.igSources();
        String profile = input.profile() == null || input.profile().isBlank() ? null : input.profile().trim();
        if (use != null) {
            Optional<UsedIg> unresolved = use.igs().stream().filter(ig -> !ig.resolved()).findFirst();
            if (unresolved.isPresent()) {
                return ValidationView.notValidated(input.version().name(), profile, igs, "The IG '"
                        + unresolved.get().entryId() + "' of the suite '" + use.folders().name() + "' cannot be resolved ("
                        + String.join("; ", unresolved.get().problems()) + "): nothing is validated against fewer"
                        + " definitions than the suite has");
            }
            String undefined = undefinedProfile(use, profile);
            if (undefined != null) {
                return ValidationView.notValidated(input.version().name(), profile, igs, undefined);
            }
        }
        ValidationRequest request = new ValidationRequest(Body.of(input.text(), null), input.version(), profile,
                use == null ? null : use.folders().profiles(), igs);
        List<Candidate> candidates = input.validatorId() == null || input.validatorId().isBlank()
                ? candidates(input.version()) : List.of(candidate(input.validatorId().trim()));
        if (candidates.isEmpty()) {
            return ValidationView.notValidated(input.version().name(), profile, igs, noValidator(input.version()));
        }
        List<String> reasons = new ArrayList<>();
        for (Candidate candidate : candidates) {
            ValidationView view = through(candidate, request, igs, null);
            if (!view.isNotValidated()) {
                return view;
            }
            reasons.add(candidate.name() + ": " + view.reason());
        }
        return ValidationView.notValidated(input.version().name(), profile, igs, String.join("; ", reasons));
    }

    @Override
    public void close() {
        backends.close();
    }

    /**
     * The validator a run uses (ADR-0028 P3): the runner's {@link ProfileValidator} port, routed as authoring is – the attached
     * validators of the request's FHIR version, then the managed one – so a run and the editor agree on what <em>valid</em> means.
     * A request that no validator can answer is a {@link ValidatorUnavailableException} with every reason, which the engine
     * reports as an error of that assertion: never a pass.
     */
    @Nonnull
    public ProfileValidator forRun() {
        return new RunValidator();
    }

    private final class RunValidator implements ProfileValidator {

        @Override
        public boolean isEnabled() {
            return !store.list(Section.VALIDATORS).isEmpty() || backends.managedConfigured();
        }

        @Override
        public String description() {
            List<String> names = new ArrayList<>(store.list(Section.VALIDATORS).stream()
                    .map(v -> "attached '" + v.id() + "' (FHIR " + v.fhirVersion() + ")").toList());
            if (backends.managedConfigured()) {
                names.add("the managed validator");
            }
            return names.isEmpty() ? "disabled: no validator is attached or configured" : "enabled, routed to "
                    + String.join(", ", names);
        }

        @Override
        public List<String> configurationProblems() {
            return backends.managedConfigured() ? backends.managedProblems() : List.of();
        }

        @Override
        public ValidationResult validate(ValidationRequest request) {
            List<Candidate> candidates = candidates(request.fhirVersion());
            if (candidates.isEmpty()) {
                throw new ValidatorUnavailableException(noValidator(request.fhirVersion()));
            }
            List<String> reasons = new ArrayList<>();
            for (Candidate candidate : candidates) {
                ReentrantLock lock = locks.computeIfAbsent(candidate.id(), k -> new ReentrantLock());
                lock.lock();
                ProfileValidator validator = null;
                try {
                    validator = candidate.profile() == null ? backends.managed() : backends.attached(candidate.profile());
                    return validator.validate(request);
                } catch (ValidatorUnavailableException e) {
                    reasons.add(candidate.name() + ": " + e.getMessage());
                } catch (RuntimeException e) {
                    reasons.add("The validator '" + candidate.name() + "' failed: " + e);
                } finally {
                    lock.unlock();
                    if (validator instanceof AutoCloseable closeable && candidate.profile() != null) {
                        try {
                            closeable.close();
                        } catch (Exception e) {
                            // an attached validator only holds an HTTP client; there is nothing to do about it
                        }
                    }
                }
            }
            throw new ValidatorUnavailableException(String.join("; ", reasons));
        }
    }

    // ---- routing

    private record Candidate(String id, String name, @Nullable FhirVersion version, @Nullable ValidatorProfile profile) {
    }

    private List<Candidate> candidates(FhirVersion version) {
        List<Candidate> candidates = new ArrayList<>();
        for (ValidatorProfile profile : store.list(Section.VALIDATORS)) {
            if (FhirVersion.parse(profile.fhirVersion()) == version) {
                candidates.add(new Candidate(profile.id(), profile.name(), version, profile));
            }
        }
        if (backends.managedConfigured()) {
            candidates.add(new Candidate(MANAGED, "the managed validator", null, null));
        }
        return candidates;
    }

    private Candidate candidate(String id) {
        if (id.equals(MANAGED)) {
            if (!backends.managedConfigured()) {
                throw WorkbenchException.notFound("validator", id);
            }
            return new Candidate(MANAGED, "the managed validator", null, null);
        }
        ValidatorProfile profile = store.list(Section.VALIDATORS).stream().filter(v -> v.id().equals(id)).findFirst()
                .orElseThrow(() -> WorkbenchException.notFound("validator", id));
        return new Candidate(profile.id(), profile.name(), FhirVersion.parse(profile.fhirVersion()), profile);
    }

    /** One validator's answer to a request: a view, never an exception. */
    private ValidationView through(Candidate candidate, ValidationRequest request, List<String> igs,
                                   @Nullable String ignored) {
        if (candidate.version() != null && candidate.version() != request.fhirVersion()) {
            return ValidationView.notValidated(request.fhirVersion().name(), request.profile(), igs, "The validator '"
                    + candidate.name() + "' is for FHIR " + candidate.version() + ", there is no validator for FHIR "
                    + request.fhirVersion());
        }
        ReentrantLock lock = locks.computeIfAbsent(candidate.id(), k -> new ReentrantLock());
        lock.lock();
        ProfileValidator validator = null;
        try {
            validator = candidate.profile() == null ? backends.managed() : backends.attached(candidate.profile());
            ValidationResult result = validator.validate(request);
            List<IssueView> issues = result.issues().stream()
                    .sorted(Comparator.comparing((ValidationResult.Issue i) -> !i.isError())
                            .thenComparing(i -> i.severity().ordinal()))
                    .map(i -> new IssueView(i.severity().name().toLowerCase(Locale.ROOT), i.message(), i.location(),
                            i.line(), i.col())).toList();
            List<String> warnings = candidate.profile() == null ? List.of() : List.of("The validator '"
                    + candidate.name() + "' declares FHIR " + candidate.version() + " and the IGs "
                    + candidate.profile().igs() + "; the declaration is trusted");
            return new ValidationView(result.isValid() ? ValidationView.VALID : ValidationView.INVALID,
                    request.fhirVersion().name(), request.profile(), candidate.id(), igs, issues, null, warnings);
        } catch (ValidatorUnavailableException e) {
            return ValidationView.notValidated(request.fhirVersion().name(), request.profile(), igs, e.getMessage());
        } catch (RuntimeException e) {
            return ValidationView.notValidated(request.fhirVersion().name(), request.profile(), igs,
                    "The validator '" + candidate.name() + "' failed: " + e);
        } finally {
            lock.unlock();
            if (validator instanceof AutoCloseable closeable && candidate.profile() != null) {
                try {
                    closeable.close();
                } catch (Exception e) {
                    // an attached validator only holds an HTTP client; there is nothing to do about it
                }
            }
        }
    }

    /** Why no validator can be tried: what there is and what is missing. */
    private String noValidator(FhirVersion version) {
        List<ValidatorProfile> profiles = store.list(Section.VALIDATORS);
        StringBuilder reason = new StringBuilder("There is no validator for FHIR ").append(version).append(": ");
        reason.append(profiles.isEmpty() ? "none is attached" : "the attached validators are for "
                + profiles.stream().map(ValidatorProfile::fhirVersion).distinct().toList());
        reason.append(", and the managed validator is not configured (").append(String.join("; ",
                backends.managedProblems())).append(")");
        return reason.toString();
    }

    /** The reason a profile is not validated for lack of a definition, {@code null} if it is, or cannot be told. */
    private static String undefinedProfile(SuiteUse use, String profile) {
        if (profile == null || profile.startsWith("http://hl7.org/fhir/") || (use.igs().isEmpty()
                && use.profilesFolder() == null)) {
            return null;
        }
        boolean defined = java.util.stream.Stream.concat(use.igs().stream(), java.util.stream.Stream
                .ofNullable(use.profilesFolder())).anyMatch(ig -> ig.profiles().stream().anyMatch(p -> profile
                .equals(p.url()) || p.url() != null && profile.startsWith(p.url() + "|")));
        return defined ? null : "No IG of the suite '" + use.folders().name() + "' defines the profile " + profile
                + (use.igs().isEmpty() ? " (the suite has no IG, only its profiles folder)" : " (the suite's IGs are "
                + use.igs().stream().map(UsedIg::entryId).toList() + ")") + ": the validator would not know it, so nothing"
                + " is validated";
    }

    private static String issues(ValidationView view) {
        return view.issues().isEmpty() ? "" : ": " + view.issues().stream().filter(i -> i.severity().equals("error")
                || i.severity().equals("fatal")).map(IssueView::message).limit(3).toList();
    }

    // ---- views and rules

    private ValidatorView view(ValidatorProfile profile) {
        List<String> problems = new ArrayList<>();
        try {
            problems.addAll(attach(profile).problems("validator '" + profile.id() + "'"));
        } catch (IllegalArgumentException e) {
            problems.add("The URL is not valid: " + e.getMessage());
        }
        return new ValidatorView(profile.id(), profile.name(), profile.mode(), profile.fhirVersion(), profile.url(),
                profile.igs(), profile.allowRemote(), profile.note(), false, problems);
    }

    private ValidatorView managedView() {
        return new ValidatorView(MANAGED, "Managed validator", ValidatorProfile.MANAGED, null, null, List.of(), false,
                "Started by the workbench from workbench.validation.validator-jar, for any FHIR version, and stopped"
                        + " with it", true, backends.managedProblems());
    }

    private static AttachConfig attach(ValidatorProfile profile) {
        return new AttachConfig(profile.url() == null ? null : URI.create(profile.url()), profile.fhirVersion(),
                profile.igs(), profile.allowRemote());
    }

    private ValidatorProfile normalize(ValidatorProfile profile) {
        List<String> problems = new ArrayList<>();
        if (profile.id() == null || !Identifiers.isValid(profile.id())) {
            problems.add("The id must be letters, digits, '.', '_' and '-' (at most 64 characters)");
        }
        if (profile.name() == null || profile.name().isBlank()) {
            problems.add("The name is required");
        }
        if (!ValidatorProfile.ATTACH.equals(profile.mode())) {
            problems.add("Only a validator that is already running is added here (mode attach); the managed validator is"
                    + " configured with workbench.validation.* and appears in the list by itself");
        }
        String version = profile.fhirVersion();
        try {
            version = FhirVersion.parse(version).name();
        } catch (IllegalArgumentException | NullPointerException e) {
            problems.add("The FHIR version the validator was started for is required: R4 or R5");
        }
        if (profile.url() == null) {
            problems.add("The URL of the running validator is required, e.g. http://localhost:8082");
        } else {
            try {
                URI.create(profile.url());
                problems.addAll(attach(new ValidatorProfile(profile.id(), profile.name(), profile.mode(), version,
                        profile.url(), profile.igs(), profile.allowRemote(), profile.note())).problems("The validator"));
            } catch (IllegalArgumentException e) {
                problems.add("The URL is not valid: " + e.getMessage());
            }
        }
        if (!problems.isEmpty()) {
            throw WorkbenchException.invalid(problems);
        }
        return new ValidatorProfile(profile.id(), profile.name().trim(), ValidatorProfile.ATTACH, version,
                profile.url(), profile.igs(), profile.allowRemote(), profile.note());
    }

    private static int indexOf(List<ValidatorProfile> all, String id) {
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id().equals(id)) {
                return i;
            }
        }
        throw WorkbenchException.notFound("validator", id);
    }

    /** What a validator must call valid, in every version: the elements the specification requires are there. */
    static final String VALID_TESTSCRIPT = """
            {"resourceType":"TestScript","id":"workbench-check","url":"http://example.org/workbench/check",
             "name":"WorkbenchCheck","status":"draft"}""";

    /** What a validator must call invalid, in every version: {@code name} and {@code status} are required. */
    static final String INVALID_TESTSCRIPT = """
            {"resourceType":"TestScript","id":"workbench-check","url":"http://example.org/workbench/check"}""";
}

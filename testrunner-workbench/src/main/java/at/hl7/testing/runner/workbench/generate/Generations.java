package at.hl7.testing.runner.workbench.generate;

import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.spi.FhirVersionRegistry;
import at.hl7.testing.runner.workbench.author.SuiteFiles;
import at.hl7.testing.runner.workbench.common.WorkbenchException;
import at.hl7.testing.runner.workbench.explore.Explorer;
import at.hl7.testing.runner.workbench.generator.Artifact;
import at.hl7.testing.runner.workbench.generator.ExchangeData;
import at.hl7.testing.runner.workbench.generator.GenerationCancelledException;
import at.hl7.testing.runner.workbench.generator.GenerationContext;
import at.hl7.testing.runner.workbench.generator.GenerationException;
import at.hl7.testing.runner.workbench.generator.GenerationRequest;
import at.hl7.testing.runner.workbench.generator.GenerationResult;
import at.hl7.testing.runner.workbench.generator.Generator;
import at.hl7.testing.runner.workbench.generator.GeneratorInfo;
import at.hl7.testing.runner.workbench.generator.GeneratorOption;
import at.hl7.testing.runner.workbench.generator.IgLocation;
import at.hl7.testing.runner.workbench.generator.Target;
import at.hl7.testing.runner.workbench.generator.TargetKind;
import at.hl7.testing.runner.workbench.ig.UsedIg;
import at.hl7.testing.runner.workbench.suite.SuiteUse;
import at.hl7.testing.runner.workbench.suite.Suites;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Generation as long-running work (ADR-0030, ADR-0037): a generator may be another project's code that takes minutes, so
 * {@link #start} returns at once with a generation that has progress, events and <b>cancel</b>; the result is a draft.
 *
 * <ul>
 *   <li><b>One generation at a time</b>, separate from a run (P3): a second start is {@code generation-active}.</li>
 *   <li><b>Bounded</b>: a time limit after which the generation is cancelled and reported as failed – a generator that does
 *       not return gives a problem, not a hung request –, and limits on the number and size of the artifacts.</li>
 *   <li><b>A generator is given what the request says</b> – the version, the suite's IGs resolved, a target, options, a seed,
 *       the names in the suite – and no credential and no URL of a server. What it returns is untrusted text: a result that
 *       contains the value of a credential is thrown away, names are checked before they are shown.</li>
 * </ul>
 */
public final class Generations implements AutoCloseable {

    private static final int KEEP = 20;
    private static final int MAX_PROGRESS = 200;

    private final Generators generators;
    private final Suites suites;
    private final SuiteFiles files;
    private final Explorer explorer;
    private final Drafts drafts;
    private final FhirVersionRegistry versions;
    private final GenerationSettings settings;
    private final Clock clock;
    private final Supplier<List<String>> secrets;
    private final AtomicInteger counter = new AtomicInteger();
    private final Map<String, Run> runs = new LinkedHashMap<>();
    private final ExecutorService executor = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "workbench-generation");
        thread.setDaemon(true);
        return thread;
    });
    private final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "workbench-generation-watchdog");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * @param secrets gives the values of the credentials the workbench holds (the environment variables the server profiles
     *                refer to), so that a result that contains one can be thrown away
     */
    public Generations(@Nonnull Generators generators, @Nonnull Suites suites, @Nonnull SuiteFiles files,
                       @Nonnull Explorer explorer, @Nonnull Drafts drafts, @Nonnull FhirVersionRegistry versions,
                       @Nonnull GenerationSettings settings, @Nonnull Clock clock,
                       @Nonnull Supplier<List<String>> secrets) {
        this.generators = generators;
        this.suites = suites;
        this.files = files;
        this.explorer = explorer;
        this.drafts = drafts;
        this.versions = versions;
        this.settings = settings;
        this.clock = clock;
        this.secrets = secrets;
    }

    /**
     * Starts a generation; the answer is the generation, running.
     *
     * @throws WorkbenchException {@code generation-active} while another runs, {@code generator-failed} for a generator that
     *                            does not exist or is off, {@code validation} for a request the generator does not accept,
     *                            {@code not-found} for a suite or exchange that does not exist, {@code ig-unresolvable}
     *                            if an IG of the suite cannot be resolved
     */
    @Nonnull
    public GenerationView start(@Nonnull StartGeneration start) {
        Generator generator = generators.require(start.generator());
        GeneratorInfo info = generator.info();
        SuiteUse use = suites.use(start.suite());
        List<String> problems = new ArrayList<>();
        TargetKind kind = Generators.targetKind(start.target().kind());
        if (kind == null) {
            problems.add("The target kind is one of profile, resource-type, capability-statement, server, exchange, not '"
                    + start.target().kind() + "'");
        } else if (!info.accepts().contains(kind)) {
            problems.add("The generator '" + info.id() + "' takes " + info.accepts().stream().map(Generators::kebab)
                    .sorted().toList() + ", not " + start.target().kind());
        }
        FhirVersion version = version(start, use, generator, problems);
        Map<String, String> options = options(info, start.options(), problems);
        if (!problems.isEmpty()) {
            throw WorkbenchException.invalid(problems);
        }
        List<UsedIg> unresolved = use.igs().stream().filter(ig -> !ig.resolved()).toList();
        if (!unresolved.isEmpty()) {
            throw WorkbenchException.of(WorkbenchException.Kind.IG_UNRESOLVABLE, "The IG '" + unresolved.getFirst().entryId()
                    + "' of the suite cannot be resolved (" + String.join("; ", unresolved.getFirst().problems())
                    + "): a generator is told what the suite's IGs define, and is not run with fewer");
        }
        Target target = target(kind, start.target());
        Set<String> existing = new LinkedHashSet<>();
        files.list(use.folders().testScripts()).forEach(f -> existing.add(f.name()));
        files.list(use.folders().examples()).forEach(f -> existing.add(f.name()));
        List<IgLocation> igs = use.igs().stream().map(ig -> new IgLocation(ig.source(), ig.packageName(), ig.version(),
                ig.directory())).toList();
        GenerationRequest request = new GenerationRequest(version, igs, target, options, start.seed(), existing);
        String description = describe(target);
        synchronized (runs) {
            if (runs.values().stream().anyMatch(r -> r.state.equals(GenerationView.RUNNING))) {
                throw WorkbenchException.of(WorkbenchException.Kind.GENERATION_ACTIVE, "A generation is running; one at a"
                        + " time. Cancel it, or wait for it to end");
            }
            Run run = new Run("g-" + counter.incrementAndGet(), info.id(), start.suite(), clock.instant().toString());
            runs.put(run.id, run);
            while (runs.size() > KEEP) {
                Run oldest = runs.values().stream().filter(r -> r != run && !r.state.equals(GenerationView.RUNNING))
                        .findFirst().orElse(null);
                if (oldest == null) {
                    break;
                }
                runs.remove(oldest.id);
            }
            run.emit("generation-started", "Started " + info.label() + " for " + description, null, null);
            run.future = executor.submit(() -> execute(run, generator, info, request, start.suite(), version, options,
                    start.seed(), description));
            watchdog.schedule(() -> timeout(run), settings.timeout().toMillis(), TimeUnit.MILLISECONDS);
            return run.view();
        }
    }

    /** The generation. @throws WorkbenchException {@code not-found} */
    @Nonnull
    public GenerationView get(@Nonnull String id) {
        return require(id).view();
    }

    /** The generations of this session, newest first. */
    @Nonnull
    public List<GenerationView> list() {
        synchronized (runs) {
            return runs.values().stream().map(Run::view).sorted(Comparator.comparing(GenerationView::startedAt).reversed())
                    .toList();
        }
    }

    /**
     * Cancels a running generation: the generator is told, its thread interrupted, and whatever it returns afterwards is
     * thrown away. Cancelling one that has ended changes nothing.
     */
    @Nonnull
    public GenerationView cancel(@Nonnull String id) {
        Run run = require(id);
        run.cancelled = true;
        Future<?> future = run.future;
        if (run.finish(GenerationView.CANCELLED, null, null, "The generation was cancelled") && future != null) {
            future.cancel(true);
        }
        return run.view();
    }

    /**
     * Follows the events of a generation: first those after {@code afterSequence}, then new ones until it ends.
     *
     * @param afterSequence the last event the client has, 0 for all
     * @return what ends the subscription; closing it stops the events
     */
    @Nonnull
    public AutoCloseable subscribe(@Nonnull String id, long afterSequence, @Nonnull Consumer<GenerationEvent> listener) {
        Run run = require(id);
        synchronized (run) {
            run.events.stream().filter(e -> e.sequence() > afterSequence).forEach(listener);
            run.listeners.add(listener);
        }
        return () -> {
            synchronized (run) {
                run.listeners.remove(listener);
            }
        };
    }

    @Override
    public void close() {
        synchronized (runs) {
            runs.values().forEach(r -> {
                r.cancelled = true;
                if (r.finish(GenerationView.CANCELLED, null, null, "The workbench stopped") && r.future != null) {
                    r.future.cancel(true);
                }
            });
        }
        executor.shutdownNow();
        watchdog.shutdownNow();
    }

    // ---- the work

    private void execute(Run run, Generator generator, GeneratorInfo info, GenerationRequest request, String suite,
                         FhirVersion version, Map<String, String> options, Long seed, String description) {
        try {
            GenerationContext context = new GenerationContext() {
                @Override
                public void progress(String message, Double fraction) {
                    run.progress(message, fraction);
                }

                @Override
                public boolean isCancelled() {
                    return run.cancelled || Thread.currentThread().isInterrupted();
                }

                @Override
                public int maxArtifacts() {
                    return settings.maxArtifacts();
                }

                @Override
                public int maxArtifactCharacters() {
                    return settings.maxArtifactCharacters();
                }
            };
            GenerationResult result = generator.generate(request, context);
            String problem = refuse(result);
            if (problem != null) {
                run.finish(GenerationView.FAILED, null, problem, problem);
                return;
            }
            synchronized (run) {
                if (!run.state.equals(GenerationView.RUNNING)) {
                    return; // cancelled or timed out meanwhile: the result is thrown away
                }
                DraftView draft = drafts.create(suite, info.id(), info.version(), info.label() + " – " + description,
                        version, options, seed, description, result, request.existingNames());
                run.finish(GenerationView.FINISHED, draft.id(), null, "The result is the draft " + draft.id() + ": "
                        + draft.artifacts().size() + " file" + (draft.artifacts().size() == 1 ? "" : "s"));
            }
        } catch (GenerationCancelledException e) {
            run.finish(GenerationView.CANCELLED, null, null, "The generation was cancelled");
        } catch (GenerationException e) {
            run.finish(GenerationView.FAILED, null, e.getMessage(), e.getMessage());
        } catch (WorkbenchException e) {
            run.finish(GenerationView.FAILED, null, e.getMessage(), e.getMessage());
        } catch (RuntimeException e) {
            run.finish(GenerationView.FAILED, null, "The generator failed: " + e, "The generator failed: " + e);
        }
    }

    private void timeout(Run run) {
        if (run.state.equals(GenerationView.RUNNING)) {
            run.cancelled = true;
            String reason = "The generation did not finish within " + settings.timeout().toSeconds() + " s and was"
                    + " cancelled (workbench.generation.timeout)";
            if (run.finish(GenerationView.FAILED, null, reason, reason) && run.future != null) {
                run.future.cancel(true);
            }
        }
    }

    /** Why a result is thrown away, {@code null} if it is kept: too many or too large artifacts, a credential in it. */
    private String refuse(GenerationResult result) {
        if (result.artifacts().isEmpty()) {
            return "The generator returned nothing: a result has at least one artifact";
        }
        if (result.artifacts().size() > settings.maxArtifacts()) {
            return "The result has " + result.artifacts().size() + " artifacts, more than the limit of "
                    + settings.maxArtifacts() + " (workbench.generation.max-artifacts); it was thrown away";
        }
        List<String> secretValues = secrets.get().stream().filter(s -> s != null && s.length() >= 6).toList();
        List<String> everything = new ArrayList<>(result.notes());
        for (Artifact artifact : result.artifacts()) {
            if (artifact.content().length() > settings.maxArtifactCharacters()) {
                return "The artifact " + artifact.name() + " has " + artifact.content().length() + " characters, more than"
                        + " the limit of " + settings.maxArtifactCharacters() + "; the result was thrown away";
            }
            everything.add(artifact.content());
            everything.add(artifact.name());
            everything.addAll(artifact.notes());
        }
        for (String text : everything) {
            if (secretValues.stream().anyMatch(text::contains)) {
                return "The result contains the value of a credential of the workbench: it was thrown away. A generator is"
                        + " given no credential and no header of a server (ADR-0031)";
            }
        }
        return null;
    }

    // ---- the request

    private FhirVersion version(StartGeneration start, SuiteUse use, Generator generator, List<String> problems) {
        List<FhirVersion> available = generators.versionsOf(generator);
        FhirVersion version;
        if (start.version() != null && !start.version().isBlank()) {
            try {
                version = FhirVersion.parse(start.version());
            } catch (IllegalArgumentException e) {
                problems.add(e.getMessage());
                return available.isEmpty() ? FhirVersion.R4 : available.getLast();
            }
        } else if (use.folders().pinned() != null && available.contains(use.folders().pinned())) {
            version = use.folders().pinned();
        } else {
            version = available.isEmpty() ? FhirVersion.R4 : available.getLast();
        }
        if (!available.contains(version)) {
            problems.add("The generator '" + generator.info().id() + "' generates for " + available + " here, not for FHIR "
                    + version + (versions.versions().contains(version) ? "" : " (no module)"));
        }
        return version;
    }

    private static Map<String, String> options(GeneratorInfo info, Map<String, String> given, List<String> problems) {
        Map<String, String> given0 = given == null ? Map.of() : given;
        Map<String, String> options = new LinkedHashMap<>();
        Set<String> known = new LinkedHashSet<>();
        for (GeneratorOption option : info.options()) {
            known.add(option.name());
            String value = given0.get(option.name());
            if (value == null || value.isEmpty()) {
                value = option.defaultValue();
            }
            String problem = option.problem(value);
            if (problem != null) {
                problems.add(problem);
            }
            if (value != null && !value.isEmpty()) {
                options.put(option.name(), value);
            }
        }
        given0.keySet().stream().filter(name -> !known.contains(name)).forEach(name -> problems.add("The generator '"
                + info.id() + "' has no option '" + name + "' (it has " + known + ")"));
        return options;
    }

    private Target target(TargetKind kind, TargetSpec spec) {
        if (kind == TargetKind.EXCHANGE) {
            if (spec.exchangeIds().isEmpty()) {
                throw WorkbenchException.invalid("Choose the exchange to generate from: send a request in the explorer first");
            }
            List<ExchangeData> exchanges = spec.exchangeIds().stream().map(explorer::exchangeData).toList();
            return Target.exchanges(exchanges);
        }
        if (kind == TargetKind.CAPABILITY_STATEMENT) {
            return capabilityStatement(spec);
        }
        if (spec.reference() == null || spec.reference().isBlank()) {
            throw WorkbenchException.invalid("The target " + spec.kind() + " needs a reference");
        }
        return Target.of(kind, spec.reference());
    }

    /**
     * A CapabilityStatement is data, never a URL to fetch: the text the author gave, or the response of one exchange of the
     * explorer – which sent the request, with the server's credentials, as the author could see – and that must be
     * {@code GET …/metadata}'s answer.
     */
    private Target capabilityStatement(TargetSpec spec) {
        if (spec.text() != null) {
            return Target.capabilityStatement(spec.text());
        }
        if (spec.exchangeIds().size() == 1) {
            ExchangeData exchange = explorer.exchangeData(spec.exchangeIds().getFirst());
            if (exchange.responseBody() == null || exchange.responseBody().isBlank()) {
                throw WorkbenchException.invalid("The exchange " + exchange.requestId() + " has no response body: choose the"
                        + " exchange that read the CapabilityStatement (GET …/metadata)");
            }
            return Target.capabilityStatement(exchange.responseBody());
        }
        throw WorkbenchException.invalid("A CapabilityStatement is given as its text, or as the one exchange of the explorer"
                + " that read it (GET …/metadata)");
    }

    private static String describe(Target target) {
        if (target.kind() == TargetKind.EXCHANGE) {
            return target.exchanges().stream().map(e -> e.requestId() + " (" + e.method() + " " + e.path() + " → "
                    + e.status() + ")").reduce((a, b) -> a + ", " + b).orElse("an exchange");
        }
        return target.kind() == TargetKind.CAPABILITY_STATEMENT ? "a CapabilityStatement" : Generators.kebab(target.kind())
                + " " + target.reference();
    }

    private Run require(String id) {
        synchronized (runs) {
            Run run = runs.get(id);
            if (run == null) {
                throw WorkbenchException.notFound("generation", id);
            }
            return run;
        }
    }

    // ---- one generation

    private final class Run {

        final String id;
        final String generator;
        final String suite;
        final String startedAt;
        final List<GenerationEvent> events = new ArrayList<>();
        final List<Consumer<GenerationEvent>> listeners = new ArrayList<>();
        final List<String> progress = new ArrayList<>();
        volatile String state = GenerationView.RUNNING;
        volatile boolean cancelled;
        volatile Future<?> future;
        private String endedAt;
        private String draftId;
        private String error;
        private Double fraction;

        Run(String id, String generator, String suite, String startedAt) {
            this.id = id;
            this.generator = generator;
            this.suite = suite;
            this.startedAt = startedAt;
        }

        synchronized void progress(String message, Double newFraction) {
            if (!state.equals(GenerationView.RUNNING)) {
                return;
            }
            if (progress.size() < MAX_PROGRESS) {
                progress.add(message);
            }
            if (newFraction != null) {
                fraction = Math.max(0, Math.min(1, newFraction));
            }
            emit("generation-progress", message, fraction, null);
        }

        /** Ends the generation, once: the first of finished, failed, cancelled wins; {@code false} if it had ended. */
        synchronized boolean finish(String newState, String draft, String failure, String message) {
            if (!state.equals(GenerationView.RUNNING)) {
                return false;
            }
            state = newState;
            draftId = draft;
            error = failure;
            endedAt = clock.instant().toString();
            if (newState.equals(GenerationView.FINISHED)) {
                fraction = 1.0;
            }
            emit(switch (newState) {
                case GenerationView.FINISHED -> "generation-finished";
                case GenerationView.FAILED -> "generation-failed";
                default -> "generation-stopped";
            }, message, fraction, draft);
            return true;
        }

        synchronized void emit(String type, String message, Double newFraction, String draft) {
            GenerationEvent event = new GenerationEvent(events.size() + 1L, type, id, message, newFraction, draft);
            events.add(event);
            new ArrayList<>(listeners).forEach(listener -> {
                try {
                    listener.accept(event);
                } catch (RuntimeException e) {
                    listeners.remove(listener);
                }
            });
        }

        synchronized GenerationView view() {
            return new GenerationView(id, generator, suite, state, startedAt, endedAt, progress, fraction, draftId, error);
        }
    }
}

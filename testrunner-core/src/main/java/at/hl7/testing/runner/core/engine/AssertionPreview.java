package at.hl7.testing.runner.core.engine;

import at.hl7.testing.runner.core.http.Exchange;
import at.hl7.testing.runner.core.model.Assertion;
import at.hl7.testing.runner.core.model.Body;
import at.hl7.testing.runner.core.model.FhirVersion;
import at.hl7.testing.runner.core.model.ProfileDeclaration;
import at.hl7.testing.runner.core.report.Outcome;
import at.hl7.testing.runner.core.spi.FhirPathEvaluator;
import at.hl7.testing.runner.core.spi.ProfileValidator;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Says what the runner would decide about an assertion on an exchange – {@code pass}, {@code fail} with the engine's
 * message, or {@code error} because it cannot be evaluated – before it is written into a TestScript or run.
 *
 * <p>It is the engine's own evaluation, not a copy: the assertion is evaluated by the class that evaluates it in a run
 * ({@code AssertionEvaluator}, with {@code Operators}, {@code Values}, {@code PathEvaluator} and the FHIRPath engine of
 * the version), the rules that a run applies before it sends anything ({@code ActionRules}) are applied first, and
 * what an outcome means for {@code warningOnly} and {@code stopTestOnFail} is decided by the same code. What a preview
 * says, a run does.
 *
 * <p>What a preview cannot know it says, instead of guessing: an assertion that uses a variable
 * ({@code ${name}}) is an {@code error}, because the values of variables come from a run; {@code validateProfileId} is
 * {@code pass} with a warning if no validator is given, as in a run that has validation switched off.
 *
 * <p>Thread-safe if the {@link FhirPathEvaluator} and the {@link ProfileValidator} are.
 */
public final class AssertionPreview {

    private final FhirVersion fhirVersion;
    private final FhirPathEvaluator fhirPath;
    private final ProfileValidator validator;
    private final List<ProfileDeclaration> profiles;
    private final Path profilesDir;
    private final List<String> igs;

    /**
     * @param fhirVersion the FHIR version of the TestScript the assertion is for
     * @param fhirPath    its FHIRPath engine, see {@code FhirVersionSupport.fhirPath()}
     * @param validator   validates for {@code validateProfileId}; {@link ProfileValidator#DISABLED} if none
     * @param profiles    the profiles of {@code TestScript.profile} that {@code validateProfileId} can name; none if the
     *                    assertion does not validate
     * @param profilesDir the suite's profiles folder, passed to the validator; may be {@code null}
     * @param igs         the suite's IGs, passed to the validator
     */
    public AssertionPreview(@Nonnull FhirVersion fhirVersion, @Nonnull FhirPathEvaluator fhirPath,
                            @Nonnull ProfileValidator validator, @Nonnull List<ProfileDeclaration> profiles,
                            @Nullable Path profilesDir, @Nonnull List<String> igs) {
        this.fhirVersion = fhirVersion;
        this.fhirPath = fhirPath;
        this.validator = validator;
        this.profiles = List.copyOf(profiles);
        this.profilesDir = profilesDir;
        this.igs = List.copyOf(igs);
    }

    /** A preview of an assertion that needs no validation: everything but {@code validateProfileId}. */
    @Nonnull
    public static AssertionPreview of(@Nonnull FhirVersion fhirVersion, @Nonnull FhirPathEvaluator fhirPath) {
        return new AssertionPreview(fhirVersion, fhirPath, ProfileValidator.DISABLED, List.of(), null, List.of());
    }

    /**
     * What the runner would decide about {@code assertion} if it came after the operation that made
     * {@code subject.exchange()}.
     */
    @Nonnull
    public Verdict preview(@Nonnull Assertion assertion, @Nonnull Subject subject) {
        String described = Describe.assertion(assertion);
        String requestId = subject.exchange().requestId();
        List<String> problems = ActionRules.problems(assertion);
        if (!problems.isEmpty()) {
            return new Verdict(Outcome.ERROR, described, String.join("; ", problems), false, requestId);
        }
        Set<String> variables = new LinkedHashSet<>();
        assertion.withValues(text -> {
            variables.addAll(VariableResolver.placeholders(text));
            return text;
        });
        if (!variables.isEmpty()) {
            return new Verdict(Outcome.ERROR, described, "The assertion uses the variable"
                    + (variables.size() > 1 ? "s " : " ") + String.join(", ", variables.stream()
                    .map(v -> "${" + v + "}").toList()) + ", whose value comes from a run; a preview cannot resolve it."
                    + " Try it with the value in its place", false, requestId);
        }
        AssertionEvaluator evaluator = new AssertionEvaluator(state(subject), fhirPath, validator, profiles, fhirVersion,
                profilesDir, igs);
        AssertionDecision decision = AssertionDecision.decide(described, assertion, requestId,
                () -> evaluator.evaluate(assertion));
        return new Verdict(decision.result().outcome(), described, decision.reason(), decision.result().warning(),
                decision.result().requestId());
    }

    private static ExecutionState state(Subject subject) {
        ExecutionState state = new ExecutionState();
        subject.fixtures().forEach((id, body) -> state.putFixture(new Source.Fixture(id, body, null, null, null)));
        subject.exchanges().forEach((id, exchange) -> state.exchanged(exchange, id, id));
        state.exchanged(subject.exchange(), null, null);
        return state;
    }

    /**
     * What an assertion is previewed against.
     *
     * @param exchange  the request and response the assertion is about: it checks the response, or with
     *                  {@code direction = request} the request
     * @param fixtures  the bodies a {@code sourceId}, {@code compareToSourceId} or {@code minimumId} can name, by fixture id
     * @param exchanges the exchanges a {@code sourceId} or {@code compareToSourceId} can name as a kept
     *                  {@code responseId} or {@code requestId}, by that id
     */
    public record Subject(@Nonnull Exchange exchange, @Nonnull Map<String, Body> fixtures,
                          @Nonnull Map<String, Exchange> exchanges) {

        public Subject {
            fixtures = Map.copyOf(fixtures);
            exchanges = Map.copyOf(exchanges);
        }

        /** An exchange and nothing else for the assertion to refer to. */
        @Nonnull
        public static Subject of(@Nonnull Exchange exchange) {
            return new Subject(exchange, Map.of(), Map.of());
        }

        /** A copy that has the fixture {@code id}. */
        @Nonnull
        public Subject withFixture(@Nonnull String id, @Nonnull Body body) {
            Map<String, Body> all = new LinkedHashMap<>(fixtures);
            all.put(id, body);
            return new Subject(exchange, all, exchanges);
        }

        /** A copy that has {@code kept} under the {@code responseId} or {@code requestId} {@code id}. */
        @Nonnull
        public Subject withExchange(@Nonnull String id, @Nonnull Exchange kept) {
            Map<String, Exchange> all = new LinkedHashMap<>(exchanges);
            all.put(id, kept);
            return new Subject(exchange, fixtures, all);
        }
    }

    /**
     * The decision.
     *
     * @param outcome     {@link Outcome#PASS}, {@link Outcome#FAIL} or {@link Outcome#ERROR}; a failure of an assertion
     *                    with {@code warningOnly} is {@code PASS} with {@code warning}
     * @param description the assertion as a report describes it, e.g. {@code responseCode in '200,201'}
     * @param message     why: what did not hold, why it cannot be evaluated, or the warning; {@code null} for a plain pass
     * @param warning     whether {@code message} is a warning of a passed assertion
     * @param requestId   the request whose response or request was checked, for the exchange
     */
    public record Verdict(@Nonnull Outcome outcome, @Nonnull String description, @Nullable String message,
                          boolean warning, @Nullable String requestId) {

        /** Whether the assertion holds: it passes, with or without a warning. */
        public boolean passes() {
            return outcome == Outcome.PASS;
        }
    }
}

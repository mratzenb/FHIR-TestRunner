package at.hl7.testing.runner.workbench.common;

import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * Something the workbench refuses or cannot do, with a stable {@link Kind kind} the API turns into a problem type
 * (ADR-0030). The message says what is wrong in words a person can act on; it never contains a secret.
 */
public final class WorkbenchException extends RuntimeException {

    /** What went wrong; {@link #type()} is the name the API gives it. */
    public enum Kind {
        /** The input is not acceptable; {@link #problems()} says what is wrong with it. */
        VALIDATION("validation"),
        NOT_FOUND("not-found"),
        /** The request is fine, the state is not: an id that exists, an entry that is still in use. */
        CONFLICT("conflict"),
        /** A configured server gave no response. */
        SERVER_UNREACHABLE("server-unreachable"),
        /** A path that leaves the workspace. */
        PATH_OUTSIDE_WORKSPACE("path-outside-workspace"),
        /** A request that would go somewhere else than the configured server. */
        REQUEST_OUTSIDE_SERVER("request-outside-server"),
        /** An IG that cannot be resolved as a run would. */
        IG_UNRESOLVABLE("ig-unresolvable"),
        EVALUATION_TIMEOUT("evaluation-timeout"),
        EVALUATION_BUSY("evaluation-busy"),
        /** {@code workbench.yml} cannot be read. */
        WORKSPACE_INVALID("workspace-invalid"),
        /** What was to be saved fails the checks that everything entering a suite passes (ADR-0034); nothing was written. */
        CHECK_FAILED("check-failed"),
        /** A generation is running; one at a time (ADR-0030). */
        GENERATION_ACTIVE("generation-active"),
        /** A run is running; one at a time (ADR-0030). */
        RUN_ACTIVE("run-active"),
        /** A generator could not generate, or does not exist or is off. */
        GENERATOR_FAILED("generator-failed");

        private final String type;

        Kind(String type) {
            this.type = type;
        }

        /** The stable name of the kind, e.g. {@code server-unreachable}. */
        @Nonnull
        public String type() {
            return type;
        }
    }

    private final Kind kind;
    private final List<String> problems;
    private final String requestId;

    private WorkbenchException(Kind kind, String message, List<String> problems, String requestId, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.problems = List.copyOf(problems);
        this.requestId = requestId;
    }

    @Nonnull
    public static WorkbenchException of(@Nonnull Kind kind, @Nonnull String message) {
        return new WorkbenchException(kind, message, List.of(), null, null);
    }

    /** A {@link Kind#VALIDATION} problem about the input, one message per thing that is wrong. */
    @Nonnull
    public static WorkbenchException invalid(@Nonnull List<String> problems) {
        return new WorkbenchException(Kind.VALIDATION, String.join("; ", problems), problems, null, null);
    }

    @Nonnull
    public static WorkbenchException invalid(@Nonnull String problem) {
        return invalid(List.of(problem));
    }

    /** A {@link Kind} with the problems that are the reason, one message per thing that is wrong. */
    @Nonnull
    public static WorkbenchException of(@Nonnull Kind kind, @Nonnull String message, @Nonnull List<String> problems) {
        return new WorkbenchException(kind, message, problems, null, null);
    }

    @Nonnull
    public static WorkbenchException notFound(@Nonnull String what, @Nonnull String id) {
        return of(Kind.NOT_FOUND, "There is no " + what + " '" + id + "'");
    }

    @Nonnull
    public static WorkbenchException conflict(@Nonnull String message) {
        return of(Kind.CONFLICT, message);
    }

    /** No response came; the request is in the communication log as {@code requestId}. */
    @Nonnull
    public static WorkbenchException unreachable(@Nonnull String message, @Nullable String requestId,
                                                 @Nullable Throwable cause) {
        return new WorkbenchException(Kind.SERVER_UNREACHABLE, message, List.of(), requestId, cause);
    }

    @Nonnull
    public static WorkbenchException withCause(@Nonnull Kind kind, @Nonnull String message, @Nullable Throwable cause) {
        return new WorkbenchException(kind, message, List.of(), null, cause);
    }

    @Nonnull
    public Kind kind() {
        return kind;
    }

    /** What is wrong, one entry per problem; empty unless the kind is {@link Kind#VALIDATION} or {@link Kind#CHECK_FAILED}. */
    @Nonnull
    public List<String> problems() {
        return problems;
    }

    /** The request id of the exchange that failed, if there was one. */
    @Nonnull
    public Optional<String> requestId() {
        return Optional.ofNullable(requestId);
    }
}

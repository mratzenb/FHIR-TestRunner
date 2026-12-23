package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.common.WorkbenchException;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;

/**
 * Errors of the API are problem details (RFC 9457) with a stable {@code type} per kind (ADR-0030): {@code validation},
 * {@code not-found}, {@code conflict}, {@code server-unreachable}, {@code path-outside-workspace},
 * {@code request-outside-server}, {@code ig-unresolvable}, {@code evaluation-timeout}, {@code evaluation-busy},
 * {@code workspace-invalid}, {@code check-failed} (nothing was written, {@code problems} says why), {@code generation-active},
 * {@code run-active}, {@code generator-failed}, {@code internal}, and – from the security filter – {@code forbidden-host},
 * {@code forbidden-origin}, {@code unauthorized}. Nothing but the problem's own words leaves: no stack trace, and the
 * workbench's messages never contain a secret.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    /** The prefix of every problem type. */
    static final String TYPE_PREFIX = "urn:testrunner:problem:";

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(WorkbenchException.class)
    @Nonnull
    ResponseEntity<Object> workbench(@Nonnull WorkbenchException e) {
        HttpStatus status = status(e.kind());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setType(URI.create(TYPE_PREFIX + e.kind().type()));
        problem.setTitle(e.kind().type());
        if (!e.problems().isEmpty()) {
            problem.setProperty("problems", e.problems());
        }
        e.requestId().ifPresent(id -> problem.setProperty("requestId", id));
        if (e.kind() == WorkbenchException.Kind.WORKSPACE_INVALID) {
            log.error("{}", e.getMessage(), e);
        }
        return ResponseEntity.status(status).body(problem);
    }

    @ExceptionHandler(Exception.class)
    @Nonnull
    ResponseEntity<Object> unexpected(@Nonnull Exception e) {
        log.error("Unexpected error", e);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "Something went wrong in the workbench; the log has the details");
        problem.setType(URI.create(TYPE_PREFIX + "internal"));
        problem.setTitle("internal");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem);
    }

    /** The framework's own problems (a body that is no JSON, an unknown path, a wrong method) get stable types too. */
    @Override
    @Nonnull
    protected ResponseEntity<Object> handleExceptionInternal(@Nonnull Exception ex, @Nullable Object body,
                                                             @Nonnull HttpHeaders headers,
                                                             @Nonnull HttpStatusCode statusCode,
                                                             @Nonnull WebRequest request) {
        ResponseEntity<Object> handled = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (handled != null && handled.getBody() instanceof ProblemDetail problem
                && (problem.getType() == null || "about:blank".equals(problem.getType().toString()))) {
            String kind = statusCode.value() == 400 ? "validation" : statusCode.value() == 404 ? "not-found"
                    : "http-" + statusCode.value();
            problem.setType(URI.create(TYPE_PREFIX + kind));
            problem.setTitle(kind);
        }
        return handled;
    }

    static HttpStatus status(WorkbenchException.Kind kind) {
        return switch (kind) {
            case VALIDATION, PATH_OUTSIDE_WORKSPACE, REQUEST_OUTSIDE_SERVER -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT, GENERATION_ACTIVE, RUN_ACTIVE -> HttpStatus.CONFLICT;
            case SERVER_UNREACHABLE -> HttpStatus.BAD_GATEWAY;
            case IG_UNRESOLVABLE, EVALUATION_TIMEOUT, CHECK_FAILED, GENERATOR_FAILED -> HttpStatus.UNPROCESSABLE_CONTENT;
            case EVALUATION_BUSY -> HttpStatus.SERVICE_UNAVAILABLE;
            case WORKSPACE_INVALID -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }
}

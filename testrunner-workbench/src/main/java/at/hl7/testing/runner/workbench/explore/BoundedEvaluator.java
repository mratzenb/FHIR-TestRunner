package at.hl7.testing.runner.workbench.explore;

import at.hl7.testing.runner.workbench.common.WorkbenchException;
import jakarta.annotation.Nonnull;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Runs an evaluation on a bounded pool with a time limit (ADR-0030): a FHIRPath or a regular expression that does not
 * return is answered with a problem, not with a hung request. A thread that is stuck stays in the pool until the
 * expression ends – it is interrupted, which a FHIRPath engine does not necessarily notice – so a pool that is full
 * refuses the next evaluation instead of queueing it.
 */
final class BoundedEvaluator implements AutoCloseable {

    private final ThreadPoolExecutor pool;
    private final EvaluationLimits limits;

    BoundedEvaluator(EvaluationLimits limits) {
        this.limits = limits;
        AtomicInteger counter = new AtomicInteger();
        ThreadFactory threads = task -> {
            Thread thread = new Thread(task, "workbench-evaluation-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        this.pool = new ThreadPoolExecutor(limits.threads(), limits.threads(), 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(1), threads, new ThreadPoolExecutor.AbortPolicy());
    }

    /**
     * Runs {@code evaluation}.
     *
     * @throws WorkbenchException {@code evaluation-timeout} if it takes longer than the limit, {@code evaluation-busy}
     *                            if the pool is full
     */
    <T> T run(@Nonnull Supplier<T> evaluation) {
        Future<T> future;
        try {
            future = pool.submit(evaluation::get);
        } catch (RejectedExecutionException e) {
            throw WorkbenchException.withCause(WorkbenchException.Kind.EVALUATION_BUSY, "Too many evaluations are"
                    + " running (at most " + limits.threads() + "); try again in a moment", e);
        }
        try {
            return future.get(limits.timeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw WorkbenchException.withCause(WorkbenchException.Kind.EVALUATION_TIMEOUT, "The evaluation took longer"
                    + " than " + limits.timeout().toSeconds() + " s and was stopped", e);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw WorkbenchException.withCause(WorkbenchException.Kind.EVALUATION_TIMEOUT, "The evaluation was"
                    + " interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(cause);
        }
    }

    @Override
    public void close() {
        pool.shutdownNow();
    }
}

package at.hl7.testing.runner.workbench.explore;

import at.hl7.testing.runner.workbench.common.WorkbenchException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A FHIRPath or regular expression that does not return is answered with a problem (ADR-0030). */
class BoundedEvaluatorTest {

    @Test
    void anEvaluationThatTakesTooLongIsStoppedAndAnsweredWithAProblem() {
        try (BoundedEvaluator evaluator = new BoundedEvaluator(new EvaluationLimits(Duration.ofMillis(100), 1, 0, 0, 0))) {
            CountDownLatch never = new CountDownLatch(1);

            assertThatThrownBy(() -> evaluator.run(() -> {
                try {
                    never.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "late";
            })).isInstanceOfSatisfying(WorkbenchException.class, e -> assertThat(e.kind())
                    .isEqualTo(WorkbenchException.Kind.EVALUATION_TIMEOUT));
        }
    }

    @Test
    void aFullPoolRefusesTheNextEvaluationInsteadOfQueueingItWithoutEnd() throws InterruptedException {
        try (BoundedEvaluator evaluator = new BoundedEvaluator(new EvaluationLimits(Duration.ofMillis(300), 1, 0, 0, 0))) {
            CountDownLatch release = new CountDownLatch(1);
            Runnable stuck = () -> evaluator.run(() -> {
                // ignores the interrupt, as a FHIRPath engine may
                while (true) {
                    try {
                        release.await();
                        return "released";
                    } catch (InterruptedException e) {
                        // keep going
                    }
                }
            });
            Runnable ignoringTheTimeout = () -> {
                try {
                    stuck.run();
                } catch (WorkbenchException timeout) {
                    // expected: this evaluation is the one that holds the pool
                }
            };
            Thread first = new Thread(ignoringTheTimeout);
            first.start();
            Thread second = new Thread(ignoringTheTimeout);
            second.start();
            Thread.sleep(100);

            assertThatThrownBy(() -> evaluator.run(() -> "x")).isInstanceOfSatisfying(WorkbenchException.class,
                    e -> assertThat(e.kind()).isEqualTo(WorkbenchException.Kind.EVALUATION_BUSY));

            release.countDown();
            first.join();
            second.join();
        }
    }

    @Test
    void aFastEvaluationReturnsItsResultAndARuntimeExceptionPropagates() {
        try (BoundedEvaluator evaluator = new BoundedEvaluator(EvaluationLimits.defaults())) {
            assertThat(evaluator.run(() -> "done")).isEqualTo("done");
            assertThatThrownBy(() -> evaluator.run(() -> {
                throw new IllegalStateException("boom");
            })).isInstanceOf(IllegalStateException.class).hasMessage("boom");
        }
    }
}

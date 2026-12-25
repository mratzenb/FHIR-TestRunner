package at.hl7.testing.runner.core.engine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.function.Consumer;

/** The listeners of a run. One that throws is logged and does not stop the run or the other listeners. */
final class RunListeners {

    private static final Logger log = LoggerFactory.getLogger(RunListeners.class);

    private final List<RunListener> listeners;

    RunListeners(List<RunListener> listeners) {
        this.listeners = List.copyOf(listeners);
    }

    /** Tells every listener, in order. */
    void tell(Consumer<RunListener> event) {
        for (RunListener listener : listeners) {
            try {
                event.accept(listener);
            } catch (RuntimeException e) {
                log.error("The run listener {} failed: {}", listener.getClass().getName(), e.toString(), e);
            }
        }
    }
}

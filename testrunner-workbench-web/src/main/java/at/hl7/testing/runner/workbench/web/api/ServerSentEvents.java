package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.common.StreamEvent;
import jakarta.annotation.Nonnull;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * An event stream of the services as server-sent events: the event id is the sequence number, the name the type, the data the
 * event as JSON. The response ends with the stream; the subscription ends with the response.
 */
final class ServerSentEvents {

    private ServerSentEvents() {
    }

    /**
     * @param subscribe subscribes to the stream; what it throws, e.g. {@code not-found}, is answered as a problem, since no
     *                  response has begun
     */
    @Nonnull
    static <E extends StreamEvent> SseEmitter follow(@Nonnull Function<Consumer<E>, AutoCloseable> subscribe) {
        SseEmitter emitter = new SseEmitter(0L);
        AtomicReference<AutoCloseable> subscription = new AtomicReference<>();
        Runnable stop = () -> {
            AutoCloseable current = subscription.getAndSet(null);
            if (current != null) {
                try {
                    current.close();
                } catch (Exception e) {
                    // nothing is left to stop
                }
            }
        };
        emitter.onCompletion(stop);
        emitter.onTimeout(stop);
        emitter.onError(e -> stop.run());
        subscription.set(subscribe.apply(event -> send(emitter, event)));
        return emitter;
    }

    private static void send(SseEmitter emitter, StreamEvent event) {
        try {
            emitter.send(SseEmitter.event().id(String.valueOf(event.sequence())).name(event.type()).data(event,
                    MediaType.APPLICATION_JSON));
            if (event.endsStream()) {
                emitter.complete();
            }
        } catch (IOException | IllegalStateException e) {
            emitter.completeWithError(e);
        }
    }
}

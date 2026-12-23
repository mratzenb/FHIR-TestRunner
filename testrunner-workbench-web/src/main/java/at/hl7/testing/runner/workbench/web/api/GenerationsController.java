package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.generate.GenerationEvent;
import at.hl7.testing.runner.workbench.generate.GenerationView;
import at.hl7.testing.runner.workbench.generate.Generations;
import at.hl7.testing.runner.workbench.generate.StartGeneration;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Generation as long-running work (ADR-0030, ADR-0037): {@code POST} starts one and answers {@code 202} at once; its progress is
 * read or followed as server-sent events; it can be cancelled. One at a time: a second start is {@code 409 generation-active}.
 */
@RestController
@RequestMapping("/api/v1/generations")
class GenerationsController {

    private final Generations generations;

    GenerationsController(@Nonnull Generations generations) {
        this.generations = generations;
    }

    @PostMapping
    @Nonnull
    ResponseEntity<GenerationView> start(@RequestBody @Nonnull StartGeneration request) {
        GenerationView started = generations.start(request);
        return ResponseEntity.accepted().location(URI.create("/api/v1/generations/" + started.id())).body(started);
    }

    @GetMapping
    @Nonnull
    List<GenerationView> list() {
        return generations.list();
    }

    @GetMapping("/{id}")
    @Nonnull
    GenerationView get(@PathVariable @Nonnull String id) {
        return generations.get(id);
    }

    @PostMapping("/{id}/cancel")
    @Nonnull
    GenerationView cancel(@PathVariable @Nonnull String id) {
        return generations.cancel(id);
    }

    /**
     * The events of the generation: those after {@code Last-Event-ID}, then new ones until it ends. {@code generation-started},
     * {@code generation-progress}, {@code generation-finished}, {@code generation-failed}, {@code generation-stopped}; the event
     * id is the sequence number, the data a {@link GenerationEvent} as JSON.
     */
    @GetMapping(value = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Nonnull
    SseEmitter events(@PathVariable @Nonnull String id,
                      @RequestHeader(name = "Last-Event-ID", required = false) @Nullable Long lastEventId) {
        generations.get(id); // not-found is answered as a problem, before a stream is opened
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
        subscription.set(generations.subscribe(id, lastEventId == null ? 0 : lastEventId, event -> send(emitter, event)));
        return emitter;
    }

    private static void send(SseEmitter emitter, GenerationEvent event) {
        try {
            emitter.send(SseEmitter.event().id(String.valueOf(event.sequence())).name(event.type()).data(event,
                    MediaType.APPLICATION_JSON));
            if (!event.type().equals("generation-started") && !event.type().equals("generation-progress")) {
                emitter.complete();
            }
        } catch (IOException | IllegalStateException e) {
            emitter.completeWithError(e);
        }
    }
}

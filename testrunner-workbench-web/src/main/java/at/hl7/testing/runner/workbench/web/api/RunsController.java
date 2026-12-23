package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.explore.RawExchange;
import at.hl7.testing.runner.workbench.run.RunEvent;
import at.hl7.testing.runner.workbench.run.RunPreview;
import at.hl7.testing.runner.workbench.run.RunSummary;
import at.hl7.testing.runner.workbench.run.RunView;
import at.hl7.testing.runner.workbench.run.Runs;
import at.hl7.testing.runner.workbench.run.StartRun;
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
 * Running TestScripts (ADR-0028 P3, ADR-0030): {@code POST} starts a run and answers {@code 202} with the run, whose id is the name of
 * its folder in {@code runs/}; its progress is read or followed as server-sent events; it can be cancelled; what has ended is read
 * from the folder – the result, an exchange by request id, the HTML report, the configuration it ran with, the log. One at a time: a
 * second start is {@code 409 run-active}. The controller maps; the rules are the service's.
 */
@RestController
@RequestMapping("/api/v1/runs")
class RunsController {

    private static final MediaType TEXT = MediaType.parseMediaType("text/plain;charset=UTF-8");
    private static final MediaType HTML = MediaType.parseMediaType("text/html;charset=UTF-8");

    private final Runs runs;

    RunsController(@Nonnull Runs runs) {
        this.runs = runs;
    }

    /** What a run would do – problems, missing environment variables, the TestScripts, the configuration – and nothing else. */
    @PostMapping("/preview")
    @Nonnull
    RunPreview preview(@RequestBody @Nonnull StartRun request) {
        return runs.preview(request);
    }

    @PostMapping
    @Nonnull
    ResponseEntity<RunView> start(@RequestBody @Nonnull StartRun request) {
        RunView started = runs.start(request);
        return ResponseEntity.accepted().location(URI.create("/api/v1/runs/" + started.id())).body(started);
    }

    @GetMapping
    @Nonnull
    List<RunSummary> list() {
        return runs.list();
    }

    @GetMapping("/{id}")
    @Nonnull
    RunView get(@PathVariable @Nonnull String id) {
        return runs.get(id);
    }

    @PostMapping("/{id}/cancel")
    @Nonnull
    RunView cancel(@PathVariable @Nonnull String id) {
        return runs.cancel(id);
    }

    @GetMapping("/{id}/exchanges/{requestId}")
    @Nonnull
    RawExchange exchange(@PathVariable @Nonnull String id, @PathVariable @Nonnull String requestId) {
        return runs.exchange(id, requestId);
    }

    /**
     * {@code report.html}, served as it is: the page has no script and says so in its own policy, and the security filter answers
     * with the policy of a page that may be shown in a frame of this application and nowhere else (ADR-0031).
     */
    @GetMapping(value = "/{id}/report", produces = MediaType.TEXT_HTML_VALUE)
    @Nonnull
    ResponseEntity<String> report(@PathVariable @Nonnull String id) {
        return ResponseEntity.ok().contentType(HTML).body(runs.report(id));
    }

    @GetMapping(value = "/{id}/effective-config", produces = MediaType.TEXT_PLAIN_VALUE)
    @Nonnull
    ResponseEntity<String> effectiveConfig(@PathVariable @Nonnull String id) {
        return ResponseEntity.ok().contentType(TEXT).body(runs.effectiveConfig(id));
    }

    @GetMapping(value = "/{id}/log", produces = MediaType.TEXT_PLAIN_VALUE)
    @Nonnull
    ResponseEntity<String> log(@PathVariable @Nonnull String id) {
        return ResponseEntity.ok().contentType(TEXT).body(runs.log(id));
    }

    /**
     * The events of the run: those after {@code Last-Event-ID}, then new ones until it ends. {@code run-started},
     * {@code testscript-started}, {@code action-finished}, {@code testscript-finished}, and one of {@code run-finished},
     * {@code run-stopped}, {@code run-failed}, which ends the stream; the event id is the sequence number, the data a
     * {@link RunEvent} as JSON.
     */
    @GetMapping(value = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Nonnull
    SseEmitter events(@PathVariable @Nonnull String id,
                      @RequestHeader(name = "Last-Event-ID", required = false) @Nullable Long lastEventId) {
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
        // not-found is answered as a problem, before a stream is opened
        subscription.set(runs.subscribe(id, lastEventId == null ? 0 : lastEventId, event -> send(emitter, event)));
        return emitter;
    }

    private static void send(SseEmitter emitter, RunEvent event) {
        try {
            emitter.send(SseEmitter.event().id(String.valueOf(event.sequence())).name(event.type()).data(event,
                    MediaType.APPLICATION_JSON));
            if (event.isLast()) {
                emitter.complete();
            }
        } catch (IOException | IllegalStateException e) {
            emitter.completeWithError(e);
        }
    }
}

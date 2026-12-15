package io.github.dkruempe.kb.web;

import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.TimeUnit;

import io.github.dkruempe.kb.progress.IngestProgressTracker;
import jakarta.annotation.PreDestroy;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Server-sent progress events for the dashboard.
 *
 * <p>SSE is sufficient here: progress is one-way, text/JSON, and the browser
 * reconnects automatically. It avoids a WebSocket dependency and the extra
 * protocol/config surface while still removing the 2-second polling loop.</p>
 */
@RestController
public class ProgressStreamController {

    private final IngestProgressTracker progress;
    private final ScheduledExecutorService executor;

    public ProgressStreamController(IngestProgressTracker progress) {
        this.progress = progress;
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "kb-progress-sse");
            thread.setDaemon(true);
            return thread;
        });
    }

    @GetMapping(value = "/api/dashboard/progress/stream",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        SseEmitter emitter = new SseEmitter(0L);
        AtomicReference<ScheduledFuture<?>> task = new AtomicReference<>();
        task.set(executor.scheduleAtFixedRate(() -> send(emitter, task), 0, 1,
                TimeUnit.SECONDS));
        Runnable cancel = () -> {
            ScheduledFuture<?> current = task.get();
            if (current != null) {
                current.cancel(false);
            }
        };
        emitter.onCompletion(cancel);
        emitter.onTimeout(cancel);
        emitter.onError(error -> cancel.run());
        return emitter;
    }

    private void send(SseEmitter emitter, AtomicReference<ScheduledFuture<?>> task) {
        try {
            IngestProgressTracker.Snapshot snapshot = progress.snapshot();
            emitter.send(SseEmitter.event().name("progress").data(snapshot));
        } catch (IOException | IllegalStateException e) {
            // The client closed the tab or navigated away. Complete quietly:
            // completeWithError would let Spring log a broken-pipe stack trace
            // for an expected disconnect.
            ScheduledFuture<?> current = task.get();
            if (current != null) {
                current.cancel(false);
            }
            emitter.complete();
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}

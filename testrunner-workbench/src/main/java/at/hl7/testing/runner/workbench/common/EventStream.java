package at.hl7.testing.runner.workbench.common;

import jakarta.annotation.Nonnull;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongFunction;

/**
 * The events of one piece of long-running work – a run, a generation – and those who follow them (ADR-0030). The events are
 * kept, so that a subscriber that comes late or comes back gets what it missed.
 *
 * <p>A subscriber gets every event once and in order, on the thread of the {@link Dispatcher} and never while a lock is held:
 * a slow client holds back neither the work nor {@link #emit}. One that throws gets no more events.
 *
 * @param <E> the events
 */
public final class EventStream<E extends StreamEvent> {

    private final Executor dispatcher;
    private final List<E> events = new ArrayList<>();
    private final List<Subscription<E>> subscriptions = new ArrayList<>();

    /** @param dispatcher hands out the events; the streams of a service share one */
    public EventStream(@Nonnull Dispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    /** Adds an event; returns before the subscribers have it. @param event makes the event, given its sequence number */
    public void emit(@Nonnull LongFunction<E> event) {
        synchronized (this) {
            events.add(event.apply(events.size() + 1L));
        }
        dispatcher.execute(this::deliver);
    }

    /**
     * Follows the stream: the events after {@code afterSequence}, then new ones.
     *
     * @param afterSequence the last event the client has, 0 for all
     * @return what ends the subscription; closing it stops the events. After the last event it has ended by itself
     */
    @Nonnull
    public AutoCloseable subscribe(long afterSequence, @Nonnull Consumer<E> consumer) {
        Subscription<E> subscription;
        synchronized (this) {
            subscription = new Subscription<>(consumer, (int) Math.min(events.size(), Math.max(0, afterSequence)));
            subscriptions.add(subscription);
        }
        dispatcher.execute(this::deliver);
        return () -> end(subscription);
    }

    private synchronized void end(Subscription<E> subscription) {
        subscription.ended = true;
        subscriptions.remove(subscription);
    }

    /** Hands every subscriber what it has not had, in order; runs on the thread of the dispatcher only. */
    private void deliver() {
        List<Subscription<E>> current;
        synchronized (this) {
            current = List.copyOf(subscriptions);
        }
        for (Subscription<E> subscription : current) {
            E event = next(subscription);
            while (event != null) {
                try {
                    subscription.consumer.accept(event);
                    if (event.endsStream()) {
                        end(subscription);
                    }
                } catch (RuntimeException e) {
                    end(subscription); // the client is gone
                }
                event = next(subscription);
            }
        }
    }

    /** The next event of the subscription, {@code null} if it has them all or has ended. */
    private synchronized E next(Subscription<E> subscription) {
        return subscription.ended || subscription.next >= events.size() ? null : events.get(subscription.next++);
    }

    /** Fields are guarded by the stream. */
    private static final class Subscription<E> {

        private final Consumer<E> consumer;
        private int next;
        private boolean ended;

        private Subscription(Consumer<E> consumer, int next) {
            this.consumer = consumer;
            this.next = next;
        }
    }

    /** The one thread that hands out the events of the streams of a service, in order. */
    public static final class Dispatcher implements Executor, AutoCloseable {

        /** How long {@link #close} waits for the events that are left. */
        private static final long CLOSE_WAIT_SECONDS = 2;

        private final ExecutorService thread;

        public Dispatcher(@Nonnull String threadName) {
            thread = Executors.newSingleThreadExecutor(task -> {
                Thread created = new Thread(task, threadName);
                created.setDaemon(true);
                return created;
            });
        }

        @Override
        public void execute(@Nonnull Runnable task) {
            try {
                thread.execute(task);
            } catch (RejectedExecutionException e) {
                // the workbench is closing: nobody is left to tell
            }
        }

        /** Hands out what is left, for a short time, so that a client learns that the work was stopped. */
        @Override
        public void close() {
            thread.shutdown();
            try {
                thread.awaitTermination(CLOSE_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            thread.shutdownNow();
        }
    }
}

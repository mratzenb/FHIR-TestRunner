package at.hl7.testing.runner.workbench.common;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class EventStreamTest {

    private record Event(long sequence, String type) implements StreamEvent {

        @Override
        public boolean endsStream() {
            return type.equals("end");
        }
    }

    private final EventStream.Dispatcher dispatcher = new EventStream.Dispatcher("test-events");
    private final EventStream<Event> stream = new EventStream<>(dispatcher);

    @AfterEach
    void stop() {
        dispatcher.close();
    }

    @Test
    void aSubscriberGetsWhatItMissedThenWhatIsNewInOrder() {
        List<Event> all = new CopyOnWriteArrayList<>();
        List<Event> fromTwo = new CopyOnWriteArrayList<>();
        List<Event> ahead = new CopyOnWriteArrayList<>();
        emit("a");
        emit("b");
        stream.subscribe(0, all::add);
        stream.subscribe(1, fromTwo::add);
        stream.subscribe(99, ahead::add);
        emit("c");
        emit("end");

        dispatcher.close(); // hands out what is left

        assertThat(all).containsExactly(new Event(1, "a"), new Event(2, "b"), new Event(3, "c"), new Event(4, "end"));
        assertThat(fromTwo).extracting(Event::type).containsExactly("b", "c", "end");
        assertThat(ahead).extracting(Event::type).as("a number the stream does not have is its end").containsExactly("c", "end");
    }

    /** The generator, or the TestScript, must not wait for a browser. */
    @Test
    void aSlowSubscriberDoesNotHoldTheWorkBack() throws Exception {
        CountDownLatch received = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<Event> events = new CopyOnWriteArrayList<>();
        stream.subscribe(0, event -> {
            received.countDown();
            await(release);
            events.add(event);
        });
        emit("a");
        await(received);

        emit("b"); // returns although the subscriber is still busy with the first event
        assertThat(events).isEmpty();
        release.countDown();
        dispatcher.close();

        assertThat(events).extracting(Event::type).containsExactly("a", "b");
    }

    @Test
    void oneThatThrowsOrIsClosedGetsNoMoreAndTheOthersDo() throws Exception {
        List<String> gone = new ArrayList<>();
        List<String> closed = new CopyOnWriteArrayList<>();
        List<String> there = new CopyOnWriteArrayList<>();
        CountDownLatch first = new CountDownLatch(1);
        stream.subscribe(0, event -> {
            gone.add(event.type());
            throw new IllegalStateException("the connection is closed");
        });
        AutoCloseable subscription = stream.subscribe(0, event -> closed.add(event.type()));
        stream.subscribe(0, event -> {
            there.add(event.type());
            first.countDown();
        });
        emit("a");
        await(first);
        subscription.close();
        emit("b");

        dispatcher.close();

        assertThat(gone).containsExactly("a");
        assertThat(closed).containsExactly("a");
        assertThat(there).containsExactly("a", "b");
    }

    private void emit(String type) {
        stream.emit(sequence -> new Event(sequence, type));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}

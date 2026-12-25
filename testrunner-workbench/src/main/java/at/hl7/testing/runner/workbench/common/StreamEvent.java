package at.hl7.testing.runner.workbench.common;

import jakarta.annotation.Nonnull;

/** An event of an {@link EventStream}. */
public interface StreamEvent {

    /** 1, 2, … within the stream: the event id, so that a client that reconnects asks for what it missed. */
    long sequence();

    /** What happened, e.g. {@code run-started}. */
    @Nonnull
    String type();

    /** Whether the stream ends with this event. */
    boolean endsStream();
}

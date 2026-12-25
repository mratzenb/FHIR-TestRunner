package at.hl7.testing.runner.core.ig;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StallLimitedStreamTest {

    /** A large package over a slow line may take longer than the limit, as long as something arrives. */
    @Test
    void aSlowDownloadThatGoesOnIsNotEnded() throws Exception {
        InputStream slow = new ByteArrayInputStream("0123456789".getBytes()) {
            @Override
            public synchronized int read(byte[] buffer, int offset, int length) {
                LockSupport.parkNanos(Duration.ofMillis(120).toNanos());
                return super.read(buffer, offset, 1);
            }
        };

        try (InputStream limited = new StallLimitedStream(slow, Duration.ofSeconds(1))) {
            assertThat(new String(limited.readAllBytes())).as("ten reads, 1.2 s in all").isEqualTo("0123456789");
        }
    }

    @Test
    void aDownloadThatStallsEndsAndIsClosed() {
        CountDownLatch closed = new CountDownLatch(1);
        InputStream stalled = new InputStream() {
            @Override
            public int read() throws IOException {
                try {
                    closed.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                return -1;
            }

            @Override
            public void close() {
                closed.countDown();
            }
        };

        assertThatThrownBy(() -> new StallLimitedStream(stalled, Duration.ofMillis(200)).read())
                .isInstanceOf(HttpTimeoutException.class).hasMessage("nothing received for 0.2s");
        assertThat(closed.getCount()).isZero();
    }

    @Test
    void aFailureOfTheDownloadKeepsItsType() {
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new EOFException("connection reset");
            }
        };

        assertThatThrownBy(() -> new StallLimitedStream(broken, Duration.ofSeconds(5)).read())
                .isInstanceOf(EOFException.class).hasMessage("connection reset");
    }
}

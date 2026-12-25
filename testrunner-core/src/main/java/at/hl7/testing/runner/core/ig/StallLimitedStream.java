package at.hl7.testing.runner.core.ig;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A download that ends with a {@link HttpTimeoutException} if nothing arrives for a time. There is no limit on the whole
 * download, unlike for a request to a FHIR server ({@code TimeLimitedHttp}): a large package over a slow line takes as long as
 * it takes, but one that stalls would hold the start of a run forever.
 *
 * <p>A read of the JDK's response stream cannot be given a limit, so each one runs on a virtual thread that is waited for.
 */
final class StallLimitedStream extends FilterInputStream {

    private static final Logger log = LoggerFactory.getLogger(StallLimitedStream.class);

    private final Duration limit;

    /** @param limit the longest time without a byte */
    StallLimitedStream(InputStream download, Duration limit) {
        super(download);
        this.limit = limit;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        FutureTask<Integer> read = new FutureTask<>(() -> in.read(buffer, offset, length));
        Thread.ofVirtual().name("package-download").start(read);
        try {
            return read.get(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            giveUp();
            throw new HttpTimeoutException("nothing received for " + limit.toString().substring(2).toLowerCase(Locale.ROOT));
        } catch (InterruptedException e) {
            giveUp();
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted");
        } catch (ExecutionException e) {
            switch (e.getCause()) {
                case IOException failure -> throw failure;
                case RuntimeException failure -> throw failure;
                case Error failure -> throw failure;
                case null, default -> throw new IOException(e.getCause());
            }
        }
    }

    /** Reads what is skipped, so that the limit holds here too. */
    @Override
    public long skip(long count) throws IOException {
        if (count <= 0) {
            return 0;
        }
        byte[] skipped = new byte[(int) Math.min(count, 8192)];
        return Math.max(0, read(skipped, 0, skipped.length));
    }

    /** Closes the response, which ends the read that is still waiting, and the connection with it. */
    private void giveUp() {
        try {
            in.close();
        } catch (IOException e) {
            log.debug("Closing a download that stalled failed: {}", e.toString());
        }
    }
}

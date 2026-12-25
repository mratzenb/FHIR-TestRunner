package at.hl7.testing.runner.core.http;

import jakarta.annotation.Nonnull;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sends a request with a time limit on the whole exchange. {@link HttpRequest#timeout()} only limits the wait for the
 * headers of the response: a server that stalls in the middle of the body would hold the caller forever, and since the
 * limits of a run are checked between actions, the run as well (docs/adr/0013-run-control.md).
 */
public final class TimeLimitedHttp {

    private TimeLimitedHttp() {
    }

    /**
     * Sends {@code request} and waits for the complete response, including redirects that are followed.
     *
     * @param handler reads the body into memory; one that hands out a stream is complete before the body is
     * @param limit   from sending the request to the last byte of the body; once it has passed, the exchange is
     *                cancelled and its connection given up
     * @throws HttpTimeoutException if the response is not complete within {@code limit}
     * @throws IOException          if the exchange fails, as {@link HttpClient#send} throws it
     * @throws InterruptedException if the thread is interrupted; the exchange is cancelled
     */
    @Nonnull
    public static <T> HttpResponse<T> send(@Nonnull HttpClient client, @Nonnull HttpRequest request,
                                           @Nonnull HttpResponse.BodyHandler<T> handler, @Nonnull Duration limit)
            throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<T>> exchange = client.sendAsync(request, handler);
        try {
            return exchange.get(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            exchange.cancel(true);
            throw new HttpTimeoutException("no complete response within "
                    + limit.toString().substring(2).toLowerCase(Locale.ROOT));
        } catch (InterruptedException e) {
            exchange.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            switch (e.getCause()) {
                case IOException failure -> throw failure;
                case RuntimeException failure -> throw failure;
                case Error failure -> throw failure;
                case null, default -> throw new IOException(e.getCause());
            }
        }
    }
}

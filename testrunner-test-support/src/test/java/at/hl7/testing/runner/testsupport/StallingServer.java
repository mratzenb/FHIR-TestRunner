package at.hl7.testing.runner.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A server on {@code 127.0.0.1} that answers every request with {@code 200} and the start of a body, and then stalls: the
 * headers promise more bytes than ever arrive. For time limits that must cover the whole response, not only the wait for
 * its headers. A socket and no HTTP server, which would complete or abort the response itself.
 */
public final class StallingServer implements AutoCloseable {

    private static final byte[] ANSWER = """
            HTTP/1.1 200 OK\r
            Content-Type: application/fhir+json\r
            Content-Length: 500\r
            \r
            {"resourceType":""".getBytes(StandardCharsets.UTF_8);

    private final ServerSocket socket;
    private final List<Socket> clients = new CopyOnWriteArrayList<>();
    private final CountDownLatch disconnected = new CountDownLatch(1);

    private StallingServer(ServerSocket socket) {
        this.socket = socket;
    }

    public static StallingServer start() {
        try {
            StallingServer server = new StallingServer(new ServerSocket(0, 50, InetAddress.getLoopbackAddress()));
            Thread.ofPlatform().daemon().name("stalling-server").start(server::accept);
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public URI url() {
        return URI.create("http://127.0.0.1:" + socket.getLocalPort());
    }

    /** Whether a client that was sent the start of an answer closes its connection within {@code limit}. */
    public boolean clientDisconnects(Duration limit) throws InterruptedException {
        return disconnected.await(limit.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void accept() {
        while (!socket.isClosed()) {
            try {
                Socket client = socket.accept();
                clients.add(client);
                Thread.ofPlatform().daemon().name("stalling-server-client").start(() -> stall(client));
            } catch (IOException e) {
                return; // closed
            }
        }
    }

    private void stall(Socket client) {
        try (client) {
            InputStream in = client.getInputStream();
            byte[] buffer = new byte[8192];
            if (in.read(buffer) < 0) {
                return; // only looked whether something listens here
            }
            client.getOutputStream().write(ANSWER);
            client.getOutputStream().flush();
            while (in.read(buffer) >= 0) {
                // the rest of the request; then nothing until the client gives up
            }
        } catch (IOException e) {
            // reset by the client, or closed
        }
        disconnected.countDown();
    }

    @Override
    public void close() {
        try {
            socket.close();
            for (Socket client : clients) {
                client.close();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

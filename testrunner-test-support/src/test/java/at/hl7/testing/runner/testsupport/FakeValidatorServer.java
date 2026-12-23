package at.hl7.testing.runner.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * A validator server that is <em>already running</em>, as a person or a container starts one:
 * {@code validator_cli.jar server <port> <engine arguments>}, here the fake of {@link FakeValidatorJar}, a process of
 * its own on a free port of {@code 127.0.0.1}. The code under test does not start it and must not stop it; for testing
 * the attach mode ({@code testrunner.validation.mode=attach}).
 *
 * <p>The fake validates like {@link FakeValidatorJar} describes: markers in the resource decide. Every start and
 * every validation is written to {@link #log()}.
 */
public final class FakeValidatorServer implements AutoCloseable {

    private final Process process;
    private final URI url;
    private final Path log;

    private FakeValidatorServer(Process process, URI url, Path log) {
        this.process = process;
        this.url = url;
        this.log = log;
    }

    /**
     * Starts the server and waits until it accepts connections.
     *
     * @param folder          where the fake jar and its log are written
     * @param engineArguments what a real validator would be started with, e.g. {@code -version 4.0 -ig pkg#1.0.0}; the
     *                        fake only logs them
     */
    public static FakeValidatorServer start(Path folder, String... engineArguments) {
        Path jar = FakeValidatorJar.create(folder);
        Path log = folder.resolve("fake-validator-server.log");
        int port = freePort();
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-DFAKE_VALIDATOR_LOG=" + log, "-jar", jar.toString(), "server", String.valueOf(port)));
        command.addAll(List.of(engineArguments));
        Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        FakeValidatorServer server = new FakeValidatorServer(process, URI.create("http://127.0.0.1:" + port), log);
        try {
            server.awaitReady(port);
        } catch (RuntimeException e) {
            server.close();
            throw e;
        }
        return server;
    }

    /** The base URL, e.g. {@code http://127.0.0.1:41234}. */
    public URI url() {
        return url;
    }

    /** Whether the process is still running. */
    public boolean isRunning() {
        return process.isAlive();
    }

    /** One line per start ({@code start <arguments>}), validation ({@code validate <profile> <content type>}) and stop. */
    public List<String> log() {
        try {
            return Files.exists(log) ? Files.readAllLines(log) : List.of();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The validations so far, as {@code validate <profile> <content type>}. */
    public List<String> validations() {
        return log().stream().filter(line -> line.startsWith("validate")).toList();
    }

    /** Ends the process, like a person stopping their validator. */
    @Override
    public void close() {
        process.destroy();
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    private void awaitReady(int port) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            if (!process.isAlive()) {
                throw new IllegalStateException("The fake validator server ended with exit code " + process.exitValue());
            }
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", port), 250);
                return;
            } catch (IOException notYet) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("The fake validator server did not accept connections within 30 s");
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

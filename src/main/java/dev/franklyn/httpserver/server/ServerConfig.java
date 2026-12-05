package dev.franklyn.httpserver.server;

import java.time.Duration;

/**
 * Settings shared by every server implementation.
 *
 * @param port           port to bind, 0 for any free port
 * @param threads        worker threads (pool mode only)
 * @param idleTimeout    how long a kept-alive connection may wait for its next request
 * @param readTimeout    how long a whole request may take to arrive once started
 * @param maxConnections open connections beyond this are answered with 503
 * @param shutdownGrace  how long {@code stop()} waits for in-flight requests
 */
public record ServerConfig(int port, int threads, Duration idleTimeout, Duration readTimeout,
                           int maxConnections, Duration shutdownGrace) {

    public static ServerConfig defaults() {
        return new ServerConfig(8080, 200, Duration.ofSeconds(5), Duration.ofSeconds(10),
                10_000, Duration.ofSeconds(5));
    }

    public ServerConfig withPort(int value) {
        return new ServerConfig(value, threads, idleTimeout, readTimeout, maxConnections, shutdownGrace);
    }

    public ServerConfig withThreads(int value) {
        return new ServerConfig(port, value, idleTimeout, readTimeout, maxConnections, shutdownGrace);
    }

    public ServerConfig withTimeouts(Duration idle, Duration read) {
        return new ServerConfig(port, threads, idle, read, maxConnections, shutdownGrace);
    }

    public ServerConfig withMaxConnections(int value) {
        return new ServerConfig(port, threads, idleTimeout, readTimeout, value, shutdownGrace);
    }

    public ServerConfig withShutdownGrace(Duration value) {
        return new ServerConfig(port, threads, idleTimeout, readTimeout, maxConnections, value);
    }
}

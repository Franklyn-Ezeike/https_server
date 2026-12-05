package dev.franklyn.httpserver.server;

import java.time.Duration;

/**
 * Settings shared by every server implementation.
 *
 * @param port        port to bind, 0 for any free port
 * @param threads     worker threads (pool mode only)
 * @param idleTimeout how long a kept-alive connection may wait for its next request
 * @param readTimeout how long a whole request may take to arrive once started
 */
public record ServerConfig(int port, int threads, Duration idleTimeout, Duration readTimeout) {

    public static ServerConfig defaults() {
        return new ServerConfig(8080, 200, Duration.ofSeconds(5), Duration.ofSeconds(10));
    }

    public ServerConfig withPort(int newPort) {
        return new ServerConfig(newPort, threads, idleTimeout, readTimeout);
    }

    public ServerConfig withThreads(int newThreads) {
        return new ServerConfig(port, newThreads, idleTimeout, readTimeout);
    }

    public ServerConfig withTimeouts(Duration idle, Duration read) {
        return new ServerConfig(port, threads, idle, read);
    }
}

package dev.franklyn.httpserver.server;

import java.io.IOException;

/** A server that can be started once and stopped. */
public interface Server {
    /** Binds the port and starts serving in background threads. */
    void start() throws IOException;

    void stop();

    /** The bound port; useful when started on port 0. */
    int port();
}

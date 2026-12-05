package dev.franklyn.httpserver.server;

import dev.franklyn.httpserver.http.HttpStatus;
import dev.franklyn.httpserver.routing.Handler;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Blocking I/O: one accept thread and a fixed pool, one worker per open connection. */
public final class PoolServer implements Server {
    static final int BACKLOG = 1024;

    private final ServerConfig config;
    private final RequestProcessor processor;
    /** Admitted connections, both running and queued for a worker. */
    private final Set<PoolConnection> connections = ConcurrentHashMap.newKeySet();
    private ServerSocket serverSocket;
    private ExecutorService workers;
    private Thread acceptor;

    public PoolServer(ServerConfig config, Handler handler, AccessLog log) {
        this.config = config;
        this.processor = new RequestProcessor(handler, log);
    }

    @Override
    public void start() throws IOException {
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(config.port()), BACKLOG);
        workers = Executors.newFixedThreadPool(config.threads());
        acceptor = new Thread(this::acceptLoop, "http-accept");
        acceptor.start();
    }

    /** Stops accepting, lets in-flight requests finish, then forces the rest closed. */
    @Override
    public synchronized void stop() {
        if (workers.isShutdown()) {
            return;
        }
        try {
            serverSocket.close();
        } catch (IOException e) {
            System.err.println("closing listener failed: " + e);
        }
        try {
            // Once the acceptor has exited, no connection can be added behind our back.
            acceptor.join();
            connections.forEach(PoolConnection::stop);
            workers.shutdown();
            if (!workers.awaitTermination(config.shutdownGrace().toMillis(), TimeUnit.MILLISECONDS)) {
                connections.forEach(PoolConnection::abort);
                workers.shutdownNow();
            }
        } catch (InterruptedException e) {
            connections.forEach(PoolConnection::abort);
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public int port() {
        return serverSocket.getLocalPort();
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                dispatch(serverSocket.accept());
            } catch (IOException e) {
                if (!serverSocket.isClosed()) {
                    System.err.println("accept failed: " + e);
                    pause();
                }
            }
        }
    }

    private void dispatch(Socket socket) {
        PoolConnection connection = new PoolConnection(socket, config, processor);
        if (connections.size() >= config.maxConnections()) {
            // All workers may be busy, and the acceptor must not block.
            Thread.ofVirtual().start(() -> connection.refuse(HttpStatus.SERVICE_UNAVAILABLE));
            return;
        }
        connections.add(connection);
        workers.execute(() -> {
            try {
                connection.run();
            } finally {
                connections.remove(connection);
            }
        });
    }

    /** Avoids a busy loop when accept keeps failing, e.g. out of file descriptors. */
    private static void pause() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

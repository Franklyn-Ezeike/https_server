package dev.franklyn.httpserver.server;

import dev.franklyn.httpserver.routing.Handler;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/** Blocking I/O: one accept thread and a fixed pool, one worker per open connection. */
public final class PoolServer implements Server {
    static final int BACKLOG = 1024;

    private final ServerConfig config;
    private final RequestProcessor processor;
    private final Set<Socket> open = ConcurrentHashMap.newKeySet();
    private ServerSocket serverSocket;
    private ExecutorService workers;

    public PoolServer(ServerConfig config, Handler handler) {
        this.config = config;
        this.processor = new RequestProcessor(handler);
    }

    @Override
    public void start() throws IOException {
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(config.port()), BACKLOG);
        workers = Executors.newFixedThreadPool(config.threads());
        new Thread(this::acceptLoop, "http-accept").start();
    }

    @Override
    public void stop() {
        closeQuietly(serverSocket);
        workers.shutdownNow();
        open.forEach(PoolServer::closeQuietly);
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
        open.add(socket);
        PoolConnection connection = new PoolConnection(socket, config, processor);
        try {
            workers.execute(() -> {
                try {
                    connection.run();
                } finally {
                    open.remove(socket);
                }
            });
        } catch (RejectedExecutionException e) {
            open.remove(socket);
            closeQuietly(socket);
        }
    }

    /** Avoids a busy loop when accept keeps failing, e.g. out of file descriptors. */
    private static void pause() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void closeQuietly(AutoCloseable resource) {
        try {
            resource.close();
        } catch (Exception e) {
            // Closing is best effort.
        }
    }
}

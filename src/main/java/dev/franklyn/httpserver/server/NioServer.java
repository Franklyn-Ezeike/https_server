package dev.franklyn.httpserver.server;

import dev.franklyn.httpserver.routing.Handler;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Non-blocking I/O: one thread runs a single event loop for all connections. Handlers run on that
 * thread, so a slow handler delays every connection.
 */
public final class NioServer implements Server {
    private static final long TICK_MILLIS = 50;

    private final ServerConfig config;
    private final RequestProcessor processor;
    private final ByteBuffer scratch = ByteBuffer.allocate(8192);
    // Owned by the event loop thread.
    private final Set<NioConnection> connections = new HashSet<>();
    private final Set<NioConnection> refused = new HashSet<>();

    private volatile boolean stopRequested;
    private Selector selector;
    private ServerSocketChannel listener;
    private SelectionKey acceptKey;
    private Thread loop;
    private int port;

    public NioServer(ServerConfig config, Handler handler, AccessLog log) {
        this.config = config;
        this.processor = new RequestProcessor(handler, log);
    }

    @Override
    public void start() throws IOException {
        selector = Selector.open();
        listener = ServerSocketChannel.open();
        listener.setOption(StandardSocketOptions.SO_REUSEADDR, true);
        listener.bind(new InetSocketAddress(config.port()), PoolServer.BACKLOG);
        listener.configureBlocking(false);
        acceptKey = listener.register(selector, SelectionKey.OP_ACCEPT);
        port = ((InetSocketAddress) listener.getLocalAddress()).getPort();
        loop = new Thread(this::run, "http-nio");
        loop.start();
    }

    @Override
    public synchronized void stop() {
        stopRequested = true;
        selector.wakeup();
        try {
            loop.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public int port() {
        return port;
    }

    private void run() {
        boolean draining = false;
        long drainDeadline = 0;
        long nextSweep = System.nanoTime();
        try (Selector open = selector; ServerSocketChannel server = listener) {
            while (true) {
                open.select(this::dispatch, TICK_MILLIS);
                long now = System.nanoTime();
                if (stopRequested && !draining) {
                    draining = true;
                    drainDeadline = now + config.shutdownGrace().toNanos();
                    server.close();
                    snapshot().forEach(NioConnection::closeIfIdle);
                }
                // Checking every deadline costs O(connections), so not on every wake-up.
                if (now - nextSweep >= 0) {
                    nextSweep = now + TICK_MILLIS * 1_000_000;
                    expire(now);
                    if (acceptKey.isValid()) {
                        acceptKey.interestOps(SelectionKey.OP_ACCEPT);
                    }
                }
                if (draining && (connections.isEmpty() && refused.isEmpty() || now - drainDeadline >= 0)) {
                    return;
                }
            }
        } catch (IOException e) {
            System.err.println("event loop failed: " + e);
        } finally {
            snapshot().forEach(NioConnection::close);
        }
    }

    private void dispatch(SelectionKey key) {
        if (!key.isValid()) {
            return;
        }
        if (key.isAcceptable()) {
            accept();
            return;
        }
        NioConnection connection = (NioConnection) key.attachment();
        guard(connection, () -> {
            if (key.isReadable()) {
                connection.onReadable(scratch);
            } else if (key.isWritable()) {
                connection.onWritable();
            }
        });
    }

    private void accept() {
        try {
            SocketChannel channel;
            while ((channel = listener.accept()) != null) {
                register(channel);
            }
        } catch (IOException e) {
            System.err.println("accept failed: " + e);
            // Pause until the next sweep instead of spinning, e.g. when out of file descriptors.
            if (acceptKey.isValid()) {
                acceptKey.interestOps(0);
            }
        }
    }

    private void register(SocketChannel channel) throws IOException {
        try {
            channel.configureBlocking(false);
            channel.setOption(StandardSocketOptions.TCP_NODELAY, true);
            SelectionKey key = channel.register(selector, SelectionKey.OP_READ);
            boolean admitted = connections.size() < config.maxConnections();
            Set<NioConnection> group = admitted ? connections : refused;
            NioConnection connection =
                    new NioConnection(key, config, processor, () -> stopRequested, group::remove);
            key.attach(connection);
            group.add(connection);
            if (!admitted) {
                guard(connection, connection::refuse);
            }
        } catch (IOException e) {
            channel.close();
            throw e;
        }
    }

    private void expire(long now) {
        for (NioConnection connection : snapshot()) {
            if (connection.expired(now)) {
                guard(connection, connection::onTimeout);
            }
        }
    }

    private List<NioConnection> snapshot() {
        List<NioConnection> all = new ArrayList<>(connections);
        all.addAll(refused);
        return all;
    }

    private interface IoAction {
        void run() throws IOException;
    }

    /** A failure on one connection closes that connection and nothing else. */
    private static void guard(NioConnection connection, IoAction action) {
        try {
            action.run();
        } catch (IOException e) {
            connection.close();
        } catch (RuntimeException e) {
            System.err.println("connection failed: " + e);
            connection.close();
        }
    }
}

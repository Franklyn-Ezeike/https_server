package dev.franklyn.httpserver.server;

import dev.franklyn.httpserver.http.HttpRequest;
import dev.franklyn.httpserver.http.HttpStatus;
import dev.franklyn.httpserver.http.ParseException;
import dev.franklyn.httpserver.http.RequestParser;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.time.Duration;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * State of one non-blocking connection. Used only by the event loop thread.
 *
 * <p>It is in one of three states: reading (OP_READ), writing a reply (OP_WRITE, and reading is
 * paused so a client that does not read cannot make us buffer more), or lingering before close.
 */
final class NioConnection {
    private static final Duration LINGER = Duration.ofSeconds(1);

    private final SocketChannel channel;
    private final SelectionKey key;
    private final ServerConfig config;
    private final RequestProcessor processor;
    private final BooleanSupplier stopping;
    private final Consumer<NioConnection> onClose;
    private final RequestParser parser = new RequestParser();

    private ByteBuffer pending;
    private boolean closeAfterWrite;
    private boolean lingerBeforeClose;
    private boolean lingering;
    private boolean receivingRequest;
    private long deadline;

    NioConnection(SelectionKey key, ServerConfig config, RequestProcessor processor,
                  BooleanSupplier stopping, Consumer<NioConnection> onClose) {
        this.key = key;
        this.channel = (SocketChannel) key.channel();
        this.config = config;
        this.processor = processor;
        this.stopping = stopping;
        this.onClose = onClose;
        expireAfter(config.idleTimeout());
    }

    void onReadable(ByteBuffer scratch) throws IOException {
        scratch.clear();
        int read = channel.read(scratch);
        if (read < 0) {
            close();
        } else if (read > 0 && !lingering) {
            parser.feed(scratch.flip());
            advance();
        }
    }

    void onWritable() throws IOException {
        flush();
        advance();
    }

    /** Sends 503 without reading a request. */
    void refuse() throws IOException {
        rejectWith(HttpStatus.SERVICE_UNAVAILABLE);
    }

    boolean expired(long now) {
        return now - deadline >= 0;
    }

    void onTimeout() throws IOException {
        if (!lingering && pending == null && receivingRequest) {
            rejectWith(HttpStatus.REQUEST_TIMEOUT);
        } else {
            close();
        }
    }

    /** Called once on shutdown: closes if nothing is in flight. */
    void closeIfIdle() {
        if (!lingering && pending == null && !parser.hasPartialRequest()) {
            close();
        }
    }

    void close() {
        if (!channel.isOpen()) {
            return;
        }
        try {
            channel.close();
        } catch (IOException e) {
            System.err.println("close failed: " + e);
        }
        onClose.accept(this);
    }

    /** Answers buffered requests, one at a time, until blocked on input or output. */
    private void advance() throws IOException {
        while (channel.isOpen() && pending == null && !lingering) {
            Optional<HttpRequest> request;
            try {
                request = parser.poll();
            } catch (ParseException e) {
                rejectWith(e.status());
                return;
            }
            if (request.isEmpty()) {
                awaitInput();
                return;
            }
            receivingRequest = false;
            startReply(processor.process(request.get(), stopping));
        }
    }

    private void awaitInput() {
        if (!parser.hasPartialRequest()) {
            if (stopping.getAsBoolean()) {
                close();
                return;
            }
            receivingRequest = false;
            expireAfter(config.idleTimeout());
        } else if (!receivingRequest) {
            // Set once per request, so trickled bytes cannot extend it.
            receivingRequest = true;
            expireAfter(config.readTimeout());
        }
    }

    private void rejectWith(HttpStatus status) throws IOException {
        lingerBeforeClose = true;
        startReply(processor.failure(status));
    }

    private void startReply(Reply reply) throws IOException {
        pending = ByteBuffer.wrap(reply.bytes());
        closeAfterWrite = !reply.keepAlive();
        expireAfter(config.readTimeout());
        flush();
    }

    /** Writes what the socket will take; asks for OP_WRITE only if something is left over. */
    private void flush() throws IOException {
        if (channel.write(pending) > 0) {
            expireAfter(config.readTimeout());
        }
        if (pending.hasRemaining()) {
            key.interestOps(SelectionKey.OP_WRITE);
            return;
        }
        pending = null;
        if (closeAfterWrite && !lingerBeforeClose) {
            close();
            return;
        }
        if (closeAfterWrite) {
            // Discard further input for a while so a TCP reset cannot destroy the reply.
            channel.shutdownOutput();
            lingering = true;
            expireAfter(LINGER);
        }
        key.interestOps(SelectionKey.OP_READ);
    }

    private void expireAfter(Duration duration) {
        deadline = System.nanoTime() + duration.toNanos();
    }
}

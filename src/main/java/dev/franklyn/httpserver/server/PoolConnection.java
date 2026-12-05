package dev.franklyn.httpserver.server;

import dev.franklyn.httpserver.http.HttpRequest;
import dev.franklyn.httpserver.http.HttpStatus;
import dev.franklyn.httpserver.http.ParseException;
import dev.franklyn.httpserver.http.RequestParser;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.util.Optional;

/** Serves all requests of one connection on one blocking worker thread. */
final class PoolConnection implements Runnable {
    private static final long LINGER_NANOS = 1_000_000_000L;

    private final Socket socket;
    private final ServerConfig config;
    private final RequestProcessor processor;
    private final RequestParser parser = new RequestParser();
    private final byte[] chunk = new byte[8192];
    private boolean timedOut;

    PoolConnection(Socket socket, ServerConfig config, RequestProcessor processor) {
        this.socket = socket;
        this.config = config;
        this.processor = processor;
    }

    @Override
    public void run() {
        try (socket) {
            socket.setTcpNoDelay(true);
            serve();
        } catch (IOException e) {
            // The client went away; there is nobody left to tell.
        }
    }

    private void serve() throws IOException {
        long requestStart = 0;
        while (true) {
            Optional<HttpRequest> request;
            try {
                request = parser.poll();
            } catch (ParseException e) {
                reject(e.status());
                return;
            }
            if (request.isPresent()) {
                if (!send(processor.process(request.get()))) {
                    return;
                }
                requestStart = 0;
                continue;
            }
            boolean partial = parser.hasPartialRequest();
            if (partial && requestStart == 0) {
                requestStart = System.nanoTime();
            }
            // SO_TIMEOUT limits one read; a deadline also stops a client that trickles bytes.
            long timeout = partial
                    ? config.readTimeout().toMillis() - (System.nanoTime() - requestStart) / 1_000_000
                    : config.idleTimeout().toMillis();
            if (!receive(timeout)) {
                if (partial && timedOut) {
                    reject(HttpStatus.REQUEST_TIMEOUT);
                }
                return;
            }
        }
    }

    /** Reads once into the parser; false on end of stream or timeout. */
    private boolean receive(long timeoutMillis) throws IOException {
        if (timeoutMillis <= 0) {
            timedOut = true;
            return false;
        }
        socket.setSoTimeout((int) timeoutMillis);
        try {
            InputStream in = socket.getInputStream();
            int read = in.read(chunk);
            if (read < 0) {
                return false;
            }
            parser.feed(ByteBuffer.wrap(chunk, 0, read));
            return true;
        } catch (SocketTimeoutException e) {
            timedOut = true;
            return false;
        }
    }

    private boolean send(Reply reply) throws IOException {
        socket.getOutputStream().write(reply.bytes());
        return reply.keepAlive();
    }

    private void reject(HttpStatus status) throws IOException {
        send(processor.failure(status));
        lingeringClose();
    }

    /**
     * Closing with unread input makes TCP send a reset, which can destroy the response before the
     * client reads it. So: finish our side, then discard input for a bounded time.
     */
    private void lingeringClose() throws IOException {
        socket.shutdownOutput();
        socket.setSoTimeout(200);
        long deadline = System.nanoTime() + LINGER_NANOS;
        try {
            while (System.nanoTime() < deadline && socket.getInputStream().read(chunk) >= 0) {
                // discard
            }
        } catch (SocketTimeoutException e) {
            // Nothing more is coming.
        }
    }
}

package dev.franklyn.httpserver.server;

import dev.franklyn.httpserver.http.HttpRequest;
import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.ParseException;
import dev.franklyn.httpserver.http.RequestParser;
import dev.franklyn.httpserver.routing.Handler;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.Optional;

/** Serves one connection at a time, one request per connection. */
public final class SingleThreadServer implements Server {
    private final int requestedPort;
    private final Handler handler;
    private ServerSocket serverSocket;

    public SingleThreadServer(int port, Handler handler) {
        this.requestedPort = port;
        this.handler = handler;
    }

    @Override
    public void start() throws IOException {
        serverSocket = new ServerSocket(requestedPort);
        new Thread(this::acceptLoop, "http-single").start();
    }

    @Override
    public void stop() {
        try {
            serverSocket.close();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public int port() {
        return serverSocket.getLocalPort();
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try (Socket socket = serverSocket.accept()) {
                socket.setSoTimeout(5_000);
                serve(socket);
            } catch (IOException e) {
                // A broken client must not stop the server; a closed server socket ends the loop.
            }
        }
    }

    private void serve(Socket socket) throws IOException {
        RequestParser parser = new RequestParser();
        InputStream in = socket.getInputStream();
        byte[] chunk = new byte[4096];
        int read;
        while ((read = in.read(chunk)) != -1) {
            parser.feed(ByteBuffer.wrap(chunk, 0, read));
            try {
                Optional<HttpRequest> request = parser.poll();
                if (request.isPresent()) {
                    boolean head = request.get().method().equals("HEAD");
                    send(socket, handler.handle(request.get()), !head);
                    return;
                }
            } catch (ParseException e) {
                send(socket, HttpResponse.error(e.status()), true);
                return;
            }
        }
    }

    private void send(Socket socket, HttpResponse response, boolean includeBody) throws IOException {
        socket.getOutputStream().write(response.withHeader("Connection", "close").toBytes(includeBody));
    }
}

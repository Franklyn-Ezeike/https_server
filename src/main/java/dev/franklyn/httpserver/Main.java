package dev.franklyn.httpserver;

import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.HttpStatus;
import dev.franklyn.httpserver.server.Server;
import dev.franklyn.httpserver.server.SingleThreadServer;
import java.io.IOException;

/** Command-line entry point. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws IOException {
        Server server = new SingleThreadServer(8080,
                request -> HttpResponse.status(HttpStatus.OK).text("hello\n").build());
        server.start();
        System.out.println("listening on port " + server.port());
    }
}

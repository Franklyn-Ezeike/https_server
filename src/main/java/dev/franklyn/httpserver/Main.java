package dev.franklyn.httpserver;

import dev.franklyn.httpserver.handlers.BuiltinHandlers;
import dev.franklyn.httpserver.handlers.StaticFileHandler;
import dev.franklyn.httpserver.routing.Router;
import dev.franklyn.httpserver.server.Server;
import java.io.IOException;

/** Command-line entry point. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws IOException {
        CliOptions options;
        try {
            options = CliOptions.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage() + "\n" + CliOptions.USAGE);
            System.exit(2);
            return;
        }
        Router router = BuiltinHandlers.register(new Router());
        if (options.root().isPresent()) {
            router.fallback(new StaticFileHandler(options.root().get()));
        }
        Server server = options.mode().create(options.config(), router);
        server.start();
        System.out.println("listening on port " + server.port() + " mode=" + options.mode());
    }
}

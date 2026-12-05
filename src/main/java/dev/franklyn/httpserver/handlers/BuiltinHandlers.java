package dev.franklyn.httpserver.handlers;

import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.HttpStatus;
import dev.franklyn.httpserver.routing.Router;
import java.nio.charset.StandardCharsets;

/** The routes every instance of the server offers. */
public final class BuiltinHandlers {
    private static final HttpResponse HEALTH = HttpResponse.status(HttpStatus.OK)
            .header("Content-Type", "application/json")
            .body("{\"status\":\"ok\"}".getBytes(StandardCharsets.UTF_8))
            .build();

    private BuiltinHandlers() {
    }

    public static Router register(Router router) {
        return router
                .add("GET", "/health", request -> HEALTH)
                .add("POST", "/echo", request -> HttpResponse.status(HttpStatus.OK)
                        .header("Content-Type",
                                request.header("Content-Type").orElse("application/octet-stream"))
                        .header("X-Content-Type-Options", "nosniff")
                        .body(request.body())
                        .build());
    }
}

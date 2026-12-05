package dev.franklyn.httpserver.server;

import dev.franklyn.httpserver.http.HttpRequest;
import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.HttpStatus;
import dev.franklyn.httpserver.routing.Handler;
import java.util.function.BooleanSupplier;

/** The protocol behaviour common to all concurrency models: request in, reply bytes out. */
final class RequestProcessor {
    private final Handler handler;
    private final AccessLog log;

    RequestProcessor(Handler handler, AccessLog log) {
        this.handler = handler;
        this.log = log;
    }

    /** @param stopping asked after the handler runs; if true the connection is closed */
    Reply process(HttpRequest request, BooleanSupplier stopping) {
        long start = System.nanoTime();
        HttpResponse response = invoke(request);
        boolean keepAlive = request.wantsKeepAlive() && !stopping.getAsBoolean();
        if (!keepAlive) {
            response = response.withHeader("Connection", "close");
        } else if (request.version().equals("HTTP/1.0")) {
            response = response.withHeader("Connection", "keep-alive");
        }
        byte[] bytes = response.toBytes(!request.method().equals("HEAD"));
        log.record(request.method(), request.path(), response.status().code(), System.nanoTime() - start);
        return new Reply(bytes, keepAlive);
    }

    /** An error reply after which the connection cannot be reused. */
    Reply failure(HttpStatus status) {
        HttpResponse response = HttpResponse.error(status).withHeader("Connection", "close");
        log.record("-", "-", status.code(), 0);
        return new Reply(response.toBytes(true), false);
    }

    private HttpResponse invoke(HttpRequest request) {
        try {
            return handler.handle(request);
        } catch (RuntimeException e) {
            System.err.println("handler failed: " + e);
            return HttpResponse.error(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }
}

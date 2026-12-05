package dev.franklyn.httpserver.server;

import dev.franklyn.httpserver.http.HttpRequest;
import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.HttpStatus;
import dev.franklyn.httpserver.routing.Handler;

/** The protocol behaviour common to all concurrency models: request in, reply bytes out. */
final class RequestProcessor {
    private final Handler handler;

    RequestProcessor(Handler handler) {
        this.handler = handler;
    }

    Reply process(HttpRequest request) {
        HttpResponse response = invoke(request);
        boolean keepAlive = request.wantsKeepAlive();
        if (!keepAlive) {
            response = response.withHeader("Connection", "close");
        } else if (request.version().equals("HTTP/1.0")) {
            response = response.withHeader("Connection", "keep-alive");
        }
        return new Reply(response.toBytes(!request.method().equals("HEAD")), keepAlive);
    }

    /** An error reply after which the connection cannot be reused. */
    Reply failure(HttpStatus status) {
        HttpResponse response = HttpResponse.error(status).withHeader("Connection", "close");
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

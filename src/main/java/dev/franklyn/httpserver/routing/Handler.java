package dev.franklyn.httpserver.routing;

import dev.franklyn.httpserver.http.HttpRequest;
import dev.franklyn.httpserver.http.HttpResponse;

/** Turns a request into a response. Implementations must be thread-safe. */
@FunctionalInterface
public interface Handler {
    HttpResponse handle(HttpRequest request);
}

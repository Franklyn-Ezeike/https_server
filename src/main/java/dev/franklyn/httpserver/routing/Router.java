package dev.franklyn.httpserver.routing;

import dev.franklyn.httpserver.http.HttpRequest;
import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.HttpStatus;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Exact-match routing on method and path. HEAD is answered by the GET handler (the server omits the
 * body). Register all routes before serving; lookups are then safe from any thread.
 */
public final class Router implements Handler {
    private final Map<String, Map<String, Handler>> routes = new HashMap<>();
    private Handler fallback = request -> HttpResponse.error(HttpStatus.NOT_FOUND);

    public Router add(String method, String path, Handler handler) {
        routes.computeIfAbsent(path, key -> new TreeMap<>()).put(method, handler);
        return this;
    }

    /** Handles every path that has no route. */
    public Router fallback(Handler handler) {
        this.fallback = handler;
        return this;
    }

    @Override
    public HttpResponse handle(HttpRequest request) {
        Map<String, Handler> methods = routes.get(request.path());
        if (methods == null) {
            return fallback.handle(request);
        }
        Handler handler = methods.get(request.method());
        if (handler == null && request.method().equals("HEAD")) {
            handler = methods.get("GET");
        }
        return handler != null ? handler.handle(request) : methodNotAllowed(methods);
    }

    private static HttpResponse methodNotAllowed(Map<String, Handler> methods) {
        TreeSet<String> allowed = new TreeSet<>(methods.keySet());
        if (allowed.contains("GET")) {
            allowed.add("HEAD");
        }
        return HttpResponse.error(HttpStatus.METHOD_NOT_ALLOWED)
                .withHeader("Allow", String.join(", ", allowed));
    }
}

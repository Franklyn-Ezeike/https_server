package dev.franklyn.httpserver.http;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A fully received request.
 *
 * @param method  request method, case-sensitive
 * @param path    path without the query string, still percent-encoded
 * @param query   decoded query parameters
 * @param version "HTTP/1.1" or "HTTP/1.0"
 * @param headers header values; lookup ignores case
 * @param body    body bytes, empty when there is none
 */
public record HttpRequest(
        String method,
        String path,
        Map<String, List<String>> query,
        String version,
        Map<String, String> headers,
        byte[] body) {

    public HttpRequest {
        TreeMap<String, String> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        copy.putAll(headers);
        headers = Collections.unmodifiableMap(copy);
        query = Map.copyOf(query);
    }

    public Optional<String> header(String name) {
        return Optional.ofNullable(headers.get(name));
    }

    /** Whether the client allows the connection to be reused after this request. */
    public boolean wantsKeepAlive() {
        String connection = headers.getOrDefault("Connection", "");
        if (hasToken(connection, "close")) {
            return false;
        }
        return version.equals("HTTP/1.1") || hasToken(connection, "keep-alive");
    }

    private static boolean hasToken(String list, String token) {
        for (String part : list.split(",")) {
            if (part.strip().equalsIgnoreCase(token)) {
                return true;
            }
        }
        return false;
    }
}

package dev.franklyn.httpserver.http;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Parses a complete request head (request line and headers) that has already been delimited. */
final class HeadParser {
    private static final Pattern TOKEN = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");
    private static final Pattern VERSION = Pattern.compile("HTTP/\\d\\.\\d");

    record Head(String method, String path, Map<String, List<String>> query, String version,
                Map<String, String> headers) {
    }

    private HeadParser() {
    }

    /** @param text the head without its final blank line, lines separated by CRLF */
    static Head parse(String text) throws ParseException {
        String[] lines = text.split("\r\n", -1);
        String[] parts = lines[0].split(" ", -1);
        if (parts.length != 3 || !TOKEN.matcher(parts[0]).matches() || !VERSION.matcher(parts[2]).matches()) {
            throw bad("malformed request line");
        }
        String version = parts[2];
        if (!version.equals("HTTP/1.1") && !version.equals("HTTP/1.0")) {
            throw new ParseException(HttpStatus.VERSION_NOT_SUPPORTED, "unsupported version");
        }
        String target = parts[1];
        if (!target.startsWith("/") || target.chars().anyMatch(c -> c <= 0x20 || c >= 0x7f)) {
            throw bad("malformed request target");
        }
        int mark = target.indexOf('?');
        String path = mark < 0 ? target : target.substring(0, mark);
        Map<String, List<String>> query = mark < 0 ? Map.of() : parseQuery(target.substring(mark + 1));
        Map<String, String> headers = parseHeaders(lines);
        if (version.equals("HTTP/1.1") && !headers.containsKey("Host")) {
            throw bad("missing Host header");
        }
        return new Head(parts[0], path, query, version, headers);
    }

    private static Map<String, String> parseHeaders(String[] lines) throws ParseException {
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            // The token check also rejects "Name : value" and obsolete folded lines.
            if (colon < 1 || !TOKEN.matcher(lines[i].substring(0, colon)).matches()) {
                throw bad("malformed header");
            }
            String name = lines[i].substring(0, colon);
            String value = lines[i].substring(colon + 1);
            if (value.chars().anyMatch(c -> (c < 0x20 && c != '\t') || c == 0x7f)) {
                throw bad("control character in header value");
            }
            addHeader(headers, name, value.strip());
        }
        return headers;
    }

    private static void addHeader(Map<String, String> headers, String name, String value)
            throws ParseException {
        String previous = headers.get(name);
        if (previous == null) {
            headers.put(name, value);
        } else if (name.equalsIgnoreCase("Host")) {
            throw bad("repeated Host header");
        } else if (name.equalsIgnoreCase("Content-Length")) {
            // Disagreeing lengths are a request-smuggling vector.
            if (!previous.equals(value)) {
                throw bad("conflicting Content-Length");
            }
        } else {
            headers.put(name, previous + ", " + value);
        }
    }

    private static Map<String, List<String>> parseQuery(String raw) throws ParseException {
        Map<String, List<String>> query = new HashMap<>();
        try {
            for (String pair : raw.split("&")) {
                if (pair.isEmpty()) {
                    continue;
                }
                int equals = pair.indexOf('=');
                String name = equals < 0 ? pair : pair.substring(0, equals);
                String value = equals < 0 ? "" : pair.substring(equals + 1);
                query.computeIfAbsent(decode(name), key -> new ArrayList<>()).add(decode(value));
            }
        } catch (IllegalArgumentException e) {
            throw bad("bad percent-encoding in query");
        }
        return query;
    }

    private static String decode(String text) {
        return URLDecoder.decode(text, StandardCharsets.UTF_8);
    }

    private static ParseException bad(String message) {
        return new ParseException(HttpStatus.BAD_REQUEST, message);
    }
}

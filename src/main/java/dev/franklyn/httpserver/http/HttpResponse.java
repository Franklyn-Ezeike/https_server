package dev.franklyn.httpserver.http;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** An immutable response. {@code Content-Length} and {@code Date} are added when serialized. */
public final class HttpResponse {
    private static final DateTimeFormatter HTTP_DATE =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);

    private final HttpStatus status;
    private final Map<String, String> headers;
    private final byte[] body;

    private HttpResponse(HttpStatus status, Map<String, String> headers, byte[] body) {
        this.status = status;
        this.headers = headers;
        this.body = body;
    }

    public static Builder status(HttpStatus status) {
        return new Builder(status);
    }

    /** A plain-text response whose body is the reason phrase, used for errors. */
    public static HttpResponse error(HttpStatus status) {
        return status(status).text(status.code() + " " + status.reason() + "\n").build();
    }

    public HttpStatus status() {
        return status;
    }

    public Map<String, String> headers() {
        TreeMap<String, String> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        copy.putAll(headers);
        return copy;
    }

    public byte[] body() {
        return body.clone();
    }

    public HttpResponse withHeader(String name, String value) {
        Builder builder = new Builder(status);
        headers.forEach(builder::header);
        return builder.header(name, value).body(body).build();
    }

    /**
     * Serializes to wire format.
     *
     * @param includeBody false for HEAD: headers (including the length) are sent without the body
     */
    public byte[] toBytes(boolean includeBody) {
        StringBuilder head = new StringBuilder("HTTP/1.1 ")
                .append(status.code()).append(' ').append(status.reason()).append("\r\n");
        headers.forEach((name, value) -> head.append(name).append(": ").append(value).append("\r\n"));
        head.append("Date: ").append(HTTP_DATE.format(ZonedDateTime.now(ZoneOffset.UTC))).append("\r\n");
        head.append("Content-Length: ").append(body.length).append("\r\n\r\n");

        ByteArrayOutputStream out = new ByteArrayOutputStream(head.length() + body.length);
        out.writeBytes(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (includeBody) {
            out.writeBytes(body);
        }
        return out.toByteArray();
    }

    public static final class Builder {
        private final HttpStatus status;
        private final Map<String, String> headers = new LinkedHashMap<>();
        private byte[] body = new byte[0];

        private Builder(HttpStatus status) {
            this.status = status;
        }

        public Builder header(String name, String value) {
            // A CR or LF here would let a value inject extra headers or a second response.
            if ((name + value).chars().anyMatch(c -> c == '\r' || c == '\n')) {
                throw new IllegalArgumentException("CR/LF not allowed in headers");
            }
            headers.keySet().removeIf(name::equalsIgnoreCase);
            headers.put(name, value);
            return this;
        }

        public Builder body(byte[] bytes) {
            this.body = bytes.clone();
            return this;
        }

        public Builder text(String text) {
            return header("Content-Type", "text/plain; charset=utf-8")
                    .body(text.getBytes(StandardCharsets.UTF_8));
        }

        public HttpResponse build() {
            return new HttpResponse(status, new LinkedHashMap<>(headers), body);
        }
    }
}

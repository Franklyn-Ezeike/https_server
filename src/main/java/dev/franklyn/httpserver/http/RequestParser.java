package dev.franklyn.httpserver.http;

import java.nio.ByteBuffer;
import java.util.Optional;

/**
 * Incremental parser for one connection. Feed bytes as they arrive, then call {@link #poll()}
 * until it returns empty. Bytes after a request are kept for the next one (pipelining).
 * After a {@link ParseException} the parser must be discarded.
 */
public final class RequestParser {
    public static final int MAX_HEAD_BYTES = 8 * 1024;
    public static final int MAX_BODY_BYTES = 1024 * 1024;

    private final ByteQueue buffer = new ByteQueue();
    private HeadParser.Head head;
    private int bodyLength;
    private int scanned;

    public void feed(ByteBuffer bytes) {
        buffer.append(bytes);
    }

    public Optional<HttpRequest> poll() throws ParseException {
        if (head == null && !readHead()) {
            return Optional.empty();
        }
        if (buffer.size() < bodyLength) {
            return Optional.empty();
        }
        HttpRequest request = new HttpRequest(head.method(), head.path(), head.query(),
                head.version(), head.headers(), buffer.take(bodyLength));
        head = null;
        return Optional.of(request);
    }

    /** True once some, but not all, of a request has arrived. */
    public boolean hasPartialRequest() {
        return head != null || buffer.size() > 0;
    }

    private boolean readHead() throws ParseException {
        skipLeadingBlankLines();
        // Resume where the previous call stopped so trickled input is not rescanned.
        for (; scanned < buffer.size(); scanned++) {
            if (scanned >= MAX_HEAD_BYTES) {
                throw new ParseException(HttpStatus.HEADERS_TOO_LARGE, "request head too large");
            }
            if (buffer.get(scanned) != '\n') {
                continue;
            }
            if (scanned == 0 || buffer.get(scanned - 1) != '\r') {
                throw new ParseException(HttpStatus.BAD_REQUEST, "bare LF");
            }
            if (scanned >= 3 && buffer.get(scanned - 2) == '\n') {
                completeHead(scanned + 1);
                return true;
            }
        }
        return false;
    }

    private void completeHead(int length) throws ParseException {
        head = HeadParser.parse(buffer.latin1(length - 4));
        buffer.discard(length);
        scanned = 0;
        bodyLength = bodyLengthOf(head);
    }

    private void skipLeadingBlankLines() {
        while (scanned == 0 && buffer.size() >= 2 && buffer.get(0) == '\r' && buffer.get(1) == '\n') {
            buffer.discard(2);
        }
    }

    private static int bodyLengthOf(HeadParser.Head head) throws ParseException {
        if (head.headers().containsKey("Transfer-Encoding")) {
            throw new ParseException(HttpStatus.BAD_REQUEST, "Transfer-Encoding is not supported");
        }
        String value = head.headers().get("Content-Length");
        if (value == null) {
            return 0;
        }
        if (value.isEmpty() || value.chars().anyMatch(c -> c < '0' || c > '9')) {
            throw new ParseException(HttpStatus.BAD_REQUEST, "invalid Content-Length");
        }
        // Comparing digit count first avoids overflowing on huge values.
        String digits = value.replaceFirst("^0+(?=.)", "");
        if (digits.length() > 9 || Integer.parseInt(digits) > MAX_BODY_BYTES) {
            throw new ParseException(HttpStatus.CONTENT_TOO_LARGE, "body too large");
        }
        return Integer.parseInt(digits);
    }
}

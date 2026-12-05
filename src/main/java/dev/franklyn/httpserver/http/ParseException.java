package dev.franklyn.httpserver.http;

/** A request that cannot be accepted; carries the status to answer with. */
public final class ParseException extends Exception {
    private final HttpStatus status;

    public ParseException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}

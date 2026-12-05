package dev.franklyn.httpserver.server;

import java.io.PrintStream;
import java.util.Locale;

/** One {@code key=value} line per response. */
@FunctionalInterface
public interface AccessLog {
    /** @param nanos time spent producing the response, excluding network transfer */
    void record(String method, String path, int status, long nanos);

    static AccessLog to(PrintStream out) {
        return (method, path, status, nanos) -> out.println(String.format(Locale.ROOT,
                "method=%s path=%s status=%d latency_ms=%.3f", method, path, status, nanos / 1e6));
    }

    static AccessLog off() {
        return (method, path, status, nanos) -> {
        };
    }
}

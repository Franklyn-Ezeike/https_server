# Project spec: HTTP/1.1 server from scratch in Java

Paste this file into the repo root as `SPEC.md`, then tell Claude Code:
"Read SPEC.md and build the project phase by phase. Commit after each phase."

## Goal
A from-scratch HTTP/1.1 server in Java with two interchangeable concurrency models
(thread pool, and non-blocking NIO with a Selector), fully tested and benchmarked.
It is a portfolio project for backend internships, so code quality, tests and a
clear README matter as much as features.

## Hard constraints
- Java 21, Maven. No web frameworks and no HTTP libraries (no Netty, Jetty, Spring, `com.sun.net.httpserver`).
  Only the JDK for the server. JUnit 5 and AssertJ for tests are allowed.
- Parse HTTP from raw bytes. Line endings are CRLF. `Content-Length` is counted in bytes.
- Every phase must compile, pass all tests, and be its own git commit with a clear message
  (e.g. `phase 3: fixed thread pool and keep-alive`).
- Keep each class small and single-purpose. No god classes.

## Package layout (suggested)
```
src/main/java/dev/<name>/httpserver/
  Main.java                  CLI entry: --port, --mode=pool|nio, --threads, --root
  http/HttpRequest.java      method, path, query params, version, headers (case-insensitive), body
  http/HttpResponse.java     status, headers, body; builder; serializes to bytes
  http/HttpStatus.java       enum of status codes and reason phrases
  http/RequestParser.java    incremental parser: feed bytes, get a request when complete
  http/ParseException.java   maps to 400 / 413 / 431 / 505
  routing/Router.java        method + path -> Handler; 404 and 405 handling
  routing/Handler.java       functional interface: HttpRequest -> HttpResponse
  handlers/StaticFileHandler.java   serves files from --root, MIME types, blocks path traversal
  server/Server.java         interface: start(), stop()
  server/PoolServer.java     ServerSocket + fixed ExecutorService, keep-alive
  server/NioServer.java      ServerSocketChannel + Selector, single event loop
src/test/java/...            unit + integration tests
bench/                       wrk scripts and results
docs/LEARNING.md             explanation of each phase (see below)
```

## Phases
1. **Skeleton.** Maven project, `Main`, README stub, `.gitignore`, GitHub Actions CI running `mvn test`.
2. **Single-threaded server + parser.** `RequestParser` handles the request line, headers, and body via
   `Content-Length`. It must work when bytes arrive in arbitrary chunks (partial reads). Return
   400 on malformed input, 505 on unsupported versions, 431 when headers exceed 8 KB, and 413 when the body exceeds 1 MB.
3. **Thread pool + keep-alive.** A fixed `ExecutorService`. HTTP/1.1 keeps the connection open by default,
   and `Connection: close` closes it. Add idle-timeout and read-timeout (socket `SO_TIMEOUT`).
4. **Routing + static files.** `Router` with exact-match routes, 404 and 405 (`Allow` header). Built-in routes:
   `GET /health` returns JSON `{"status":"ok"}`, and `POST /echo` echoes the body. `StaticFileHandler` handles MIME
   types, rejects `..` path traversal with 403, and supports `HEAD`.
5. **Robustness.** Graceful shutdown (stop accepting, finish in-flight requests, shutdown hook), structured
   logging of method/path/status/latency, a max-connections limit returning 503.
6. **NIO server.** `NioServer` uses one Selector thread with non-blocking channels, a per-connection state object
   holding the parser and a pending write buffer, and correct handling of partial reads AND partial writes
   (`OP_WRITE` only while there is unsent data). It must be selectable with `--mode=nio` and pass the same
   integration tests as `PoolServer` (run the test suite against both).
7. **Benchmarks.** `bench/run.sh` uses `wrk` against `/health` and a static file at 10/100/1000 connections
   for both modes. Save raw output to `bench/results/` and a summary table in the README
   (requests/sec, p50, p99). Do not invent numbers: leave placeholders if the benchmarks have not been run.

## Tests (required)
- Parser unit tests: valid requests, every error code above, headers split across chunks,
  body split across chunks, case-insensitive header names, two pipelined requests in one buffer.
- Integration tests that start the server on a random free port and use `java.net.http.HttpClient`
  and raw sockets: keep-alive reuse, `Connection: close`, 404/405, path traversal, HEAD, large body,
  concurrent clients (e.g. 200 parallel requests all succeed). Run them against both server modes.

## README must include
What it is, a feature list, an architecture diagram (Mermaid), how to run, how to test,
design decisions (why a thread pool vs NIO, how partial reads/writes are handled, timeouts, limits),
the benchmark table, and known limitations (no TLS, no chunked encoding, no HTTP/2).

## docs/LEARNING.md
For each phase, a section that explains in plain language what was built, the key concepts,
the trickiest bug or edge case and how it is handled, and 3 interview questions about it with answers.
Write it for a 2nd-year CS student who knows Java fundamentals.

# Learning notes

One section per build phase, written for a 2nd-year CS student who knows Java fundamentals.

## Phase 1: Skeleton

**What was built.** A Maven project, an entry point, and a CI workflow that runs `mvn test` on every push.

**Key concepts.**
- *Maven* reads `pom.xml` to find dependencies and run the build in fixed stages (compile, test, package).
- `maven.compiler.release=21` compiles against the Java 21 API, even on a newer JDK. Setting only
  `source`/`target` would let you call a newer method by accident and crash on Java 21.
- *CI* (continuous integration) builds on a clean machine, which catches "works on my laptop" problems.

**Trickiest edge case.** The developer machine may have a newer JDK than the project targets; the
`release` flag plus a Java 21 CI job covers that.

**Interview questions.**
1. *What does `--release` do that `-source`/`-target` do not?* It also restricts the standard library to that version's API.
2. *Why are test dependencies given `test` scope?* So they are not shipped with, or visible to, production code.
3. *What is the benefit of CI on a small solo project?* A reproducible build and a record that each commit passed.

## Phase 2: Request parser and single-threaded server

**What was built.** `RequestParser` turns raw bytes into `HttpRequest` objects, `HttpResponse` turns
responses back into bytes, and a server handles one connection at a time.

**Key concepts.**
- *TCP is a byte stream, not a message stream.* One `read()` may return half a header line, or two
  whole requests. The parser therefore keeps a buffer and answers "is a full request here yet?".
- An HTTP request is a request line, header lines, a blank line, then `Content-Length` bytes of body.
  Every line ends in CRLF.
- `Content-Length` counts *bytes*. `"é"` is one Java `char` but two UTF-8 bytes, so the body is kept as `byte[]`.

**Trickiest edge case.** Searching for the blank line after each chunk would rescan old bytes every
time, which is quadratic if a client sends one byte at a time. The parser remembers how far it has
scanned (`scanned`) and resumes there. The same loop enforces the 8 KB limit *before* the head is
complete, so a client cannot make the server buffer forever. Conflicting `Content-Length` headers and
`Transfer-Encoding` are rejected, because two programs disagreeing about where a request ends allows
*request smuggling*.

**Interview questions.**
1. *Why can't you assume one `read()` returns one request?* TCP preserves byte order, not message
   boundaries; data can be split or merged anywhere.
2. *What is pipelining and how is it supported?* A client sends several requests without waiting.
   Bytes after the first request stay buffered and the next `poll()` returns them.
3. *Why reject a header value containing CR or LF in responses?* Otherwise attacker-controlled text
   could add headers or a whole fake response (response splitting).

## Phase 3: Thread pool, keep-alive and timeouts

**What was built.** `PoolServer` accepts connections on one thread and hands each to a fixed pool of
workers. A worker serves many requests on the same connection until the client asks to close or a
timeout expires.

**Key concepts.**
- *Thread pool:* a fixed number of threads reuse themselves for many tasks, bounding memory use.
- *Keep-alive:* HTTP/1.1 reuses the TCP connection by default, avoiding a new handshake per request.
- *Two timeouts:* the idle timeout covers waiting for the next request (close quietly); the read
  timeout covers a request that has started but not finished (answer 408).
- The cost of this model: a worker is occupied for as long as its connection is open, even if idle.

**Trickiest edge cases.**
1. `SO_TIMEOUT` restarts on every `read()`, so a client sending one byte every few seconds would never
   time out. The worker instead gives each read only the time left before the request's deadline.
2. Closing a socket that still has unread input makes TCP send a *reset*, which can throw away the
   error response before the client sees it (typical with 413). The server half-closes its output and
   discards input briefly first (*lingering close*).

**Interview questions.**
1. *What happens when all workers are busy?* New connections are accepted and wait in the executor's
   queue until a worker is free.
2. *Why not one new thread per connection?* Unbounded threads mean unbounded memory and scheduling cost.
3. *How does the server know where one response ends on a kept-alive connection?* From `Content-Length`.

## Phase 4: Routing and static files

**What was built.** A `Router` mapping method and path to a `Handler`, the `/health` and `/echo`
routes, and a `StaticFileHandler`.

**Key concepts.**
- *404 versus 405:* 404 means nothing lives at this path; 405 means something does, but not for this
  method, and the `Allow` header lists what works.
- *HEAD* is GET without the body. `Content-Length` still describes the body that would have been sent.
- *Handler* is a functional interface, so a route can be a lambda.

**Trickiest edge case: path traversal.** `/%2e%2e/secret.txt` contains no literal `..`. The handler
percent-decodes first and checks second, also treating `\` as a separator. A symbolic link inside the
root can still point outside it, so the resolved *real* path must start with the root.

**Interview questions.**
1. *Why decode before validating?* Validating the encoded form misses disguised input.
2. *Why compare `Path`s rather than strings with `startsWith`?* As strings, `/srv/rootx` starts with
   `/srv/root`; `Path.startsWith` compares whole components.
3. *What breaks if a HEAD response includes a body on a kept-alive connection?* The client reads those
   bytes as the start of the next response.

## Phase 5: Robustness

**What was built.** Graceful shutdown with a shutdown hook, one log line per response, and a
connection limit answered with 503.

**Key concepts.**
- *Graceful shutdown:* stop accepting, let started requests finish, then force the rest after a
  deadline so shutdown always ends.
- *Shutdown hook:* code the JVM runs on Ctrl-C or SIGTERM (not on `kill -9`).
- *Load shedding:* refusing quickly with 503 is better than letting work queue without limit.
- *Structured logs:* `key=value` pairs can be searched and parsed by tools.

**Trickiest edge case.** A worker blocked in `read()` cannot check a flag. For idle connections,
`stop()` calls `shutdownInput()`, which makes the read return end-of-stream. It must not do that to a
half-received request, so the "idle" and "stopping" flags are read and written under one lock. The
accept thread is joined first, so no connection can appear after the others were told to stop.

**Interview questions.**
1. *Why is `shutdownNow()` alone not enough?* Interrupts do not unblock socket reads on platform
   threads, and it would abandon in-flight requests.
2. *Why is the 503 written off the accept thread?* A slow client could stall all further accepts.
3. *What does the shutdown grace period trade off?* Finishing work against how long a deploy waits.

## Phase 6: NIO server

**What was built.** `NioServer`, where one thread serves every connection using a `Selector`.
`NioConnection` holds each connection's parser, unsent bytes and deadline.

**Key concepts.**
- *Non-blocking channels:* `read` and `write` do what they can now and return, possibly moving 0 bytes.
- *Selector:* the thread sleeps until some channel is ready, then handles only those.
- *Interest ops:* what you ask to be told about. A socket is almost always writable, so leaving
  `OP_WRITE` on would spin the CPU; it is set only while bytes are unsent.
- *Backpressure:* while a reply is unsent, reading is paused, so a client that never reads cannot make
  the server pile up replies.
- *Never block the loop:* one slow handler stalls everyone.

**Trickiest edge case.** A 16 MB response is accepted by the socket in pieces. The `ByteBuffer`'s
position records how far we got; the next `OP_WRITE` continues from there. When it finally drains, the
connection must also check the parser for pipelined requests that arrived earlier, because the
selector will not report bytes that were already read.

**Interview questions.**
1. *When would you prefer NIO to a thread pool?* Many mostly idle connections, where a thread each
   would be wasteful.
2. *Why is NIO not automatically faster?* With few busy connections the blocking model does little
   extra work, and one event loop uses only one core.
3. *How are timeouts done without `SO_TIMEOUT`?* Each connection stores a deadline and the loop wakes
   periodically to check them.

## Phase 7: Benchmarks

**What was built.** `bench/run.sh` drives both modes with `wrk` and saves raw output and a summary;
`bench/count_served.py` counts how many connections actually get answered.

**Key concepts.**
- *Throughput* is requests per second; *latency* is time per request. *p50* is the median and *p99*
  the value 99% of requests beat, which shows the slow tail that an average hides.
- *Warm-up:* the JVM compiles hot code while running, so the first seconds are not representative.
- A benchmark measures the whole machine, including the load generator and anything else running.

**Trickiest edge case.** With 200 workers and 1000 connections, pool mode answered only 200
connections, yet wrk showed no errors and low latency: requests that never finish are not in the
latency figures. Separately, a background process using several cores distorted a first run badly.

**Interview questions.**
1. *Why report p99 and not only the average?* The average hides rare slow requests that users notice.
2. *What is survivorship bias in a latency report?* Only completed requests are measured, so starved
   ones do not make the numbers worse.
3. *How could the pool model serve more keep-alive connections?* Park idle connections on a selector
   and use a worker only when data arrives, or use Java 21 virtual threads.

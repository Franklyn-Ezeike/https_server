# httpserver

An HTTP/1.1 server written from scratch in Java 21, using only the JDK, with two interchangeable
concurrency models: a blocking thread pool and a non-blocking NIO event loop. It is a learning
project, not a production server.

## Features

- Incremental request parser over raw bytes, with pipelining
- Keep-alive, idle timeout, and a per-request read deadline
- Error responses: 400, 403, 404, 405, 408, 413, 431, 500, 503, 505
- `GET /health`, `POST /echo`, and static files with MIME types, `HEAD` and path traversal protection
- Graceful shutdown, a connection limit, and `key=value` access logs
- The same integration tests run against both modes

## Architecture

```mermaid
flowchart LR
    C[Clients] --> S{Mode}
    S -->|pool| A[Accept thread] --> W[Fixed worker pool<br/>PoolConnection]
    S -->|nio| L[Single event loop<br/>Selector + NioConnection]
    W --> P[RequestParser]
    L --> P
    P --> R[RequestProcessor]
    R --> RT[Router]
    RT --> H[health / echo]
    RT --> F[StaticFileHandler]
    R --> O[HttpResponse bytes] --> C
```

## Run

Requires JDK 21 or newer and Maven.

```sh
mvn package
java -jar target/httpserver.jar --port=8080 --mode=nio --root=public
```

| Option | Default | Meaning |
|---|---|---|
| `--port` | 8080 | Port to listen on (0 picks a free one) |
| `--mode` | `pool` | `pool` or `nio` |
| `--threads` | 200 | Worker threads (pool mode) |
| `--root` | none | Directory of static files; without it none are served |
| `--max-connections` | 10000 | Beyond this, new connections get 503 |
| `--access-log` | `on` | `on` or `off` |

## Test

```sh
mvn test
```

## Design decisions

**Two models.** A thread per active connection is simple to read and debug, and handlers may block.
Its cost is that an idle kept-alive connection still occupies a worker. NIO serves many connections
with one thread, at the price of explicit per-connection state and handlers that must not block.
Both share `RequestParser` and `RequestProcessor`, so protocol behaviour cannot drift apart.

**Partial reads.** The parser buffers bytes and reports a request only once it is complete. It
remembers how far it has scanned, so input trickling in is not rescanned.

**Partial writes (NIO).** Unsent bytes stay in a `ByteBuffer`. `OP_WRITE` is requested only while
some remain, and reading is paused meanwhile, so a client that does not read cannot make the server
queue more replies.

**Timeouts.** Idle: 5 s waiting for the next request, then close. Read: 10 s for a whole request,
then 408. The read limit is a deadline, so sending one byte at a time does not extend it. NIO mode
also closes a connection whose reply makes no progress for 10 s.

**Limits.** Request head 8 KB (431), body 1 MB (413), 10000 connections (503). `Transfer-Encoding`
and conflicting `Content-Length` headers are rejected to avoid request smuggling.

**Shutdown.** On Ctrl-C or SIGTERM: stop accepting, close idle connections, finish started requests
with `Connection: close`, and force the rest closed after 5 s.

## Benchmarks

Run with `bench/run.sh` (needs `wrk`). Raw output is in [bench/results](bench/results).

| Mode | Target | Connections | Requests/sec | p50 (ms) | p99 (ms) | Socket errors | Non-2xx |
|---|---|---:|---:|---:|---:|---:|---:|
| pool | /health | 10 | 69791 | 0.09 | 10.74 | 0 | 0 |
| pool | /health | 100 | 124383 | 0.66 | 2.40 | 0 | 0 |
| pool | /health | 1000 | 129349 | 1.36 | 2.33 | 0 | 0 |
| pool | /bench.txt | 10 | 42134 | 0.17 | 0.59 | 0 | 0 |
| pool | /bench.txt | 100 | 50955 | 1.20 | 46.20 | 0 | 0 |
| pool | /bench.txt | 1000 | 29427 | 2.12 | 63.63 | 0 | 0 |
| nio | /health | 10 | 97399 | 0.07 | 0.34 | 0 | 0 |
| nio | /health | 100 | 138988 | 0.69 | 1.46 | 0 | 0 |
| nio | /health | 1000 | 118202 | 7.79 | 22.21 | 0 | 0 |
| nio | /bench.txt | 10 | 22770 | 0.30 | 0.89 | 0 | 0 |
| nio | /bench.txt | 100 | 23512 | 4.19 | 7.90 | 0 | 0 |
| nio | /bench.txt | 1000 | 21528 | 45.02 | 118.45 | 0 | 0 |

Environment: Apple Silicon, 10 cores, macOS (Darwin 25.6.0), JDK 25.0.1 (code compiled for 21),
10 s per run, 200 pool threads, access log off. The static file is 10 KB.

**Read these with care.**

- **The pool rows at 1000 connections cover only 200 of them.** Each worker stays with its
  connection while it is busy, so the other 800 wait in the queue and are never answered. wrk
  reports no errors for them and no latency, which makes pool mode look far better than it is.
  [bench/count_served.py](bench/count_served.py) measured 200 of 1000 connections answered in pool
  mode and 1000 of 1000 in NIO mode.
- Client and server shared one desktop machine with other applications open, and each figure is a
  single run. An earlier run on a heavily loaded machine gave very different results, so treat
  small differences as noise.
- NIO is slower for the static file. A likely reason, not verified by profiling, is that file reads
  and response building all happen on the one event loop thread.
- macOS caps the listen backlog at 128 by default.

## Known limitations

- No TLS, no chunked encoding (requests using it get 400), no HTTP/2
- No `Expect: 100-continue`, range requests or caching headers
- Only origin-form request targets (`/path?query`)
- Static files are read fully into memory
- NIO handlers, including file reads, run on the event loop
- Pool mode: one worker per open connection, and no timeout on a blocked write (only shutdown ends it)
- Connections being refused with 503 are not themselves capped

## Learning notes

[docs/LEARNING.md](docs/LEARNING.md) explains each build phase, with interview questions.
# https_server

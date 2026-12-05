#!/usr/bin/env python3
"""Opens 1000 keep-alive connections, keeps them busy for 10s and counts how many were answered.

wrk does not report connections that never got a reply, so this complements its numbers.
"""
import os
import resource
import select
import socket
import time

PORT = int(os.environ.get("PORT", "18080"))
resource.setrlimit(resource.RLIMIT_NOFILE, (4096, resource.getrlimit(resource.RLIMIT_NOFILE)[1]))
req = b"GET /health HTTP/1.1\r\nHost: h\r\n\r\n"
conns, counts = [], {}
for i in range(1000):
    s = socket.create_connection(("127.0.0.1", PORT), timeout=10); conns.append(s); counts[s] = 0
for s in conns: s.sendall(req)
p = select.poll(); fds = {}
for s in conns: p.register(s, select.POLLIN); fds[s.fileno()] = s
end = time.time() + 10
while time.time() < end:
    for fd, _ in p.poll(100):
        s = fds[fd]
        if s.recv(4096):
            counts[s] += 1; s.sendall(req)   # keep every served connection busy, like wrk
        else:
            p.unregister(fd)
print("connections answered at least once:", sum(c > 0 for c in counts.values()), "of 1000")

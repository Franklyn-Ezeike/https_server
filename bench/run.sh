#!/usr/bin/env bash
# Benchmarks both server modes with wrk. Raw output goes to bench/results/.
# Overridable: DURATION=10s THREADS=200 PORT=18080 bench/run.sh
set -euo pipefail
cd "$(dirname "$0")/.."

DURATION=${DURATION:-10s}
THREADS=${THREADS:-200}
PORT=${PORT:-18080}
OUT=bench/results

command -v wrk >/dev/null || { echo "wrk is not installed" >&2; exit 1; }
ulimit -n 10240 || echo "warning: could not raise the open-file limit; 1000 connections may fail" >&2
mvn -B -q package -DskipTests
mkdir -p "$OUT"
rm -f "$OUT"/*.txt "$OUT"/summary.md

{
  echo "date: $(date -u +%Y-%m-%dT%H:%MZ)"
  echo "os: $(uname -srm)"
  echo "cpus: $(getconf _NPROCESSORS_ONLN)"
  java -version 2>&1 | head -1
  echo "duration per run: $DURATION, pool threads: $THREADS, wrk threads: 4, access log off"
  echo "listen backlog limit: $(sysctl -n kern.ipc.somaxconn 2>/dev/null || cat /proc/sys/net/core/somaxconn)"
} > "$OUT/environment.txt"

{
  echo "| Mode | Target | Connections | Requests/sec | p50 (ms) | p99 (ms) | Socket errors | Non-2xx |"
  echo "|---|---|---:|---:|---:|---:|---:|---:|"
} > "$OUT/summary.md"

SERVER_PID=
trap '[ -n "$SERVER_PID" ] && kill "$SERVER_PID" 2>/dev/null || true' EXIT

for mode in pool nio; do
  java -jar target/httpserver.jar --port="$PORT" --mode="$mode" --threads="$THREADS" \
       --root=public --access-log=off > /dev/null &
  SERVER_PID=$!
  for _ in $(seq 50); do curl -sf -o /dev/null "http://127.0.0.1:$PORT/health" && break; sleep 0.1; done
  kill -0 "$SERVER_PID" || { echo "server did not start (port in use?)" >&2; exit 1; }
  # Warm up the JIT so the first measurement is not penalised.
  wrk -t4 -c50 -d5s "http://127.0.0.1:$PORT/health" > /dev/null
  for target in health bench.txt; do
    for connections in 10 100 1000; do
      raw="$OUT/$mode-${target%.txt}-c$connections.txt"
      echo "running $mode /$target c=$connections"
      sleep 2
      wrk -t4 -c"$connections" -d"$DURATION" --latency -s bench/latency.lua \
          "http://127.0.0.1:$PORT/$target" > "$raw"
      awk -v mode="$mode" -v target="/$target" -v c="$connections" '/^RESULT/ {
        for (i = 2; i <= NF; i++) { split($i, kv, "="); v[kv[1]] = kv[2] }
        printf "| %s | %s | %s | %s | %s | %s | %s | %s |\n", mode, target, c,
               v["rps"], v["p50_ms"], v["p99_ms"], v["socket_errors"], v["non2xx"]
      }' "$raw" >> "$OUT/summary.md"
    done
  done
  sleep 2
  python3 bench/count_served.py | tee "$OUT/$mode-served.txt"
  kill "$SERVER_PID"
  wait "$SERVER_PID" 2>/dev/null || true
  SERVER_PID=
done

cat "$OUT/summary.md"

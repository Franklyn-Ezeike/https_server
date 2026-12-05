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

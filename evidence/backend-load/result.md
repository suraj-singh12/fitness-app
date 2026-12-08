# Backend load test

Date: 2026-12-08 01:55Z. Revision: f62651b (working tree). Command: `scripts/backend-load.sh 8 16 250 200`.
Hardware: 8 logical CPUs (AMD EPYC 7R13 Processor), 31390 MiB RAM, Linux-6.1.190-237.442.amzn2023.x86_64-x86_64-with-glibc2.34. Client, backend JVM and PostgreSQL (postgres (PostgreSQL) 16.2, fsync on) all ran on this one machine, so the client competes with the server for CPU. Loopback network, no TLS.
Backend: default configuration (pool 10, bcrypt cost 12) except rate limits raised so a single address is not throttled.

Workload: 8 users, 16 client threads, 4000 measured requests after seeding 200 activities per user (60 points each; setup took 6.7 s and is not measured). Mix: 40% list, 20% change feed page, 15% get, 10% push (60 points), 5% each profile put, document feed, goal create.

Throughput: 788.8 requests/s over 5.07 s. Errors: 0 .
Backend process: CPU avg 588% of one core (peak 1 s sample 647%), 29.8 CPU s, RSS peak 857 MiB.
Database after the run: db size 18 MB, activities 1992, stream rows 5976.

| Request | n | p50 ms | p95 ms | p99 ms | max ms |
|---|---|---|---|---|---|
| changes | 828 | 31.7 | 75.0 | 233.2 | 369.3 |
| documents feed | 217 | 9.5 | 38.1 | 61.6 | 66.2 |
| get | 576 | 9.3 | 34.7 | 64.7 | 200.6 |
| goal create | 201 | 11.4 | 31.2 | 49.5 | 118.9 |
| list | 1593 | 10.4 | 38.7 | 59.8 | 128.6 |
| profile put | 193 | 9.9 | 44.6 | 71.9 | 76.1 |
| push | 392 | 14.8 | 42.8 | 67.6 | 133.4 |
| all | 4000 | 14.5 | 50.0 | 90.0 | |

Limits of this measurement: one run, single machine, Python client threads (GIL-bound client), no network latency, no TLS, small data set. It shows the service handles this mix without errors and gives a baseline; it is not a capacity guarantee.

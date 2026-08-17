# Benchmark

Measures the effect of the Redis cache on the product read path, so any latency
number claimed about this project traces back to a run you can repeat.

## What it does

Both arms run identical load against identical data. The only thing that changes
is `CACHE_TYPE`:

| Arm | `CACHE_TYPE` | Every read goes to |
|-----|--------------|--------------------|
| `cache-off` | `none` | Postgres |
| `cache-on` | `redis` | Redis, falling back to Postgres on a miss |

Reads are skewed 80/20 — 80% of traffic hits 20% of the catalogue. Spreading
reads uniformly across 200 products would understate the cache, because a real
storefront does not read uniformly.

## Running it

Needs Docker Desktop running and k6:

```bash
winget install GrafanaLabs.k6
```

Bring the stack up, then:

```bash
docker compose up -d
```

```bash
pwsh benchmark/run-benchmark.ps1
```

Defaults to 50 virtual users for 60s per arm. Override with `-Vus` and
`-Duration`. Results land in `benchmark/results/`.

## Reading the output

The table reports avg, median, p95 and p99 for both arms plus the percentage
change. **p95 is the honest one to quote** — averages hide the tail, and the tail
is what users actually feel.

Numbers move with hardware, VU count and how skewed the reads are. Re-run it on
the machine you intend to talk about rather than reusing an old figure.

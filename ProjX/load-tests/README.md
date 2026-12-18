# Load tests (k6) – ECO-52

Six k6 tests, one per common type of load test, all running the same user journey against the
whole application. They validate the Service Level Objectives of the Product Specs (Table 4):

| SLO | Target | k6 threshold |
|---|---|---|
| SLO1 | p95 response time of a reservation request below **500 ms** with **50 concurrent users** | `http_req_duration{endpoint:reserve}: p(95)<500` |
| SLO3 | HTTP **5xx** rate below **1%** with 50 concurrent users making valid reservation requests | `server_errors: rate<0.01` |
| — | The load is valid: more than 99% of the reservations are created (a quick `409` must not make SLO1 pass) | `checks{endpoint:reserve}: rate>0.99` |

SLO2 (telemetry processed in under 5 s) is verified by an integration test, as the Specs state.

## The test types

| Test | File | Load profile (defaults) | Thresholds | Question it answers |
|---|---|---|---|---|
| **Smoke** | `smoke.js` | 2 users, 30 s | SLO1, **no** errors, all reservations created | Do the script and the application work at all? Run it before the others |
| **Average load** | `average-load.js` | ramp 30 s → **50 users** for 3 min → ramp 30 s | SLO1, SLO3 | Are SLO1 and SLO3 met under the normal load of the Specs? |
| **Stress** | `stress.js` | ramp 1 min → **100 users** (2×) for 5 min → ramp 1 min | SLO1, SLO3 | Are the SLOs still met above the normal load? |
| **Spike** | `spike.js` | 10 s → **200 users** (4×) for 1 min → 10 s down | p95 < 2 s, SLO3 | Does a sudden burst (all shifts starting at once) cause errors? Latency may degrade |
| **Soak** | `soak.js` | ramp 2 min → **50 users for 1 h** → ramp 2 min | SLO1, SLO3 | Does anything degrade over time (memory, connection pool, growing tables)? |
| **Breakpoint** | `breakpoint.js` | arrival rate from 5 to **1500 reservations/s** over 10 min (up to 600 users), no think time | SLO1, SLO3, **abort on fail** | What is the capacity? The test stops when an SLO is lost and reports the rate reached. Failing is its expected result |

`lib/ecodelivery.js` holds what they share: the test data, the user journey, the SLO thresholds
and the report.

## What each test does

1. **Setup** (once): logs in as the admin (when security is on) and creates, through the API, one
   company, one hub and, for each virtual user, a courier and a bike with a full battery. Each user
   has a bike of their own, so every reservation is valid.
2. **Each user** repeats: reserve their bike (`POST /api/reservations`), cancel the reservation
   (which makes the bike available again) and wait 1 s (no wait in the breakpoint test, where k6
   sets the pace).
3. **Result**: a PASS/FAIL line per threshold on the console and every metric in
   `results/<test>-summary.json`. A missed threshold makes k6 exit with code 99.

The requests go through the frontend's Nginx (`/api` is proxied to the backend), as in production.
The data created by the tests stays in the database (names start with `Load test` / `LOAD-`).

## Run them locally

```bash
cd ProjX
docker compose up -d --build --wait db backend frontend   # with ProjX/.env (see .env.example)
cd load-tests
k6 run -e BASE_URL=http://localhost:3000 \
       -e ADMIN_EMAIL=<ECODELIVERY_ADMIN_EMAIL> -e ADMIN_PASSWORD=<ECODELIVERY_ADMIN_PASSWORD> \
       smoke.js        # then average-load.js, stress.js, spike.js, soak.js, breakpoint.js
```

Options (`-e NAME=value`): `VUS` (users), `DURATION` (time at full load), `SUMMARY_DIR` (default
`results`); breakpoint: `MAX_RATE`, `MAX_VUS`, `RAMP_MINUTES`. With security disabled the admin
credentials are not needed.

## In CI

`.github/workflows/load-tests.yml` starts the application with Docker Compose on the runner:

| When | Tests |
|---|---|
| Every night (03:00 UTC) | smoke, average load |
| Every Sunday (04:00 UTC) | stress, spike |
| On demand (Actions → *Load tests (k6)* → Run workflow) | any type, with an optional duration |

The summaries are kept as the `k6-results` artifact. A missed threshold fails the job, except in the
breakpoint test. The tests do not run on every push, because they take several minutes.

## Last results

8 Dec 2026, local Docker Compose (security on), shorter durations than the defaults for stress
(2 min), soak (3 min) and breakpoint (5 min ramp):

| Test | Load | p95 reservation | 5xx | Reservations created | Result |
|---|---|---|---|---|---|
| Smoke | 2 users | 72.4 ms | 0 % | 100 % | PASS |
| Average load | 50 users, 3 min | **23.2 ms** | **0 %** | 100 % | PASS (SLO1, SLO3) |
| Stress | 100 users, 2 min | 24.0 ms | 0 % | 100 % | PASS |
| Spike | 200 users, 1 min | 40.3 ms | 0 % | 100 % | PASS |
| Soak | 50 users, 3 min | 24.7 ms | 0 % | 100 % | PASS |
| Breakpoint, before the Nginx fix | up to 279 reservations/s | 6.1 ms | 0.71 % | 98.6 % | Broke at **~279 reservations/s** (~560 requests/s) |
| Breakpoint, after the Nginx fix | up to 810 reservations/s | 509 ms | 0 % | 100 % | Broke at **~810 reservations/s** (SLO1) |

**What the breakpoint test found:**

1. **First limit, in the Nginx proxy.** The backend logged no errors and stayed at a p95 of 6 ms, but
   334 requests got `502` with `connect() ... failed (99: Address not available)`: Nginx opened a new
   connection to the backend for every request and, at ~560 requests/s, ran out of local ports
   (closed connections wait in TIME_WAIT). **Fixed** in `frontend/nginx.conf`: an `upstream` block
   with `keepalive 64` and `Connection` set only for upgrade requests, so connections are reused.
2. **Second limit, in the application.** With the fix, 500 reservations/s pass with no errors (p95
   11 ms). The test now breaks at ~810 reservations/s requested, when the p95 reaches 509 ms (still
   0 % of errors): the backend and the database are saturated, and k6 ran out of free users (2 389
   iterations dropped). The default ceiling was raised to 1500/s with 600 users to keep finding it.

That is more than 15 times the normal load of the Specs (50 users make ~45 reservations/s).

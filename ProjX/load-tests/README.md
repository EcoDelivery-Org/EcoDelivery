# Load tests (k6) – ECO-52

`reservation-slo.js` validates two Service Level Objectives of the Product Specs (Table 4):

| SLO | Target | k6 threshold |
|---|---|---|
| SLO1 | p95 response time of a reservation request below **500 ms** with **50 concurrent users** | `http_req_duration{endpoint:reserve}: p(95)<500` |
| SLO3 | HTTP **5xx** rate below **1%** with 50 concurrent users making valid reservation requests | `server_errors: rate<0.01` |
| — | The load is valid: more than 99% of the reservations are created (a quick `409` must not make SLO1 pass) | `checks{endpoint:reserve}: rate>0.99` |

SLO2 (telemetry processed in under 5 s) is verified by an integration test, as the Specs state.

## What the test does

1. **Setup** (once): logs in as the admin (when security is on) and creates, through the API, one
   company, one hub and, for each user, a courier and a bike with a full battery.
2. **Each user** (default 50) repeats: reserve their bike (`POST /api/reservations`), cancel the
   reservation (which makes the bike available again), wait 1 s.
3. **Load profile**: 20 s ramp-up to 50 users, 2 min at 50 users, 10 s ramp-down.
4. **Result**: a PASS/FAIL line per SLO on the console and every metric in
   `results/reservation-slo-summary.json`. A missed threshold makes k6 exit with code 99.

The requests go through the frontend's Nginx (`/api` is proxied to the backend), as in production.
The data created by the test stays in the database (names start with `Load test` / `LOAD-`).

## Run it locally

```bash
cd ProjX
docker compose up -d --build --wait db backend frontend   # with ProjX/.env (see .env.example)
cd load-tests
k6 run -e BASE_URL=http://localhost:3000 \
       -e ADMIN_EMAIL=<ECODELIVERY_ADMIN_EMAIL> -e ADMIN_PASSWORD=<ECODELIVERY_ADMIN_PASSWORD> \
       reservation-slo.js
```

Options (`-e NAME=value`): `VUS` (default 50), `DURATION` at full load (default `2m`),
`SUMMARY_DIR` (default `results`). With security disabled the admin credentials are not needed.
Quick check: `-e VUS=2 -e DURATION=10s`.

## In CI

`.github/workflows/load-tests.yml` starts the application with Docker Compose on the runner and
runs the test **every night** (03:00 UTC) and **on demand** (Actions → *Load tests (k6)* → Run
workflow, with the number of users and the duration). The summary is kept as the `k6-results`
artifact. It does not run on every push, because it takes about 3 minutes plus the image builds.

## Last result (8 Dec 2026, local Docker, 50 users, 2 min)

| | Measured | Target |
|---|---|---|
| SLO1 – p95 of `POST /api/reservations` | 19.7 ms | < 500 ms |
| SLO3 – 5xx rate | 0.00 % | < 1 % |
| Reservations created | 100 % | > 99 % |

13 402 requests (88 per second); reservation latency avg 10.2 ms, p99 29.4 ms, max 64 ms.
Stopping the backend during a run makes SLO3 fail (3.7 % of 5xx) and k6 exit with code 99.

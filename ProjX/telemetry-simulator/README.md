# Fleet telemetry simulator (ECO-22)

This independent Python container periodically POSTs the latest state for registered bikes. It uses only the Python standard library and retries on the next interval when the backend is unavailable.

## Contract

`POST /api/telemetry` with `Content-Type: application/json`:

```json
{"bikeId":1,"batteryLevel":75,"hubId":2,"locked":true,"fault":false,"timestamp":"2026-11-26T14:00:00Z"}
```

`bikeId`, `batteryLevel` (0 to 100), `locked`, `fault`, and an ISO 8601 timestamp with offset are required. `hubId` may be null; a non-null ID must exist. Success returns HTTP 204. Invalid input returns 400; unknown bike or hub returns 404. Older or duplicate timestamps are ignored with 204. Any replacement producer can use this same contract.

## Run

Register bikes through the existing `POST /api/bikes` API, then use the returned IDs. The simulator sends nothing until IDs are configured, so it cannot assume database IDs.

From `ProjX/`:

```sh
TELEMETRY_BIKE_IDS=1,2 docker compose up --build telemetry-simulator
```

In PowerShell, set `$env:TELEMETRY_BIKE_IDS='1,2'` before running `docker compose up --build telemetry-simulator`.

Set `TELEMETRY_HUB_ID` to an existing hub ID or leave it empty for null. Other settings: `TELEMETRY_BACKEND_URL` (Compose uses `http://backend:8080/api/telemetry`), `TELEMETRY_INTERVAL_SECONDS` (30), `TELEMETRY_BATTERY_LEVEL` (75), `TELEMETRY_LOCKED` (true), and `TELEMETRY_FAULT` (false). The values are fixed for predictable demos; each transmission has a fresh UTC timestamp.

For low battery, set `TELEMETRY_BATTERY_LEVEL=10`. For a fault, set `TELEMETRY_FAULT=true`. Recreate the simulator container after changing settings.

ECO-22 stores the latest accepted state. ECO-19 / US05 derives active warnings from that state: battery below the configured `PolicyService` minimum produces `LOW_BATTERY`, and `fault=true` produces `HARDWARE_FAULT`. Both appear in the operator overview under **Telemetry Alerts**, refreshed every 10 seconds, and at `GET /api/operator/telemetry/alerts`. A newer sufficient battery or `fault=false` clears its corresponding warning. Low battery and faults prevent new reservations and exclude bikes from bookable discovery. Alerts do not automatically create maintenance tickets; operators can open one through the existing maintenance UI and API.

When `ECODELIVERY_TELEMETRY_API_KEY` is set (it must be when security is enabled), the backend only accepts readings that carry it in the `X-Telemetry-Key` header; the simulator reads it from `TELEMETRY_API_KEY`. With security disabled and no key, the endpoint is open: restrict network access. A reading without `hubId` keeps the bike where it was, and the hub of a bike in use is never changed.

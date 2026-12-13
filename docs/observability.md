# Observability (ECO-54)

The optional `monitoring` Compose profile runs Prometheus, Blackbox Exporter and Grafana. Prometheus scrapes `/actuator/prometheus` every 30 seconds; Blackbox Exporter probes the frontend, backend health endpoint and PostgreSQL TCP port. Grafana provisions the dashboard and seven alert rules.

The backend exposes only `/actuator/health` and `/actuator/prometheus`. Its container has no published host port, and the public Nginx proxy blocks `/actuator`. When application security is enabled, other actuator paths are denied. Prometheus data is available to containers on the Compose network, so access to that network must be controlled.

## What the SLO panels measure

| Panel | Live measure | Configured target |
| --- | --- | --- |
| Reservation latency | p95 of `POST /api/reservations` HTTP request duration over 5 minutes | < 0.5 s |
| Telemetry processing | p95 of `TelemetryProcessingService.ingest` duration over 5 minutes, including failed and duplicate readings | < 5 s |
| API reliability | 5xx responses divided by all `/api/*` responses over 5 minutes | < 1% |

`ecodelivery_telemetry_processing_seconds` measures backend service execution. It does not include producer queueing, network transit, JSON parsing, or transaction commit after the service method returns. `ecodelivery_telemetry_lag_seconds` measures event age and serves a different purpose. The telemetry timer has a bounded `outcome` tag (`success` or `error`); the SLO query combines both outcomes.

The latency histograms use explicit buckets ending at 10 seconds. Values beyond that bucket are reported by `histogram_quantile` as 10 seconds, so the panels cannot show a larger p95. The alerts evaluate once a minute and fire after two minutes above the threshold. Windows with no matching traffic produce No Data; a separate alert detects failure to scrape backend metrics.

The D6 guideline requires dashboards and alerts on SLOs but does not set numeric targets. The configured values match the targets described in [the load-test guide](../ProjX/load-tests/README.md). Live panels show observed traffic only; they do **not** establish performance at 50 concurrent users or 10 telemetry readings per second. The k6 tests provide separate load evidence for SLO1 and SLO3; SLO2 still needs evidence at its specified telemetry rate.

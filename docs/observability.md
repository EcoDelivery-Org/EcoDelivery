# Observability

[Prometheus](../ProjX/monitoring/prometheus.yml) collects Spring Boot Actuator metrics every 30 seconds. [Blackbox Exporter](../ProjX/monitoring/blackbox.yml) checks service availability. The [Grafana dashboard](../ProjX/monitoring/grafana/dashboards/infrastructure.json) shows service availability, HTTP probe duration, SLO trends and telemetry ingestion rate.

![Grafana shows the frontend, backend and PostgreSQL as UP, with HTTP probe durations and availability history](images/observability/availability.png)

![Grafana shows reservation and telemetry processing p95 latency, the API 5xx error rate and telemetry ingestion rate](images/observability/slos.png)

## Alerts

Grafana evaluates seven alert rules in staging every minute. An alert fires when its condition persists for two minutes.

![Grafana lists four availability rules and three SLO rules, with no data for SLO1 at the time of capture](images/observability/alert-rules.png)

| Availability alert | Trigger |
| --- | --- |
| Frontend Down | The frontend fails to return HTTP 200. |
| Backend Down | `/actuator/health` fails to return HTTP 200 with status `UP`. |
| Database Probe Failed | The TCP probe cannot connect to PostgreSQL in staging. |
| Backend Metrics Scrape Down | Prometheus cannot collect metrics from `/actuator/prometheus`. |

In [production](../ProjX/monitoring/grafana/provisioning/alerting/availability.yml), the database probe checks the backend’s `/actuator/health/database` endpoint.

| SLO alert | Metric over the last five minutes | Trigger |
| --- | --- | --- |
| SLO1 · Reservation latency | 95th percentile of response times for `POST /api/reservations` | ≥ 500 ms |
| SLO2 · Telemetry processing | 95th percentile of time spent in [`TelemetryProcessingService.ingest()`](../ProjX/backend/src/main/java/pt/ua/tqs/ecodelivery/service/TelemetryProcessingService.java), including failed and duplicate readings | ≥ 5 s |
| SLO3 · API reliability | Share of `/api/*` responses with HTTP status 5xx | ≥ 1% |

SLO2 measures backend processing only. Network transit, request parsing and transaction commit fall outside the timer.

Both percentiles require at least 20 estimated observations in five minutes. SLO3 requires measurable API traffic. Grafana shows **No data** when the available samples cannot establish compliance.

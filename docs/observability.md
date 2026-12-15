# Observability (ECO-54 and ECO-61)

The optional `monitoring` Compose profile runs Prometheus, Blackbox Exporter and Grafana. Prometheus scrapes `/actuator/prometheus` every 30 seconds; Blackbox Exporter checks the frontend, backend and database in each environment. Grafana provisions the dashboard and seven alert rules per enabled environment.

Staging probes PostgreSQL directly on `db:5432`. Production uses the internal
`/actuator/health/database` group containing only the Spring Boot `db` indicator.
Blackbox requires HTTP 200 and UP. This checks access through the application
connection pool. A failed backend, a timeout or pool exhaustion can also
fail the database probe. Check backend availability and the private
PostgreSQL healthcheck before attributing an outage to the database.

Both backends expose `/actuator/health` and `/actuator/prometheus` internally.
Only production configures the additional database group. Neither backend publishes a host port, and the public Nginx proxy blocks `/actuator`. When application security is enabled, other actuator paths are denied. Prometheus data is available to containers on the Compose network, so access to that network must be controlled.

## Shared monitoring

Follow [deployment](deployment.md) to enable production observation. Select
one environment on the dashboard. Each PromQL selector filters before
aggregation. Historical samples without a label are excluded. Production
shows No data until observation is enabled. In Explore verify
`count by (environment) (up == 1)` returns four staging, four production
and one shared exporter. Check `probe_success` separately for three successful
probes in each environment. Repeat the examples below with the selected label.

Staging provisions the original seven rules. With the observation overlay
the deployment renders an independent production copy with separate UIDs,
folder and environment labels. Verify 14 rules across the two folders.
Keep Grafana, Prometheus and Blackbox internal. Restrict Docker network
membership since the observers can reach both environments.

In Grafana Alerting configure and test an approved contact point. Under
Notification policies match environment and severity, group by environment
and alertname, and configure separate handling for DatasourceNoData and
DatasourceError including fallback routing for missing labels. Verify a
controlled notification with the intended receiver and record delivery
and recovery. No contact credentials or delivery evidence are in Git.

## What the SLO panels measure

| Panel | Live measure | Configured target |
| --- | --- | --- |
| Reservation latency | p95 of `POST /api/reservations` HTTP request duration over 5 minutes | < 0.5 s |
| Telemetry processing | p95 of `TelemetryProcessingService.ingest` duration over 5 minutes, including failed and duplicate readings | < 5 s |
| API reliability | 5xx responses divided by all `/api/*` responses over 5 minutes | < 1% |

`ecodelivery_telemetry_processing_seconds` measures backend service execution. It does not include producer queueing, network transit, JSON parsing, or transaction commit after the service method returns. `ecodelivery_telemetry_lag_seconds` measures event age and serves a different purpose. The telemetry timer has a bounded `outcome` tag (`success` or `error`); the SLO query combines both outcomes.

## Reading the dashboard

The panels use a rolling five-minute window and a 30-second backend scrape interval. An instant stat shows the current window. Trends repeat that query over time and leave gaps. Blue is a measured value below the limit, red means the limit was reached or exceeded. A blank or grey No data state gives no verdict. Check the ingestion rate for light telemetry traffic.

* Both p95 panels and their alerts require an estimated increase of at least 20 in five minutes. Prometheus evaluates `increase()` per counter before summing across labels. This handles visible resets and retains measurable increments from series that disappeared during the window. It extrapolates to the window boundaries, so fewer than 20 directly observed events can qualify. The floor is a presentation policy only. The percentile uses bucket rates aggregated by `le`. Histograms end at 10 seconds before `+Inf`, so the estimate saturates at 10 seconds.
* A first HTTP 201 can create a series already at 1. Subsequent scrapes of 1 show zero growth. A single scrape cannot establish a rate. Repeating scrapes of a flat counter does not create observations. Each status and other label combination has its own baseline. SLO1 includes all responses for the reservation POST.
* SLO3 divides the summed 5xx rate by positive API traffic. Grafana formats the fraction once with `percentunit` on a 0 to 1 axis. An absent numerator with measurable traffic and no evidence of errors gives 0%. A missing or zero denominator gives No data.
* A measured 5xx fraction of at least 1% always remains visible while the backend scrape is healthy. For smaller fractions, including zero, a positive error counter with an uncertain baseline suppresses the entire result, even if a different status has measurable errors. A counter observed at zero has a baseline. For a counter positive throughout its sampled history, the query requires as many samples as the single backend target's `up` series in the window, a matching series at the five-minute offset, and either a change inside the window or a minimum equal to the offset value. This rejects a first positive sample at the left boundary, incomplete coverage and new positive status labels. It can leave gaps after a restart or missed scrape.
* These checks assume one backend target per environment and a common scrape schedule. The offset uses Prometheus lookback and sample counts cannot prove uninterrupted process identity. A restart followed by recovery to the same counter value between scrapes looks like an unchanged counter. Errors never exposed at scrape time and exact counts before a first sample cannot be recovered. Rates can therefore understate actual errors.
* All four queries require the current backend scrape to be up. Failed or missing scrapes, undefined rates and invalid quantiles give no result. Data can remain visible until Prometheus detects a failed scrape or marks a series stale.

Grafana evaluates the three SLO alerts every minute with a two-minute pending period at or above 0.5 s, 5 s or 0.01 respectively. They use the dashboard expressions, including the sample gates. No Data and Error have separate states. A separate rule watches backend scraping. This repository provisions no notification contact points or routing policies. Low traffic can produce routine `DatasourceNoData` alerts. Check effective routing and grouping separately from outage alerts before enabling notifications. Verify delivery independently.

## Validate locally and after deployment

The existing Repository Check job runs this suite on Ubuntu for pushes and pull requests. Run `python -B ProjX/scripts/test_monitoring.py` from the repository root with Python 3.10+ and Docker. It checks dashboard JSON and alert consistency and evaluates the actual expressions against synthetic scrapes in a temporary Prometheus 3.8.1 promtool container. It does not contact staging.

1. Confirm the deployed SHA, Grafana dashboard UID `ecodelivery-infrastructure` and all five initial Prometheus targets (nine after production observation). In Grafana Explore, use the provisioned Prometheus datasource. Check `up{job="ecodelivery-backend",environment="staging"}` and `probe_success`. Check the three availability stats and the four availability/scrape rules.
2. On an isolated QA dataset, use an eligible test courier and available bike. Make an authenticated `POST /api/reservations` with `courierId` and `bikeId`, then `POST /api/reservations/{id}/cancel` for that hold. Verify 201 and 200 respectively. Wait for a baseline scrape. Repeat at least 20 successful reserve/cancel pairs within five minutes and wait for another scrape. Use only disposable records. Do not start a rental.
3. Inspect the following instant queries. Confirm the method, URI, status, finite buckets including 0.5, and `+Inf`. Compare the estimated increase with 20, then compare the panel query in Explore with the stat at the same end time. If the count is rising but the percentile is absent, inspect the bucket rates and Grafana Query Inspector.

```promql
http_server_requests_seconds_count{environment="staging",method="POST",uri="/api/reservations"}
sum(increase(http_server_requests_seconds_count{environment="staging",method="POST",uri="/api/reservations"}[5m]))
sum by (le) (rate(http_server_requests_seconds_bucket{environment="staging",method="POST",uri="/api/reservations"}[5m]))
```

4. For SLO2 use the existing internal producer on a disposable bike with increasing timestamps. After baseline, send at least 20 additional readings in five minutes and allow another scrape. A single bike at one reading per 30 seconds cannot meet this display floor. Confirm ingestion rate and p95 separately. Keep the public proxy restrictions intact.
5. Check SLO3 against the Explore fraction. For example, 0.01 must display as 1%. Test nonzero errors with the synthetic suite, without inducing staging failures. After five idle minutes plus a refresh, affected panels should show gaps or neutral No data. Other API clients may keep SLO3 active. Inspect all three SLO rules for evaluation errors and record notification evidence separately.

The Product Specs call the reservation operation `POST /bookings`. The implemented endpoint is `POST /api/reservations`. Live panels cannot certify SLO1 or SLO3 under 50 concurrent users. Retain separate [k6 results](../ProjX/load-tests/README.md) for that load. SLO2 requires receipt through vehicle state update below five seconds at ten readings per second. The service p95 is a proxy. Collect separate integration evidence including committed state.

package pt.ua.tqs.ecodelivery.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.ValueAtPercentile;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * US07: API latency, API error rate and telemetry lag, kept as Micrometer meters. Counts and means
 * cover the time since the application started; the 95th percentiles cover roughly the last hour.
 */
@Component
public class ServiceMetrics {

    private final Timer apiRequests;
    private final Counter apiErrors;
    private final Timer telemetryLag;
    private final Timer telemetryProcessingSuccess;
    private final Timer telemetryProcessingError;

    public ServiceMetrics(MeterRegistry registry) {
        this.apiRequests = timer(registry, "ecodelivery.api.requests");
        this.apiErrors = registry.counter("ecodelivery.api.errors");
        this.telemetryLag = timer(registry, "ecodelivery.telemetry.lag");
        this.telemetryProcessingSuccess = processingTimer(registry, "success");
        this.telemetryProcessingError = processingTimer(registry, "error");
    }

    private static Timer timer(MeterRegistry registry, String name) {
        return Timer.builder(name)
                .publishPercentiles(0.95)
                .distributionStatisticExpiry(Duration.ofHours(1))
                .distributionStatisticBufferLength(6)
                .register(registry);
    }

    private static Timer processingTimer(MeterRegistry registry, String outcome) {
        return Timer.builder("ecodelivery.telemetry.processing")
                .description("Backend processing duration for telemetry ingestion")
                .tag("outcome", outcome)
                .serviceLevelObjectives(
                        Duration.ofMillis(5),
                        Duration.ofMillis(25),
                        Duration.ofMillis(100),
                        Duration.ofMillis(250),
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(10))
                .register(registry);
    }

    /** One API request; a server error (HTTP 5xx) also counts towards the error rate (SLO3). */
    public void recordApiRequest(Duration latency, int status) {
        apiRequests.record(latency);
        if (status >= 500) {
            apiErrors.increment();
        }
    }

    /** Delay between a telemetry reading and the update of the bike (event age). */
    public void recordTelemetryLag(Duration lag) {
        // A producer whose clock is ahead of ours would otherwise report a negative delay
        telemetryLag.record(lag.isNegative() ? Duration.ZERO : lag);
    }

    /** In-process backend duration of {@code TelemetryProcessingService.ingest} (SLO2 proxy). */
    public void recordTelemetryProcessing(Duration duration, boolean success) {
        Duration safeDuration = duration.isNegative() ? Duration.ZERO : duration;
        (success ? telemetryProcessingSuccess : telemetryProcessingError).record(safeDuration);
    }

    public Snapshot snapshot() {
        long requests = apiRequests.count();
        long readings = telemetryLag.count();
        return new Snapshot(requests,
                requests == 0 ? null : apiErrors.count() / requests,
                requests == 0 ? null : apiRequests.mean(TimeUnit.MILLISECONDS),
                requests == 0 ? null : p95Millis(apiRequests),
                readings,
                readings == 0 ? null : telemetryLag.mean(TimeUnit.MILLISECONDS),
                readings == 0 ? null : p95Millis(telemetryLag));
    }

    private static Double p95Millis(Timer timer) {
        ValueAtPercentile[] values = timer.takeSnapshot().percentileValues();
        return values.length == 0 ? null : values[0].value(TimeUnit.MILLISECONDS);
    }

    /** Values are {@code null} while nothing has been measured. */
    public record Snapshot(long apiRequests, Double apiErrorRate, Double apiLatencyMeanMs, Double apiLatencyP95Ms,
                           long telemetryReadings, Double telemetryLagMeanMs, Double telemetryLagP95Ms) {
    }
}

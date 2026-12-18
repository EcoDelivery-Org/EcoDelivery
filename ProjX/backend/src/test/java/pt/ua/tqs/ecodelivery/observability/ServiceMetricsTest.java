package pt.ua.tqs.ecodelivery.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ServiceMetricsTest {

    private final ServiceMetrics metrics = new ServiceMetrics(new SimpleMeterRegistry());

    @Test
    void nothingMeasuredYet() {
        assertThat(metrics.snapshot())
                .isEqualTo(new ServiceMetrics.Snapshot(0, null, null, null, 0, null, null));
    }

    @Test
    @DisplayName("US07: only server errors count towards the error rate")
    void latencyAndErrorRate() {
        metrics.recordApiRequest(Duration.ofMillis(100), 200);
        metrics.recordApiRequest(Duration.ofMillis(100), 404);
        metrics.recordApiRequest(Duration.ofMillis(100), 409);
        metrics.recordApiRequest(Duration.ofMillis(300), 500);

        ServiceMetrics.Snapshot snapshot = metrics.snapshot();

        assertThat(snapshot.apiRequests()).isEqualTo(4);
        assertThat(snapshot.apiErrorRate()).isEqualTo(0.25);
        assertThat(snapshot.apiLatencyMeanMs()).isCloseTo(150, within(0.001));
        // percentiles come from a histogram, so they are approximate
        assertThat(snapshot.apiLatencyP95Ms()).isCloseTo(300, within(30.0));
    }

    @Test
    void telemetryLagIsNeverNegative() {
        metrics.recordTelemetryLag(Duration.ofSeconds(-5));
        metrics.recordTelemetryLag(Duration.ofSeconds(2));

        assertThat(metrics.snapshot().telemetryReadings()).isEqualTo(2);
        assertThat(metrics.snapshot().telemetryLagMeanMs()).isCloseTo(1000, within(0.001));
    }

    @Test
    void telemetryProcessingTimerSeparatesOutcomesAndExportsPrometheusBuckets() {
        PrometheusMeterRegistry prometheus = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        ServiceMetrics promMetrics = new ServiceMetrics(prometheus);

        promMetrics.recordTelemetryProcessing(Duration.ofMillis(-10), true);
        promMetrics.recordTelemetryProcessing(Duration.ofMillis(40), true);
        promMetrics.recordTelemetryProcessing(Duration.ofMillis(15), false);

        Timer successTimer = prometheus.find("ecodelivery.telemetry.processing").tag("outcome", "success").timer();
        Timer errorTimer = prometheus.find("ecodelivery.telemetry.processing").tag("outcome", "error").timer();
        assertThat(successTimer).isNotNull();
        assertThat(errorTimer).isNotNull();
        assertThat(successTimer.count()).isEqualTo(2);
        assertThat(successTimer.totalTime(java.util.concurrent.TimeUnit.MILLISECONDS)).isCloseTo(40.0, within(0.01));
        assertThat(errorTimer.count()).isEqualTo(1);

        String scrape = prometheus.scrape();
        assertThat(scrape).contains("ecodelivery_telemetry_processing_seconds_bucket{outcome=\"success\",le=\"5.0\"} 2");
        assertThat(scrape).contains("ecodelivery_telemetry_processing_seconds_bucket{outcome=\"error\",le=\"5.0\"} 1");
    }

    @Test
    @DisplayName("US07: a request that ends in an unhandled exception counts as a server error")
    void filterCountsUnhandledExceptions() {
        FilterChain failing = (request, response) -> {
            throw new ServletException("boom");
        };
        ApiMetricsFilter filter = new ApiMetricsFilter(metrics);

        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest("GET", "/api/bikes"),
                new MockHttpServletResponse(), failing)).isInstanceOf(ServletException.class);

        assertThat(metrics.snapshot().apiErrorRate()).isEqualTo(1.0);
    }
}

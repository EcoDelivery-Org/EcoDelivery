package pt.ua.tqs.ecodelivery.observability;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** Registers the API metrics filter ahead of the security filters and bounds HTTP URI tag cardinality. */
@Configuration
public class ObservabilityConfiguration {

    private static final int MAX_HTTP_URI_TAGS = 100;

    @Bean
    FilterRegistrationBean<ApiMetricsFilter> apiMetricsFilter(ServiceMetrics metrics) {
        FilterRegistrationBean<ApiMetricsFilter> registration =
                new FilterRegistrationBean<>(new ApiMetricsFilter(metrics));
        registration.addUrlPatterns("/api/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    MeterFilter httpServerUriCardinalityFilter() {
        return MeterFilter.maximumAllowableTags("http.server.requests", "uri", MAX_HTTP_URI_TAGS,
                new MeterFilter() {
                    @Override
                    public Meter.Id map(Meter.Id id) {
                        return id.withTag(io.micrometer.core.instrument.Tag.of("uri", "OVERFLOW"));
                    }
                });
    }
}

package pt.ua.tqs.ecodelivery.observability;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** Registers the API metrics filter ahead of the security filters, so refused requests count too. */
@Configuration
public class ObservabilityConfiguration {

    @Bean
    FilterRegistrationBean<ApiMetricsFilter> apiMetricsFilter(ServiceMetrics metrics) {
        FilterRegistrationBean<ApiMetricsFilter> registration =
                new FilterRegistrationBean<>(new ApiMetricsFilter(metrics));
        registration.addUrlPatterns("/api/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}

package pt.ua.tqs.ecodelivery.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.springframework.web.filter.OncePerRequestFilter;

/** US07: measures the latency and outcome of every API request. */
public class ApiMetricsFilter extends OncePerRequestFilter {

    private final ServiceMetrics metrics;

    public ApiMetricsFilter(ServiceMetrics metrics) {
        this.metrics = metrics;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        boolean completed = false;
        try {
            chain.doFilter(request, response);
            completed = true;
        } finally {
            // An exception that escapes the chain becomes a 500 only after this filter has returned
            metrics.recordApiRequest(Duration.ofNanos(System.nanoTime() - start),
                    completed ? response.getStatus() : HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }
}

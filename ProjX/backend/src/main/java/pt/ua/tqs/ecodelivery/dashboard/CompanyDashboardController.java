package pt.ua.tqs.ecodelivery.dashboard;

import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse;
import pt.ua.tqs.ecodelivery.security.AuthenticatedUser;

/** REST boundary for the KPI and SLA dashboard of the institutional clients (US07). */
@RestController
@RequestMapping("/api/companies/{companyId}/dashboard")
public class CompanyDashboardController {

    private final CompanyDashboardService service;

    public CompanyDashboardController(CompanyDashboardService service) {
        this.service = service;
    }

    /** GET /api/companies/{companyId}/dashboard?from=2026-11-01&amp;to=2026-11-30 */
    @GetMapping
    public CompanyDashboardResponse dashboard(
            @PathVariable Long companyId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        AuthenticatedUser.requireCompanyId(companyId);
        return service.dashboard(companyId, from, to);
    }
}

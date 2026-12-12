package pt.ua.tqs.ecodelivery.dashboard;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.observability.ServiceMetrics;

@WebMvcTest(CompanyDashboardController.class)
class CompanyDashboardControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private CompanyDashboardService service;

    @Test
    void returnsTheDashboardForTheRequestedPeriod() throws Exception {
        LocalDate day = LocalDate.parse("2026-12-01");
        when(service.dashboard(1L, day, day)).thenReturn(new CompanyDashboardResponse(1L, "EcoCargo", day, day,
                new CompanyDashboardResponse.Utilization(0.25, 6, 24),
                new CompanyDashboardResponse.Availability(1.0, 1, 1),
                new CompanyDashboardResponse.Usage(2, 2.0, List.of(new CompanyDashboardResponse.DailyUses(day, 2))),
                new CompanyDashboardResponse.Maintenance(0, null, 0, 0, null),
                new CompanyDashboardResponse.Costs(new BigDecimal("5.00"), new BigDecimal("4.50"),
                        new BigDecimal("9.50"), new BigDecimal("3.00")),
                new ServiceMetrics.Snapshot(10, 0.1, 20.0, 50.0, 0, null, null)));

        mockMvc.perform(get("/api/companies/1/dashboard?from=2026-12-01&to=2026-12-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.utilization.rate", is(0.25)))
                .andExpect(jsonPath("$.availability.vehiclesInService", is(1)))
                .andExpect(jsonPath("$.usage.perDay[0].date", is("2026-12-01")))
                .andExpect(jsonPath("$.maintenance.slaComplianceRate", nullValue()))
                .andExpect(jsonPath("$.costs.total", is(9.50)))
                .andExpect(jsonPath("$.costs.owed", is(3.00)))
                .andExpect(jsonPath("$.serviceMetrics.apiErrorRate", is(0.1)));
    }

    @Test
    void unknownCompanyIs404() throws Exception {
        when(service.dashboard(9L, null, null)).thenThrow(new ResourceNotFoundException("Company 9 not found"));
        mockMvc.perform(get("/api/companies/9/dashboard")).andExpect(status().isNotFound());
    }

    @Test
    void malformedDateIs400() throws Exception {
        mockMvc.perform(get("/api/companies/1/dashboard?from=yesterday")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}

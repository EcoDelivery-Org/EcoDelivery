package pt.ua.tqs.ecodelivery.policy;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.tqs.ecodelivery.dto.CompanyPolicyRequest;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;

@WebMvcTest(CompanyPolicyController.class)
class CompanyPolicyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CompanyPolicyService service;

    private static EffectivePolicy policy(int minutes, boolean customized) {
        return new EffectivePolicy(7L, Duration.ofMinutes(minutes), new BigDecimal("10.00"),
            new BigDecimal("0.10"), 1, 20, customized,
            customized ? LocalDateTime.of(2026, 11, 30, 10, 0) : null,
            customized ? minutes : null, null, null, null);
    }

    @Test
    @DisplayName("GET /api/companies/{id}/policy - returns the effective policy in minutes (US13)")
    void getPolicy() throws Exception {
        when(service.getPolicy(7L)).thenReturn(policy(240, false));

        mockMvc.perform(get("/api/companies/7/policy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId", is(7)))
                .andExpect(jsonPath("$.maxUsageDurationMinutes", is(240)))
                .andExpect(jsonPath("$.depositAmount", is(10.0)))
                .andExpect(jsonPath("$.overtimeRatePerMinute", is(0.1)))
                .andExpect(jsonPath("$.maxActiveReservationsPerCourier", is(1)))
                .andExpect(jsonPath("$.minBatteryLevel", is(20)))
                .andExpect(jsonPath("$.depositRequired", is(true)))
                .andExpect(jsonPath("$.configuredMaxUsageDurationMinutes").doesNotExist())
                .andExpect(jsonPath("$.customized", is(false)));
    }

    @Test
    @DisplayName("GET /api/companies/{id}/policy - unknown company returns 404 (US13)")
    void getUnknown() throws Exception {
        when(service.getPolicy(99L)).thenThrow(new ResourceNotFoundException("Company 99 not found"));

        mockMvc.perform(get("/api/companies/99/policy")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("PUT /api/companies/{id}/policy - stores the company values and returns the new policy (US13)")
    void updatePolicy() throws Exception {
        when(service.updatePolicy(eq(7L), any(CompanyPolicyRequest.class))).thenReturn(policy(360, true));

        mockMvc.perform(put("/api/companies/7/policy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxUsageDurationMinutes\":360}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxUsageDurationMinutes", is(360)))
                .andExpect(jsonPath("$.configuredMaxUsageDurationMinutes", is(360)))
                .andExpect(jsonPath("$.customized", is(true)));
        verify(service).updatePolicy(7L, new CompanyPolicyRequest(360, null, null, null));
    }

    @Test
    @DisplayName("PUT /api/companies/{id}/policy - invalid values return 400 and nothing is stored (US13)")
    void rejectsInvalidValues() throws Exception {
        for (String body : new String[] {
                "{\"maxUsageDurationMinutes\":0}",
                "{\"maxUsageDurationMinutes\":-30}",
                "{\"depositAmount\":-1}",
                "{\"overtimeRatePerMinute\":-0.1}",
                "{\"maxActiveReservationsPerCourier\":0}"}) {
            mockMvc.perform(put("/api/companies/7/policy").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verify(service, never()).updatePolicy(any(), any());
    }

    @Test
    @DisplayName("DELETE /api/companies/{id}/policy - goes back to the defaults (US13)")
    void resetPolicy() throws Exception {
        when(service.resetPolicy(7L)).thenReturn(policy(240, false));

        mockMvc.perform(delete("/api/companies/7/policy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customized", is(false)));
    }
}

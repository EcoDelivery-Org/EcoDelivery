package pt.ua.tqs.ecodelivery.policy;

import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;

/** The rules a courier sees in the web app before reserving or starting a session (US15, US13, BR1). */
@WebMvcTest(CourierPolicyController.class)
class CourierPolicyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CourierRepository courierRepository;
    @MockitoBean
    private CompanyPolicyService companyPolicies;
    @MockitoBean
    private PolicyService platformPolicy;

    private Courier courier() {
        Courier courier = new Courier();
        courier.setName("Alex");
        ReflectionTestUtils.setField(courier, "id", 10L);
        return courier;
    }

    @Test
    @DisplayName("GET /api/couriers/{id}/policy - the courier sees their company's deposit and limits")
    void returnsTheCompanyPolicyInForce() throws Exception {
        Courier courier = courier();
        when(courierRepository.findById(10L)).thenReturn(Optional.of(courier));
        when(companyPolicies.forCourier(courier)).thenReturn(new EffectivePolicy(7L, Duration.ofMinutes(90),
                new BigDecimal("15.00"), new BigDecimal("0.20"), 1, 25, true, null, 90, null, null, null));
        when(platformPolicy.getHoldDuration()).thenReturn(Duration.ofMinutes(15));
        when(platformPolicy.getStartWindowTolerance()).thenReturn(Duration.ofMinutes(15));

        mockMvc.perform(get("/api/couriers/10/policy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courierId", is(10)))
                .andExpect(jsonPath("$.companyId", is(7)))
                .andExpect(jsonPath("$.minBatteryLevel", is(25)))
                .andExpect(jsonPath("$.depositAmount", is(15.00)))
                .andExpect(jsonPath("$.depositRequired", is(true)))
                .andExpect(jsonPath("$.maxUsageDurationMinutes", is(90)))
                .andExpect(jsonPath("$.overtimeRatePerMinute", is(0.20)))
                .andExpect(jsonPath("$.holdDurationMinutes", is(15)))
                .andExpect(jsonPath("$.startWindowMinutes", is(15)));
    }

    @Test
    @DisplayName("GET /api/couriers/{id}/policy - with no deposit configured, none is required (BR8)")
    void noDepositWhenAmountIsZero() throws Exception {
        Courier courier = courier();
        when(courierRepository.findById(10L)).thenReturn(Optional.of(courier));
        when(companyPolicies.forCourier(courier)).thenReturn(new EffectivePolicy(null, Duration.ofHours(4),
                BigDecimal.ZERO, new BigDecimal("0.10"), 1, 20, false, null, null, null, null, null));
        when(platformPolicy.getHoldDuration()).thenReturn(Duration.ofMinutes(15));
        when(platformPolicy.getStartWindowTolerance()).thenReturn(Duration.ofMinutes(15));

        mockMvc.perform(get("/api/couriers/10/policy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.depositRequired", is(false)))
                .andExpect(jsonPath("$.maxUsageDurationMinutes", is(240)));
    }

    @Test
    @DisplayName("GET /api/couriers/{id}/policy - unknown courier returns 404")
    void unknownCourier() throws Exception {
        when(courierRepository.findById(99L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/couriers/99/policy"))
                .andExpect(status().isNotFound());
    }
}

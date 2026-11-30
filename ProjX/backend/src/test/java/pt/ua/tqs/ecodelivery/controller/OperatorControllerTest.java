package pt.ua.tqs.ecodelivery.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.tqs.ecodelivery.maintenance.MaintenanceService;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.dto.TelemetryAlertResponse;
import pt.ua.tqs.ecodelivery.service.TelemetryAlertService;
import java.time.Instant;
import java.util.List;
import pt.ua.tqs.ecodelivery.service.BikeService;
import pt.ua.tqs.ecodelivery.service.HubService;

import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OperatorController.class)
class OperatorControllerTest {
    @Autowired private MockMvc mockMvc;
    @MockitoBean private BikeService bikeService;
    @MockitoBean private HubService hubService;
    @MockitoBean private MaintenanceService maintenanceService;
    @MockitoBean private TelemetryAlertService telemetryAlertService;

    @Test
    void telemetryAlertsExposeCurrentWarnings() throws Exception {
        when(telemetryAlertService.activeAlerts()).thenReturn(List.of(
                new TelemetryAlertResponse(1L, "EB-1", TelemetryAlertResponse.Type.HARDWARE_FAULT,
                        19, 2L, "Central", Instant.parse("2026-11-26T14:00:00Z"), "Hardware fault reported")));
        mockMvc.perform(get("/api/operator/telemetry/alerts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].bikeId", is(1)))
                .andExpect(jsonPath("$[0].type", is("HARDWARE_FAULT")))
                .andExpect(jsonPath("$[0].hubName", is("Central")));
    }

    @Test
    void telemetryAlertsReturnEmptyArray() throws Exception {
        when(telemetryAlertService.activeAlerts()).thenReturn(List.of());
        mockMvc.perform(get("/api/operator/telemetry/alerts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void activationReturnsUpdatedBike() throws Exception {
        Bike bike = new Bike("EB-1", "Cargo", 60, 80, BikeStatus.AVAILABLE, true, null);
        bike.setId(1L);
        when(bikeService.activate(1L)).thenReturn(bike);
        mockMvc.perform(post("/api/operator/bikes/1/activate"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active", is(true)));
    }

    @Test
    void deactivationReturnsUpdatedBike() throws Exception {
        Bike bike = new Bike("EB-1", "Cargo", 60, 80, BikeStatus.AVAILABLE, false, null);
        bike.setId(1L);
        when(bikeService.deactivate(1L)).thenReturn(bike);
        mockMvc.perform(post("/api/operator/bikes/1/deactivate"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active", is(false)));
    }
}

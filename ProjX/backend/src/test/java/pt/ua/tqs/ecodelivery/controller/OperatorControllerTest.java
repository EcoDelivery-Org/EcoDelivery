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
import pt.ua.tqs.ecodelivery.service.FleetDashboardService;
import pt.ua.tqs.ecodelivery.dto.FleetStatusResponse;
import pt.ua.tqs.ecodelivery.model.TicketStatus;
import pt.ua.tqs.ecodelivery.model.TicketPriority;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;
import java.util.Map;
import java.util.List;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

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

    @MockitoBean private FleetDashboardService dashboardService;

    @Test
    void fleetStatusReturnsPersistedAggregates() throws Exception {
        when(dashboardService.currentStatus()).thenReturn(new FleetStatusResponse(
                Map.of(BikeStatus.AVAILABLE, 2L, BikeStatus.IN_USE, 1L), 0, 3, 1, 1, 1,
                Map.of(TicketStatus.OPEN, 0L)));
        mockMvc.perform(get("/api/operator/fleet-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalVehicles", is(3)))
                .andExpect(jsonPath("$.activeRentals", is(1)))
                .andExpect(jsonPath("$.inactiveVehicles", is(1)))
                .andExpect(jsonPath("$.bikesByStatus.AVAILABLE", is(2)));
    }

    @Test
    void openTicketsReturnsEmptyList() throws Exception {
        when(maintenanceService.findOpenTickets()).thenReturn(List.of());
        mockMvc.perform(get("/api/operator/tickets/open"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()", is(0)));
    }

    @Test
    void openTicketsPreservePriorityStatusAndOptionalFields() throws Exception {
        Bike bike = new Bike("EB-1", "Cargo", 60, 80, BikeStatus.MAINTENANCE, true, null);
        bike.setId(7L);
        MaintenanceTicket ticket = new MaintenanceTicket();
        ticket.setBike(bike);
        ticket.setStatus(TicketStatus.OPEN);
        ticket.setPriority(TicketPriority.HIGH);
        when(maintenanceService.findOpenTickets()).thenReturn(List.of(ticket));

        mockMvc.perform(get("/api/operator/tickets/open"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].bikeId", is(7)))
                .andExpect(jsonPath("$[0].status", is("OPEN")))
                .andExpect(jsonPath("$[0].priority", is("HIGH")))
                .andExpect(jsonPath("$[0].technician").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$[0].slaDeadline").value(org.hamcrest.Matchers.nullValue()));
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

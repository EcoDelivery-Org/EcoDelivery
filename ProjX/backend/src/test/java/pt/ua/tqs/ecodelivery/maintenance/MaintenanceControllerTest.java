package pt.ua.tqs.ecodelivery.maintenance;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.DefectCategory;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;
import pt.ua.tqs.ecodelivery.model.TicketPriority;
import pt.ua.tqs.ecodelivery.model.TicketStatus;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MaintenanceController.class)
class MaintenanceControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private MaintenanceService maintenanceService;

    private MaintenanceTicket ticket(TicketStatus status, String technician) {
        Bike bike = new Bike("EB-1", "Cargo", 60, 80, BikeStatus.MAINTENANCE, true, null);
        bike.setId(1L);
        MaintenanceTicket t = new MaintenanceTicket();
        t.setBike(bike);
        t.setDescription("Battery swollen");
        t.setDefectCategory(DefectCategory.BATTERY);
        t.setPriority(TicketPriority.HIGH);
        t.setStatus(status);
        t.setTechnician(technician);
        t.setOpenedAt(LocalDateTime.of(2026, 11, 20, 10, 0));
        t.setSlaDeadline(LocalDateTime.of(2026, 11, 20, 14, 0));
        return t;
    }

    @Test
    void openTicketReturnsCreatedTicket() throws Exception {
        when(maintenanceService.openTicket(any())).thenReturn(ticket(TicketStatus.ASSIGNED, "daniel"));

        mockMvc.perform(post("/api/maintenance/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bikeId\":1,\"description\":\"Battery swollen\",\"priority\":\"HIGH\","
                                + "\"defectCategory\":\"BATTERY\",\"technician\":\"daniel\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bikeId", is(1)))
                .andExpect(jsonPath("$.defectCategory", is("BATTERY")))
                .andExpect(jsonPath("$.status", is("ASSIGNED")))
                .andExpect(jsonPath("$.technician", is("daniel")))
                .andExpect(jsonPath("$.slaDeadline", is("2026-11-20T14:00:00")));
    }

    @Test
    void openTicketMapsBusinessRuleTo409() throws Exception {
        when(maintenanceService.openTicket(any())).thenThrow(new BusinessRuleException("Bike 1 is retired"));

        mockMvc.perform(post("/api/maintenance/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bikeId\":1,\"description\":\"x\",\"priority\":\"LOW\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void openTicketMapsInvalidInputTo400() throws Exception {
        when(maintenanceService.openTicket(any())).thenThrow(new IllegalArgumentException("bad"));

        mockMvc.perform(post("/api/maintenance/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bikeId\":1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void technicianFeedIsFilteredByTechnicianAndStatus() throws Exception {
        when(maintenanceService.findTickets(TicketStatus.ASSIGNED, "daniel"))
                .thenReturn(List.of(ticket(TicketStatus.ASSIGNED, "daniel")));

        mockMvc.perform(get("/api/maintenance/tickets?status=ASSIGNED&technician=daniel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].technician", is("daniel")));
    }

    @Test
    void slaBreachesEndpointReturnsTicketResponses() throws Exception {
        when(maintenanceService.findSlaBreaches()).thenReturn(List.of(ticket(TicketStatus.OPEN, null)));

        mockMvc.perform(get("/api/maintenance/tickets/sla-breaches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].bikeId", is(1)))
                .andExpect(jsonPath("$[0].defectCategory", is("BATTERY")))
                .andExpect(jsonPath("$[0].status", is("OPEN")));
    }

    @Test
    void startEndpointMovesTicketInProgress() throws Exception {
        MaintenanceTicket t = ticket(TicketStatus.IN_PROGRESS, "daniel");
        t.setStartedAt(LocalDateTime.of(2026, 11, 20, 11, 0));
        when(maintenanceService.startWork(3L, "daniel")).thenReturn(t);

        mockMvc.perform(patch("/api/maintenance/tickets/3/start?technician=daniel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("IN_PROGRESS")))
                .andExpect(jsonPath("$.startedAt", is("2026-11-20T11:00:00")));
    }

    @Test
    void completeEndpointReportsReturnToService() throws Exception {
        MaintenanceTicket t = ticket(TicketStatus.CLOSED, "daniel");
        t.setResolution("Battery replaced");
        t.setPartsReplaced("battery");
        Bike bike = t.getBike();
        bike.setStatus(BikeStatus.AVAILABLE);
        when(maintenanceService.completeTicket(eq(3L), any()))
                .thenReturn(new TicketCompletion(t, bike, true, List.of()));

        mockMvc.perform(post("/api/maintenance/tickets/3/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technician\":\"daniel\",\"resolution\":\"Battery replaced\","
                                + "\"partsReplaced\":\"battery\",\"batteryLevel\":95,\"faultResolved\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticket.status", is("CLOSED")))
                .andExpect(jsonPath("$.ticket.partsReplaced", is("battery")))
                .andExpect(jsonPath("$.bikeStatus", is("AVAILABLE")))
                .andExpect(jsonPath("$.returnedToService", is(true)))
                .andExpect(jsonPath("$.blockers", hasSize(0)));
    }

    @Test
    void completeEndpointListsBlockersWhenBikeStaysInMaintenance() throws Exception {
        MaintenanceTicket t = ticket(TicketStatus.CLOSED, "daniel");
        when(maintenanceService.completeTicket(eq(3L), any()))
                .thenReturn(new TicketCompletion(t, t.getBike(), false, List.of("Battery level 10% is below the minimum required")));

        mockMvc.perform(post("/api/maintenance/tickets/3/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technician\":\"daniel\",\"resolution\":\"Checked\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bikeStatus", is("MAINTENANCE")))
                .andExpect(jsonPath("$.returnedToService", is(false)))
                .andExpect(jsonPath("$.blockers[0]", is("Battery level 10% is below the minimum required")));
    }

    @Test
    void completeEndpointValidatesBodyAndMapsErrors() throws Exception {
        mockMvc.perform(post("/api/maintenance/tickets/3/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technician\":\"\",\"resolution\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/maintenance/tickets/3/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technician\":\"d\",\"resolution\":\"x\",\"batteryLevel\":101}"))
                .andExpect(status().isBadRequest());

        when(maintenanceService.completeTicket(eq(3L), any())).thenThrow(new BusinessRuleException("assigned to rui"));
        mockMvc.perform(post("/api/maintenance/tickets/3/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technician\":\"daniel\",\"resolution\":\"x\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void assignEndpointReturnsAssignedTicket() throws Exception {
        when(maintenanceService.assignTechnician(3L, "daniel")).thenReturn(ticket(TicketStatus.ASSIGNED, "daniel"));

        mockMvc.perform(patch("/api/maintenance/tickets/3/assign?technician=daniel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ASSIGNED")));
    }
}

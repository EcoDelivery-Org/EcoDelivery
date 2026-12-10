package pt.ua.tqs.ecodelivery.reservation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.tqs.ecodelivery.dto.DockingRequest;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;

import java.time.LocalDateTime;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DockingController.class)
@DisplayName("DockingController — the dock reports a returned bike (US 11)")
class DockingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SessionService sessionService;

    @MockitoBean
    private pt.ua.tqs.ecodelivery.policy.PolicyService policyService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private Reservation completed;

    @BeforeEach
    void setUp() {
        Hub startHub = StartFixtures.withId(new Hub(), 1L);
        Hub returnHub = StartFixtures.withId(new Hub(), 2L);
        Courier courier = StartFixtures.withId(new Courier(), 10L);
        Bike bike = StartFixtures.withId(new Bike(), 100L);
        bike.setStatus(BikeStatus.AVAILABLE);
        bike.setCurrentHub(returnHub);

        completed = new Reservation();
        completed.setCourier(courier);
        completed.setBike(bike);
        completed.setStartHub(startHub);
        completed.setEndHub(returnHub);
        completed.setActualStart(LocalDateTime.of(2026, 11, 23, 7, 30));
        completed.setActualEnd(LocalDateTime.of(2026, 11, 23, 10, 0));
        completed.setStatus(ReservationStatus.COMPLETED);
        StartFixtures.withId(completed, 1000L);
    }

    private String body(Long bikeId, Integer batteryLevel) throws Exception {
        return objectMapper.writeValueAsString(new DockingRequest(bikeId, batteryLevel));
    }

    @Test
    @DisplayName("PROP-12: POST /api/hubs/{hubId}/docked ends the session and returns 200 OK with it")
    void docked_returnsCompletedSession() throws Exception {
        when(sessionService.returnBike(2L, 100L, 35)).thenReturn(completed);

        mockMvc.perform(post("/api/hubs/2/docked")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(100L, 35)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(1000)))
                .andExpect(jsonPath("$.bikeId", is(100)))
                .andExpect(jsonPath("$.startHubId", is(1)))
                .andExpect(jsonPath("$.endHubId", is(2)))
                .andExpect(jsonPath("$.status", is("COMPLETED")));
    }

    @Test
    @DisplayName("DEC-23: an unknown hub or bike returns 404 Not Found")
    void docked_unknownHubOrBike_returns404() throws Exception {
        when(sessionService.returnBike(99L, 100L, 35)).thenThrow(new ResourceNotFoundException("Hub 99 not found"));

        mockMvc.perform(post("/api/hubs/99/docked")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(100L, 35)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DEC-23: a broken business rule (no session in use, hub full) returns 409 Conflict")
    void docked_businessRuleBroken_returns409() throws Exception {
        when(sessionService.returnBike(2L, 100L, 35))
                .thenThrow(new BusinessRuleException("Hub 'Aveiro Estação' is at maximum capacity (10)"));

        mockMvc.perform(post("/api/hubs/2/docked")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(100L, 35)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", is("Hub 'Aveiro Estação' is at maximum capacity (10)")));
    }

    @ParameterizedTest(name = "battery {0} % returns 400")
    @ValueSource(ints = {-1, 101})
    @DisplayName("DEC-25: a battery level outside 0–100 returns 400 Bad Request and the session is not ended")
    void docked_batteryOutOfRange_returns400(int batteryLevel) throws Exception {
        mockMvc.perform(post("/api/hubs/2/docked")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(100L, batteryLevel)))
                .andExpect(status().isBadRequest());

        verify(sessionService, never()).returnBike(anyLong(), anyLong(), anyInt());
    }

    @Test
    @DisplayName("DEC-10: a report without the bike or its battery level returns 400 Bad Request")
    void docked_incompleteReport_returns400() throws Exception {
        mockMvc.perform(post("/api/hubs/2/docked")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(null, 35)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/hubs/2/docked")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(100L, null)))
                .andExpect(status().isBadRequest());

        verify(sessionService, never()).returnBike(anyLong(), anyLong(), anyInt());
    }
}

package pt.ua.tqs.ecodelivery.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.dto.BikeRequest;
import pt.ua.tqs.ecodelivery.dto.DockingRequest;
import pt.ua.tqs.ecodelivery.dto.HubRequest;
import pt.ua.tqs.ecodelivery.dto.ImmediateUseRequest;
import pt.ua.tqs.ecodelivery.dto.ReservationRequest;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;

import jakarta.persistence.EntityManager;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("US 11 Integration Test: Vehicle Usage End and Return")
class VehicleReturnIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EntityManager entityManager;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private Long startHubId;
    private Long returnHubId;
    private Long bikeId;
    private Long courierId;

    @BeforeEach
    void setUp() throws Exception {
        startHubId = createHub("Hub Central Aveiro", 10);
        // A single dock, so one more bike makes it full (BR5)
        returnHubId = createHub("Hub Estação Aveiro", 1);
        bikeId = createBike("EB-RET-01", startHubId);

        Company company = new Company();
        company.setName("EcoSpeed Logistics");
        entityManager.persist(company);

        Courier courier = new Courier();
        courier.setName("Courier Bruno");
        courier.setEmail("bruno@ecospeed.pt");
        courier.setCompany(company);
        entityManager.persist(courier);
        courierId = courier.getId();

        entityManager.flush();
    }

    private Long createHub(String name, int capacity) throws Exception {
        String res = mockMvc.perform(post("/api/hubs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new HubRequest(name, "Aveiro", capacity, 40.64, -8.65))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(res).get("id").asLong();
    }

    private Long createBike(String serialNumber, Long hubId) throws Exception {
        BikeRequest request = new BikeRequest(serialNumber, "City Cargo Pro", 60.0, hubId, 90, BikeStatus.AVAILABLE);
        String res = mockMvc.perform(post("/api/bikes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(res).get("id").asLong();
    }

    private Long startSession() throws Exception {
        String res = mockMvc.perform(post("/api/reservations/immediate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ImmediateUseRequest(courierId, bikeId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is("IN_USE")))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(res).get("id").asLong();
    }

    private ResultActions dock(Long hubId, Long dockedBikeId, int batteryLevel) throws Exception {
        return mockMvc.perform(post("/api/hubs/" + hubId + "/docked")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new DockingRequest(dockedBikeId, batteryLevel))));
    }

    /** PROP-10: after a rejected return the session is still in use and the bike still out of any hub. */
    private void assertSessionStillInUse(Long sessionId) throws Exception {
        mockMvc.perform(get("/api/reservations/" + sessionId))
                .andExpect(jsonPath("$.status", is("IN_USE")))
                .andExpect(jsonPath("$.actualEnd", nullValue()));
        mockMvc.perform(get("/api/bikes/" + bikeId))
                .andExpect(jsonPath("$.status", is("IN_USE")))
                .andExpect(jsonPath("$.hubId", nullValue()))
                .andExpect(jsonPath("$.batteryLevel", is(90)));
    }

    @Test
    @DisplayName("US 11 Acceptance Flow: docking the bike at another hub ends the session and the bike becomes available there")
    void bikeDockedAtAnotherHubEndsTheSession() throws Exception {
        Long sessionId = startSession();

        // DEC-10, DEC-12: the dock at a different hub reports the bike
        dock(returnHubId, bikeId, 35)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(sessionId.intValue())))
                .andExpect(jsonPath("$.status", is("COMPLETED")))
                .andExpect(jsonPath("$.startHubId", is(startHubId.intValue())))
                .andExpect(jsonPath("$.endHubId", is(returnHubId.intValue())))
                .andExpect(jsonPath("$.actualEnd", notNullValue()));

        // DEC-15: available at the return hub with the reported battery level
        mockMvc.perform(get("/api/bikes/" + bikeId))
                .andExpect(jsonPath("$.status", is("AVAILABLE")))
                .andExpect(jsonPath("$.hubId", is(returnHubId.intValue())))
                .andExpect(jsonPath("$.batteryLevel", is(35)));

        // BR8: the 10 € deposit charged at start is refunded;
        // DEC-26: a session shorter than one hour costs 0 €, so no usage payment is recorded
        mockMvc.perform(get("/api/payments?courierId=" + courierId))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.type == 'DEPOSIT' && @.amount == 10.0)]", hasSize(1)))
                .andExpect(jsonPath("$[?(@.type == 'REFUND' && @.amount == 10.0)]", hasSize(1)))
                .andExpect(jsonPath("$[?(@.type == 'USAGE')]", hasSize(0)));

        // US 11 AC: the session has ended, so docking the bike again is rejected
        dock(returnHubId, bikeId, 35).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("BR5: a return at a full hub is rejected with 409 and changes nothing")
    void returnAtAFullHubIsRejected() throws Exception {
        Long sessionId = startSession();
        createBike("EB-RET-02", returnHubId);

        dock(returnHubId, bikeId, 35).andExpect(status().isConflict());

        assertSessionStillInUse(sessionId);
    }

    @Test
    @DisplayName("DEC-11: a return at a hub that is not registered is rejected with 404 and changes nothing")
    void returnAtAnUnknownHubIsRejected() throws Exception {
        Long sessionId = startSession();

        dock(999_999L, bikeId, 35).andExpect(status().isNotFound());

        assertSessionStillInUse(sessionId);
    }

    @Test
    @DisplayName("DEC-25: a battery level outside 0–100 is rejected with 400 and changes nothing")
    void invalidBatteryLevelIsRejected() throws Exception {
        Long sessionId = startSession();

        dock(returnHubId, bikeId, 101).andExpect(status().isBadRequest());

        assertSessionStillInUse(sessionId);
    }

    @Test
    @DisplayName("DEC-15/BR1: a bike returned under 20 % battery is AVAILABLE but cannot be booked")
    void bikeReturnedWithLowBatteryCannotBeBooked() throws Exception {
        startSession();

        dock(startHubId, bikeId, 10).andExpect(status().isOk());

        mockMvc.perform(get("/api/bikes/" + bikeId))
                .andExpect(jsonPath("$.status", is("AVAILABLE")))
                .andExpect(jsonPath("$.batteryLevel", is(10)));
        mockMvc.perform(post("/api/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReservationRequest(courierId, bikeId, null, null))))
                .andExpect(status().isConflict());
    }
}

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
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.dto.BikeRequest;
import pt.ua.tqs.ecodelivery.dto.DockingRequest;
import pt.ua.tqs.ecodelivery.dto.HubRequest;
import pt.ua.tqs.ecodelivery.dto.ImmediateUseRequest;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("US 12 Integration Test: Usage History and Fee Reporting")
class UsageHistoryIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ReservationRepository reservationRepository;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private Long startHubId;
    private Long returnHubId;
    private Long bikeId;
    private Long courierId;
    private Courier courier;

    @BeforeEach
    void setUp() throws Exception {
        startHubId = createHub("Hub Histórico Centro");
        returnHubId = createHub("Hub Histórico Estação");
        String bike = mockMvc.perform(post("/api/bikes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new BikeRequest("EB-HIS-01", "City Cargo Pro", 60.0, startHubId, 90, BikeStatus.AVAILABLE))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        bikeId = objectMapper.readTree(bike).get("id").asLong();

        Company company = new Company();
        company.setName("EcoSpeed Logistics");
        entityManager.persist(company);

        courier = new Courier();
        courier.setName("Courier Bruno");
        courier.setEmail("bruno@ecospeed.pt");
        courier.setCompany(company);
        entityManager.persist(courier);
        courierId = courier.getId();

        entityManager.flush();
    }

    private Long createHub(String name) throws Exception {
        String res = mockMvc.perform(post("/api/hubs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new HubRequest(name, "Aveiro", 10, 40.64, -8.65))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(res).get("id").asLong();
    }

    private Long startSession() throws Exception {
        String res = mockMvc.perform(post("/api/reservations/immediate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ImmediateUseRequest(courierId, bikeId))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(res).get("id").asLong();
    }

    /** A trip of 2 h 30: the session's start is moved back before the bike is docked. */
    private Long completeTripOfTwoHoursAndAHalf() throws Exception {
        Long sessionId = startSession();
        Reservation session = reservationRepository.findById(sessionId).orElseThrow();
        session.setActualStart(session.getActualStart().minusHours(2).minusMinutes(30));
        reservationRepository.saveAndFlush(session);

        mockMvc.perform(post("/api/hubs/" + returnHubId + "/docked")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new DockingRequest(bikeId, 50))))
                .andExpect(status().isOk());
        return sessionId;
    }

    @Test
    @DisplayName("US 12 Acceptance Flow: a completed trip shows its times, hubs, vehicle, duration and itemized charges")
    void completedTripIsShownWithItsCharges() throws Exception {
        Long sessionId = completeTripOfTwoHoursAndAHalf();

        mockMvc.perform(get("/api/couriers/" + courierId + "/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courierId", is(courierId.intValue())))
                .andExpect(jsonPath("$.currentSession", nullValue()))
                .andExpect(jsonPath("$.owedAmount", is(0.0)))
                .andExpect(jsonPath("$.owedLimitReached", is(false)))
                .andExpect(jsonPath("$.trips", hasSize(1)))
                .andExpect(jsonPath("$.trips[0].id", is(sessionId.intValue())))
                .andExpect(jsonPath("$.trips[0].start", notNullValue()))
                .andExpect(jsonPath("$.trips[0].end", notNullValue()))
                .andExpect(jsonPath("$.trips[0].startHubId", is(startHubId.intValue())))
                .andExpect(jsonPath("$.trips[0].endHubId", is(returnHubId.intValue())))
                .andExpect(jsonPath("$.trips[0].bikeSerialNumber", is("EB-HIS-01")))
                .andExpect(jsonPath("$.trips[0].duration", is("2:30")))
                // DEC-19: 2 h 30 -> 3 started hours, the first free -> 2 €
                .andExpect(jsonPath("$.trips[0].usageFee", is(2.0)))
                .andExpect(jsonPath("$.trips[0].penalty", nullValue()))
                // DEC-29: 10 € deposit − 10 € refund + 2 € usage fee
                .andExpect(jsonPath("$.trips[0].total", is(2.0)))
                .andExpect(jsonPath("$.trips[0].charges", hasSize(3)))
                .andExpect(jsonPath("$.trips[0].charges[?(@.type == 'DEPOSIT')]", hasSize(1)))
                .andExpect(jsonPath("$.trips[0].charges[?(@.type == 'REFUND')]", hasSize(1)))
                .andExpect(jsonPath("$.trips[0].charges[?(@.type == 'USAGE' && @.amount == 2.0)]", hasSize(1)));
    }

    @Test
    @DisplayName("DEC-28: the session in use is shown separately and is not a trip")
    void sessionInUseIsShownSeparately() throws Exception {
        Long sessionId = startSession();

        mockMvc.perform(get("/api/couriers/" + courierId + "/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentSession.id", is(sessionId.intValue())))
                .andExpect(jsonPath("$.trips", hasSize(0)));
    }

    @Test
    @DisplayName("DEC-38: the history is exported as CSV for the chosen range")
    void historyIsExportedAsCsv() throws Exception {
        completeTripOfTwoHoursAndAHalf();
        String today = LocalDate.now().toString();
        String yesterday = LocalDate.now().minusDays(1).toString();

        mockMvc.perform(get("/api/couriers/" + courierId + "/history/export")
                        .param("format", "csv").param("from", yesterday).param("to", today))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(startsWith(
                        "trip,start,end,duration,start_hub_id,end_hub_id,vehicle_serial_number,usage_fee,penalty,total")))
                .andExpect(content().string(containsString(",2:30," + startHubId + "," + returnHubId + ",EB-HIS-01,2.00,,2.00")));
    }

    @Test
    @DisplayName("DEC-38: the history is exported as PDF for the chosen range")
    void historyIsExportedAsPdf() throws Exception {
        completeTripOfTwoHoursAndAHalf();
        String today = LocalDate.now().toString();

        byte[] pdf = mockMvc.perform(get("/api/couriers/" + courierId + "/history/export")
                        .param("format", "pdf").param("from", today).param("to", today))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andReturn().getResponse().getContentAsByteArray();

        assertTrue(new String(pdf, 0, 5, StandardCharsets.US_ASCII).startsWith("%PDF-"), "PDF signature");
    }

    @Test
    @DisplayName("DEC-33: a courier who owes 10 € is shown the limit and cannot start a session")
    void courierOwingTheLimitIsBlocked() throws Exception {
        Payment failed = new Payment();
        failed.setCourier(courier);
        failed.setType(PaymentType.USAGE);
        failed.setAmount(new BigDecimal("10.00"));
        failed.setStatus(PaymentStatus.FAILED);
        failed.setCreatedAt(LocalDateTime.now());
        entityManager.persist(failed);
        entityManager.flush();

        mockMvc.perform(get("/api/couriers/" + courierId + "/history"))
                .andExpect(jsonPath("$.owedAmount", is(10.0)))
                .andExpect(jsonPath("$.owedLimitReached", is(true)));

        mockMvc.perform(post("/api/reservations/immediate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ImmediateUseRequest(courierId, bikeId))))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("DEC-35/DEC-41: an unknown courier returns 404; a range starting after its end returns 400")
    void invalidRequestsAreRejected() throws Exception {
        mockMvc.perform(get("/api/couriers/999999/history")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/couriers/" + courierId + "/history")
                        .param("from", LocalDate.now().toString())
                        .param("to", LocalDate.now().minusDays(1).toString()))
                .andExpect(status().isBadRequest());
    }
}

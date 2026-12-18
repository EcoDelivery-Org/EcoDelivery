package pt.ua.tqs.ecodelivery.integration;

import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.HubRepository;
import pt.ua.tqs.ecodelivery.repository.MaintenanceTicketRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;
import pt.ua.tqs.ecodelivery.reservation.SessionService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TelemetryAlertsIT {
    @Autowired MockMvc mvc;
    @Autowired BikeRepository bikes;
    @Autowired HubRepository hubs;
    @Autowired CompanyRepository companies;
    @Autowired CourierRepository couriers;
    @Autowired MaintenanceTicketRepository tickets;
    @Autowired ReservationRepository reservations;
    @Autowired SessionService sessions;

    private Bike bike;
    private Hub hub;
    private Courier courier;

    @BeforeEach
    void setup() {
        hub = hubs.save(new Hub("Telemetry Hub", "Aveiro", 40.64, -8.65, 10, 50));
        bike = bikes.save(new Bike("EB-TEL-1", "Cargo", 40, 90,
                BikeStatus.AVAILABLE, true, hub));
        Company company = new Company();
        company.setName("Telemetry Company");
        company = companies.save(company);
        courier = new Courier();
        courier.setName("Test Courier");
        courier.setEmail("telemetry@example.test");
        courier.setCompany(company);
        courier = couriers.save(courier);
    }

    private void send(int battery, boolean fault, String timestamp) throws Exception {
        String json = "{\"bikeId\":" + bike.getId() + ",\"batteryLevel\":" + battery
                + ",\"hubId\":" + hub.getId() + ",\"locked\":true,\"fault\":" + fault
                + ",\"timestamp\":\"" + timestamp + "\"}";
        mvc.perform(post("/api/telemetry").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isNoContent());
    }

    @Test
    void acceptedTelemetryControlsAlertsDiscoveryAndReservation() throws Exception {
        mvc.perform(get("/api/operator/telemetry/alerts"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());

        send(19, true, "2026-11-26T14:00:00Z");
        mvc.perform(get("/api/operator/telemetry/alerts"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].type").value("LOW_BATTERY"))
                .andExpect(jsonPath("$[1].type").value("HARDWARE_FAULT"));
        mvc.perform(get("/api/bikes?status=AVAILABLE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/hubs/" + hub.getId() + "/bikes"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        assertThatThrownBy(() -> sessions.reserve(courier.getId(), bike.getId(), null, null))
                .isInstanceOf(BusinessRuleException.class);

        send(80, false, "2026-11-26T14:00:00Z");
        send(80, false, "2026-11-26T13:59:59Z");
        mvc.perform(get("/api/operator/telemetry/alerts"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));

        send(20, false, "2026-11-26T14:00:01Z");
        mvc.perform(get("/api/operator/telemetry/alerts"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/bikes?status=AVAILABLE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        assertThat(bike.getStatus()).isEqualTo(BikeStatus.AVAILABLE);
        assertThat(bike.isActive()).isTrue();
        assertThat(bike.getLastTelemetryTimestamp()).isEqualTo(Instant.parse("2026-11-26T14:00:01Z"));
        assertThat(tickets.count()).isZero();
        assertThat(sessions.reserve(courier.getId(), bike.getId(), null, null)).isNotNull();
    }

    @Test
    void faultAndClearDoNotEndSessionOrReactivateBike() throws Exception {
        bike.setStatus(BikeStatus.IN_USE);
        bike.setActive(false);
        bikes.save(bike);
        Reservation session = new Reservation();
        session.setBike(bike);
        session.setCourier(courier);
        session.setStartHub(hub);
        session.setPlannedStart(LocalDateTime.of(2026, 11, 26, 13, 0));
        session.setPlannedEnd(LocalDateTime.of(2026, 11, 26, 17, 0));
        session.setStatus(ReservationStatus.IN_USE);
        session = reservations.save(session);

        send(80, true, "2026-11-26T14:00:00Z");
        mvc.perform(get("/api/operator/telemetry/alerts"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].type").value("HARDWARE_FAULT"));
        send(80, false, "2026-11-26T14:00:01Z");

        assertThat(reservations.findById(session.getId()).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.IN_USE);
        assertThat(bike.getStatus()).isEqualTo(BikeStatus.IN_USE);
        assertThat(bike.isActive()).isFalse();
        mvc.perform(get("/api/operator/telemetry/alerts"))
                .andExpect(jsonPath("$").isEmpty());
    }
}

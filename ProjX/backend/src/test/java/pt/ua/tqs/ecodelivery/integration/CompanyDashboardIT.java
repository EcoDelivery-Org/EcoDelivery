package pt.ua.tqs.ecodelivery.integration;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.model.TicketStatus;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.MaintenanceTicketRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

/** US07: the client dashboard through the REST API, the queries and the metrics filter. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CompanyDashboardIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private CompanyRepository companies;
    @Autowired private CourierRepository couriers;
    @Autowired private BikeRepository bikes;
    @Autowired private ReservationRepository reservations;
    @Autowired private MaintenanceTicketRepository tickets;

    private Company company(String name) {
        Company company = new Company();
        company.setName(name);
        return companies.save(company);
    }

    private void completedSession(Company company, Bike bike, LocalDateTime start, int hours) {
        Courier courier = new Courier();
        courier.setName("Courier of " + company.getName());
        courier.setEmail(company.getName().replace(' ', '.') + start.getHour() + "@example.test");
        courier.setCompany(company);
        courier = couriers.save(courier);

        Reservation session = new Reservation();
        session.setCourier(courier);
        session.setBike(bike);
        session.setActualStart(start);
        session.setActualEnd(start.plusHours(hours));
        session.setStatus(ReservationStatus.COMPLETED);
        reservations.save(session);
    }

    @Test
    @DisplayName("US07: a company sees its own uses, and the maintenance figures of the fleet")
    void dashboardEndToEnd() throws Exception {
        // far enough in the past that the whole day is over and nothing else falls on it
        LocalDateTime day = LocalDateTime.now().minusDays(60).toLocalDate().atStartOfDay();
        Company own = company("Dashboard Company");
        Company other = company("Another Company");
        Bike bike = bikes.save(new Bike("EB-KPI", "Cargo", 40, 90, BikeStatus.AVAILABLE, true, null));
        completedSession(own, bike, day.plusHours(9), 2);
        completedSession(other, bike, day.plusHours(14), 5);

        MaintenanceTicket ticket = new MaintenanceTicket();
        ticket.setBike(bike);
        ticket.setOpenedAt(day.plusHours(1));
        ticket.setSlaDeadline(day.plusHours(5));
        ticket.setClosedAt(day.plusHours(4));
        ticket.setStatus(TicketStatus.CLOSED);
        tickets.save(ticket);

        String date = day.toLocalDate().toString();
        mockMvc.perform(get("/api/companies/{id}/dashboard", own.getId()).param("from", date).param("to", date))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyName", is("Dashboard Company")))
                .andExpect(jsonPath("$.utilization.usedHours", is(2.0)))
                .andExpect(jsonPath("$.usage.totalUses", is(1)))
                .andExpect(jsonPath("$.usage.perDay", hasSize(1)))
                .andExpect(jsonPath("$.maintenance.repairedTickets", is(1)))
                .andExpect(jsonPath("$.maintenance.averageRepairHours", is(3.0)))
                .andExpect(jsonPath("$.maintenance.slaComplianceRate", is(1.0)));
    }

    @Test
    @DisplayName("US07: API requests and telemetry readings show up in the service metrics")
    void serviceMetricsAreCollected() throws Exception {
        Company company = company("Metrics Company");
        Bike bike = bikes.save(new Bike("EB-LAG", "Cargo", 40, 90, BikeStatus.AVAILABLE, true, null));
        mockMvc.perform(post("/api/telemetry").contentType(MediaType.APPLICATION_JSON).content("""
                        {"bikeId": %d, "batteryLevel": 80, "locked": true, "fault": false, "timestamp": "%s"}
                        """.formatted(bike.getId(), Instant.now().minusSeconds(1))))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/companies/{id}/dashboard", company.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceMetrics.apiRequests", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.serviceMetrics.telemetryReadings", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.serviceMetrics.telemetryLagMeanMs").isNumber())
                .andExpect(jsonPath("$.serviceMetrics.apiLatencyP95Ms").isNumber());
    }
}

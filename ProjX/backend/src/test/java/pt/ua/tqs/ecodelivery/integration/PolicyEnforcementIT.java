package pt.ua.tqs.ecodelivery.integration;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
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
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;

/** Company restrictions (US13/US08), geofence (US11), deactivation and telemetry through the API. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PolicyEnforcementIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private CourierRepository courierRepository;

    private long companyId;
    private long courierId;
    private long hubId;
    private long bikeId;

    @BeforeEach
    void setUp() throws Exception {
        Company company = new Company();
        company.setName("Enforcement Co");
        company = companyRepository.save(company);
        companyId = company.getId();

        Courier courier = new Courier();
        courier.setName("Enforced Courier");
        courier.setEmail("enforced@example.test");
        courier.setCompany(company);
        courierId = courierRepository.save(courier).getId();

        hubId = id(send("/api/hubs", """
                {"name":"Enforcement Hub","address":"Aveiro","capacity":5,"latitude":40.64,"longitude":-8.65}"""));
        bikeId = id(send("/api/bikes", """
                {"serialNumber":"EB-ENF-01","model":"Enforced Model","cargoCapacityKg":60,
                 "hubId":%d,"batteryLevel":90,"status":"AVAILABLE"}""".formatted(hubId)));
    }

    private ResultActions send(String url, String body) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long id(ResultActions created) throws Exception {
        String body = created.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return new ObjectMapper().readTree(body).get("id").asLong();
    }

    private ResultActions startImmediateUse() throws Exception {
        return send("/api/reservations/immediate",
                "{\"courierId\":%d,\"bikeId\":%d}".formatted(courierId, bikeId));
    }

    private ResultActions restrict(String body) throws Exception {
        return mockMvc.perform(put("/api/companies/" + companyId + "/policy/restrictions")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    @DisplayName("US13/US08: a courier not eligible for a vehicle type neither sees it nor can use it")
    void vehicleEligibility() throws Exception {
        mockMvc.perform(get("/api/hubs/" + hubId + "/bikes?courierId=" + courierId))
                .andExpect(jsonPath("$", hasSize(1)));

        Courier other = new Courier();
        other.setName("Allowed Courier");
        other.setEmail("allowed@example.test");
        other.setCompany(companyRepository.findById(companyId).orElseThrow());
        long otherId = courierRepository.save(other).getId();
        restrict("{\"eligibleByType\":{\"Enforced Model\":[%d]}}".formatted(otherId)).andExpect(status().isOk());

        mockMvc.perform(get("/api/hubs/" + hubId + "/bikes?courierId=" + courierId))
                .andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/hubs/" + hubId + "/bikes?courierId=" + otherId))
                .andExpect(jsonPath("$", hasSize(1)));
        startImmediateUse().andExpect(status().isConflict());
    }

    @Test
    @DisplayName("US13: a schedule needs both ends")
    void incompleteSchedule() throws Exception {
        restrict("{\"windowStart\":\"08:00\"}").andExpect(status().is4xxClientError());
    }

    @Test
    @DisplayName("US11: a return reported away from the hub is refused; inside the geofence it is accepted")
    void geofencedReturn() throws Exception {
        startImmediateUse().andExpect(status().isCreated());

        send("/api/hubs/" + hubId + "/docked",
                "{\"bikeId\":%d,\"batteryLevel\":50,\"latitude\":41.15,\"longitude\":-8.61}".formatted(bikeId))
                .andExpect(status().isConflict());
        send("/api/hubs/" + hubId + "/docked",
                "{\"bikeId\":%d,\"batteryLevel\":50,\"latitude\":40.64}".formatted(bikeId))
                .andExpect(status().isBadRequest());
        send("/api/hubs/" + hubId + "/docked",
                "{\"bikeId\":%d,\"batteryLevel\":50,\"latitude\":40.64,\"longitude\":-8.65}".formatted(bikeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("COMPLETED")));
    }

    @Test
    @DisplayName("A telemetry reading without a hub does not unpark the bike")
    void telemetryWithoutHubKeepsTheBikeParked() throws Exception {
        send("/api/telemetry", """
                {"bikeId":%d,"batteryLevel":70,"locked":true,"fault":false,"timestamp":"%s"}"""
                .formatted(bikeId, Instant.now()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/bikes/" + bikeId))
                .andExpect(jsonPath("$.batteryLevel", is(70)))
                .andExpect(jsonPath("$.hubId", is((int) hubId)));
    }

    @Test
    @DisplayName("US04: a bike with an open work order cannot be put back into service by hand")
    void openTicketKeepsTheBikeInMaintenance() throws Exception {
        send("/api/maintenance/tickets",
                "{\"bikeId\":%d,\"description\":\"Brake cable\",\"priority\":\"HIGH\"}".formatted(bikeId))
                .andExpect(status().isCreated());

        mockMvc.perform(patch("/api/bikes/" + bikeId + "/status?status=AVAILABLE"))
                .andExpect(status().isConflict());
    }
}

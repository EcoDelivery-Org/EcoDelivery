package pt.ua.tqs.ecodelivery.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import pt.ua.tqs.ecodelivery.port.GeocodingPort;

@SpringBootTest(properties = {
        // own database: the rows created here are committed and must not leak into other tests
        "spring.datasource.url=jdbc:h2:mem:observability;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;MODE=PostgreSQL",
        "management.endpoint.health.group.database.include=db",
        "ecodelivery.security.enabled=true",
        "ecodelivery.security.jwt-secret=obs-it-secret-0123456789-0123456789",
        "ecodelivery.security.bootstrap-admin.email=obs-admin@ecodelivery.test",
        "ecodelivery.security.bootstrap-admin.password=obs-admin-pass",
        "ecodelivery.telemetry.api-key=obs-telemetry-key",
        "ecodelivery.seed.enabled=false"
})
@AutoConfigureMockMvc
@DisplayName("Observability Integration Test: Actuator Prometheus endpoint and SLO metrics")
class PrometheusObservabilityIT {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GeocodingPort geocoding;

    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode postJson(String path, Object body, String token) throws Exception {
        var req = post(path).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        MvcResult res = mockMvc.perform(req).andExpect(status().is2xxSuccessful()).andReturn();
        String content = res.getResponse().getContentAsString();
        return content.isBlank() ? mapper.nullNode() : mapper.readTree(content);
    }

    @Test
    void prometheusEndpointExportsHistogramAndTimerMetricsAndBlocksOtherActuators() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/health/database"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(jsonPath("$.details").doesNotExist());
        mockMvc.perform(get("/actuator/health/db")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/info")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());

        String token = postJson("/api/auth/login",
                Map.of("email", "obs-admin@ecodelivery.test", "password", "obs-admin-pass"), null)
                .get("accessToken").asString();
        mockMvc.perform(get("/actuator/info").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long companyId = postJson("/api/companies", Map.of("name", "Obs Company " + suffix), token)
                .get("id").asLong();
        long hubId = postJson("/api/hubs", Map.of(
                "name", "Obs Hub " + suffix,
                "address", "Universidade de Aveiro",
                "capacity", 5,
                "latitude", 40.6302,
                "longitude", -8.6576,
                "boundaryRadiusMeters", 100), token).get("id").asLong();
        long courierId = postJson("/api/couriers", Map.of(
                "name", "Obs Courier",
                "email", "obs-" + suffix + "@ecodelivery.test",
                "companyId", companyId), token).get("id").asLong();
        long bikeId = postJson("/api/bikes", Map.of(
                "serialNumber", "OBS-" + suffix,
                "model", "CargoMax",
                "cargoCapacityKg", 50,
                "batteryLevel", 90,
                "hubId", hubId), token).get("id").asLong();

        mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("courierId", courierId, "bikeId", bikeId))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/telemetry")
                        .header("X-Telemetry-Key", "obs-telemetry-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "bikeId", bikeId,
                                "batteryLevel", 85,
                                "hubId", hubId,
                                "locked", true,
                                "fault", false,
                                "timestamp", Instant.parse("2026-01-01T00:00:00Z").toString()))))
                .andExpect(status().isNoContent());

        String body = mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("http_server_requests_seconds_bucket");
        assertThat(body).contains("uri=\"/api/reservations\"");
        assertThat(body).contains("le=\"0.5\"");
        assertThat(body).contains("ecodelivery_telemetry_processing_seconds_bucket");
        assertThat(body).contains("outcome=\"success\"");
        assertThat(body).contains("le=\"5.0\"");
        assertThat(body).contains("ecodelivery_telemetry_lag_seconds_count");
        assertThat(body).contains("ecodelivery_api_requests_seconds_count");
        assertThat(body.lines().filter(l -> l.startsWith("ecodelivery_telemetry_processing_seconds_bucket{outcome=\"success\"")).count())
                .isEqualTo(8);
    }
}

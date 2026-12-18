package pt.ua.tqs.ecodelivery.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.port.TelemetryIngestionPort;
import pt.ua.tqs.ecodelivery.port.TelemetryIngestionPort.Reading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TelemetryController.class)
class TelemetryControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean TelemetryIngestionPort ingestion;

    private void postJson(String json, int expectedStatus) throws Exception {
        assertThat(mvc.perform(post("/api/telemetry").contentType(MediaType.APPLICATION_JSON)
                .content(json)).andReturn().getResponse().getStatus()).isEqualTo(expectedStatus);
    }

    @Test
    void forwardsValidReading() throws Exception {
        postJson("{\"bikeId\":1,\"batteryLevel\":75,\"hubId\":2,\"locked\":true,\"fault\":false,\"timestamp\":\"2026-11-26T14:00:00Z\"}", 204);
        verify(ingestion).ingest(new Reading(1L, 75, 2L, true, false,
                java.time.Instant.parse("2026-11-26T14:00:00Z")));
    }

    @Test
    void rejectsMissingFieldsAndBadBattery() throws Exception {
        postJson("{\"bikeId\":1,\"batteryLevel\":75,\"timestamp\":\"2026-11-26T14:00:00Z\"}", 400);
        postJson("{\"bikeId\":1,\"batteryLevel\":-1,\"locked\":true,\"fault\":false,\"timestamp\":\"2026-11-26T14:00:00Z\"}", 400);
        postJson("{\"bikeId\":1,\"batteryLevel\":101,\"locked\":true,\"fault\":false,\"timestamp\":\"2026-11-26T14:00:00Z\"}", 400);
        postJson("{\"bikeId\":1,\"batteryLevel\":75.5,\"locked\":true,\"fault\":false,\"timestamp\":\"2026-11-26T14:00:00Z\"}", 400);
        verifyNoInteractions(ingestion);
    }

    @Test
    void rejectsTimestampWithoutOffset() throws Exception {
        postJson("{\"bikeId\":1,\"batteryLevel\":75,\"locked\":true,\"fault\":false,\"timestamp\":\"2026-11-26T14:00:00\"}", 400);
        verifyNoInteractions(ingestion);
    }

    @Test
    void unknownBikeReturns404() throws Exception {
        doThrow(new ResourceNotFoundException("Bike not found: 1")).when(ingestion).ingest(any());
        mvc.perform(post("/api/telemetry").contentType(MediaType.APPLICATION_JSON)
                .content("{\"bikeId\":1,\"batteryLevel\":75,\"locked\":true,\"fault\":false,\"timestamp\":\"2026-11-26T14:00:00Z\"}"))
                .andExpect(status().isNotFound());
    }
}

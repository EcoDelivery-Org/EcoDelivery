package pt.ua.tqs.ecodelivery.controller;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.dto.TelemetryRequest;
import pt.ua.tqs.ecodelivery.port.TelemetryIngestionPort;

/** HTTP adapter for service telemetry. */
@RestController
@RequestMapping("/api/telemetry")
public class TelemetryController {
    private final TelemetryIngestionPort ingestion;

    @Value("${ecodelivery.security.enabled:false}")
    private boolean securityEnabled;

    @Value("${ecodelivery.telemetry.api-key:}")
    private String apiKey = "";

    public TelemetryController(TelemetryIngestionPort ingestion) {
        this.ingestion = ingestion;
    }

    @PostMapping
    public ResponseEntity<Void> ingest(@Valid @RequestBody TelemetryRequest request,
                                       @RequestHeader(name = "X-Telemetry-Key", required = false) String key) {
        checkProducer(key);
        ingestion.ingest(request.toReading());
        return ResponseEntity.noContent().build();
    }

    /** Required when a key is configured, and always when security is enabled. */
    private void checkProducer(String key) {
        if (apiKey.isBlank() && !securityEnabled) {
            return;
        }
        if (apiKey.isBlank() || key == null || !MessageDigest.isEqual(
                apiKey.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid telemetry key");
        }
    }
}

package pt.ua.tqs.ecodelivery.controller;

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

    public TelemetryController(TelemetryIngestionPort ingestion) {
        this.ingestion = ingestion;
    }

    @PostMapping
    public ResponseEntity<Void> ingest(@Valid @RequestBody TelemetryRequest request) {
        ingestion.ingest(request.toReading());
        return ResponseEntity.noContent().build();
    }
}

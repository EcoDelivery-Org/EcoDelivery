package pt.ua.tqs.ecodelivery.service;

import pt.ua.tqs.ecodelivery.model.BikeStatus;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.observability.ServiceMetrics;
import pt.ua.tqs.ecodelivery.port.TelemetryIngestionPort;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.HubRepository;

/** Persists the latest accepted telemetry without changing lifecycle state. */
@Service
public class TelemetryProcessingService implements TelemetryIngestionPort {
    private final BikeRepository bikes;
    private final HubRepository hubs;

    private final ServiceMetrics metrics;
    private final Clock clock;

    /** Kept for backwards compatibility; the telemetry lag is not measured. */
    public TelemetryProcessingService(BikeRepository bikes, HubRepository hubs) {
        this(bikes, hubs, null, Clock.systemUTC());
    }

    @Autowired
    public TelemetryProcessingService(BikeRepository bikes, HubRepository hubs, ServiceMetrics metrics,
                                      Clock clock) {
        this.bikes = bikes;
        this.hubs = hubs;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void ingest(Reading reading) {
        long startNanos = System.nanoTime();
        boolean success = false;
        try {
            if (reading == null || reading.bikeId() == null || reading.batteryLevel() == null
                    || reading.batteryLevel() < 0 || reading.batteryLevel() > 100
                    || reading.locked() == null || reading.fault() == null || reading.timestamp() == null) {
                throw new IllegalArgumentException("Invalid telemetry reading");
            }
            Bike bike = bikes.findByIdForTelemetryUpdate(reading.bikeId())
                    .orElseThrow(() -> new ResourceNotFoundException("Bike not found: " + reading.bikeId()));
            Hub hub = reading.hubId() == null ? null : hubs.findById(reading.hubId())
                    .orElseThrow(() -> new ResourceNotFoundException("Hub not found: " + reading.hubId()));
            if (bike.getLastTelemetryTimestamp() != null
                    && !reading.timestamp().isAfter(bike.getLastTelemetryTimestamp())) {
                success = true;
                return;
            }
            bike.setBatteryLevel(reading.batteryLevel());
            // a reading without a hub says nothing about the position; a bike in use is at no hub
            if (hub != null && bike.getStatus() != BikeStatus.IN_USE) {
                bike.setCurrentHub(hub);
            }
            bike.setLocked(reading.locked());
            bike.setFault(reading.fault());
            bike.setLastTelemetryTimestamp(reading.timestamp());
            bikes.save(bike);
            if (metrics != null) {
                metrics.recordTelemetryLag(Duration.between(reading.timestamp(), clock.instant()));
            }
            success = true;
        } finally {
            if (metrics != null) {
                metrics.recordTelemetryProcessing(Duration.ofNanos(System.nanoTime() - startNanos), success);
            }
        }
    }
}

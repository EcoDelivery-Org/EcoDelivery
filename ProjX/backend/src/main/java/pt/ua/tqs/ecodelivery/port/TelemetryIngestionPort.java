package pt.ua.tqs.ecodelivery.port;

import java.time.Instant;

/** Stable application boundary for the latest reported bike state. */
public interface TelemetryIngestionPort {
    void ingest(Reading reading);

    record Reading(Long bikeId, Integer batteryLevel, Long hubId,
                   Boolean locked, Boolean fault, Instant timestamp) { }
}

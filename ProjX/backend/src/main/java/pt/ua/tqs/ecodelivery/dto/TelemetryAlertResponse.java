package pt.ua.tqs.ecodelivery.dto;

import java.time.Instant;

/** An active warning derived from the latest accepted telemetry. */
public record TelemetryAlertResponse(
        Long bikeId, String serialNumber, Type type, Integer batteryLevel,
        Long hubId, String hubName, Instant timestamp, String message) {
    public enum Type { LOW_BATTERY, HARDWARE_FAULT }
}

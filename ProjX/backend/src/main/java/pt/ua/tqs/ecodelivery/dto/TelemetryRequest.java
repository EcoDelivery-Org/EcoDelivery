package pt.ua.tqs.ecodelivery.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import pt.ua.tqs.ecodelivery.port.TelemetryIngestionPort.Reading;
import tools.jackson.databind.JsonNode;

/** JSON contract accepted from any telemetry producer. */
public record TelemetryRequest(
        @NotNull Long bikeId,
        @NotNull JsonNode batteryLevel,
        Long hubId,
        @NotNull Boolean locked,
        @NotNull Boolean fault,
        @NotNull Instant timestamp) {
    @AssertTrue(message = "batteryLevel must be an integer from 0 to 100")
    public boolean isValidBatteryLevel() {
        return batteryLevel != null && batteryLevel.isIntegralNumber()
                && batteryLevel.canConvertToInt()
                && batteryLevel.intValue() >= 0 && batteryLevel.intValue() <= 100;
    }

    public Reading toReading() {
        return new Reading(bikeId, batteryLevel.intValue(), hubId, locked, fault, timestamp);
    }
}

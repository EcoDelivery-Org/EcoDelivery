package pt.ua.tqs.ecodelivery.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** What a hub's dock reports when a bike is docked there (DEC-10). */
public record DockingRequest(
        @NotNull(message = "Bike id is required")
        Long bikeId,

        @NotNull(message = "Battery level is required")
        @Min(value = 0, message = "Battery level must be at least 0")
        @Max(value = 100, message = "Battery level must be at most 100")
        Integer batteryLevel) {
}

package pt.ua.tqs.ecodelivery.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * What a hub's dock reports when a bike is docked there (DEC-10).
 *
 * @param latitude  optional position of the bike; with the longitude, checked against the hub's geofence
 * @param longitude optional position of the bike
 */
public record DockingRequest(
        @NotNull(message = "Bike id is required")
        Long bikeId,

        @NotNull(message = "Battery level is required")
        @Min(value = 0, message = "Battery level must be at least 0")
        @Max(value = 100, message = "Battery level must be at most 100")
        Integer batteryLevel,

        @DecimalMin("-90.0") @DecimalMax("90.0")
        Double latitude,

        @DecimalMin("-180.0") @DecimalMax("180.0")
        Double longitude) {

    public DockingRequest(Long bikeId, Integer batteryLevel) {
        this(bikeId, batteryLevel, null, null);
    }
}

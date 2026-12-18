package pt.ua.tqs.ecodelivery.model;

import jakarta.persistence.Embeddable;

/** US13: a courier allowed to use a vehicle type (the bike model). */
@Embeddable
public record VehicleEligibility(String vehicleType, Long courierId) {
}

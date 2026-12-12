package pt.ua.tqs.ecodelivery.dto;

import java.time.Instant;
import java.time.LocalDateTime;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;

/**
 * A reservation / usage session as returned by the API.
 *
 * @param holdExpiresAt US09: when a hold that has not been started expires, as an instant so the web app's
 *                      countdown does not depend on time zones; {@code null} unless RESERVED
 */
public record ReservationResponse(
        Long id,
        Long courierId,
        Long bikeId,
        Long startHubId,
        Long endHubId,
        LocalDateTime plannedStart,
        LocalDateTime plannedEnd,
        LocalDateTime actualStart,
        LocalDateTime actualEnd,
        ReservationStatus status,
        Instant holdExpiresAt) {

    /** Without the hold expiry (kept for callers that do not know the start window). */
    public static ReservationResponse from(Reservation r) {
        return from(r, null);
    }

    public static ReservationResponse from(Reservation r, Instant holdExpiresAt) {
        return new ReservationResponse(
                r.getId(),
                r.getCourier() != null ? r.getCourier().getId() : null,
                r.getBike() != null ? r.getBike().getId() : null,
                r.getStartHub() != null ? r.getStartHub().getId() : null,
                r.getEndHub() != null ? r.getEndHub().getId() : null,
                r.getPlannedStart(),
                r.getPlannedEnd(),
                r.getActualStart(),
                r.getActualEnd(),
                r.getStatus(),
                holdExpiresAt
        );
    }
}

package pt.ua.tqs.ecodelivery.dto;

import java.time.LocalDateTime;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;

/** A reservation / usage session as returned by the API. */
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
        ReservationStatus status) {

    public static ReservationResponse from(Reservation r) {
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
                r.getStatus()
        );
    }
}

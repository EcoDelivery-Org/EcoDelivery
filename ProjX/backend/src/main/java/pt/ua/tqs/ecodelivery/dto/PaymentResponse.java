package pt.ua.tqs.ecodelivery.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;

/** A payment as returned by the API. */
public record PaymentResponse(
        Long id,
        Long reservationId,
        Long courierId,
        PaymentType type,
        BigDecimal amount,
        PaymentStatus status,
        String failureReason,
        LocalDateTime createdAt) {

    public static PaymentResponse from(Payment p) {
        return new PaymentResponse(p.getId(),
                p.getReservation() != null ? p.getReservation().getId() : null,
                p.getCourier() != null ? p.getCourier().getId() : null,
                p.getType(), p.getAmount(), p.getStatus(), p.getFailureReason(), p.getCreatedAt());
    }
}

package pt.ua.tqs.ecodelivery.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * A completed trip in a courier's history (US 12), with its itemized charges.
 *
 * @param duration h:mm (DEC-31)
 * @param penalty  {@code null} while the trip has no penalty (DEC-32, filled by US 16)
 * @param total    charges − refunds (DEC-29)
 */
public record TripResponse(
        Long id,
        LocalDateTime start,
        LocalDateTime end,
        String duration,
        Long startHubId,
        Long endHubId,
        String bikeSerialNumber,
        BigDecimal usageFee,
        BigDecimal penalty,
        BigDecimal total,
        List<PaymentResponse> charges) {
}

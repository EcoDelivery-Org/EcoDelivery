package pt.ua.tqs.ecodelivery.dto;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;

/**
 * Usage policy values chosen by an institutional client (US13). A field left empty uses the
 * platform default; the request replaces all the company's earlier values.
 */
public record CompanyPolicyRequest(
        @Positive Integer maxUsageDurationMinutes,
        @PositiveOrZero BigDecimal depositAmount,
        @PositiveOrZero BigDecimal overtimeRatePerMinute,
        @Positive Integer maxActiveReservationsPerCourier) {
}

package pt.ua.tqs.ecodelivery.policy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * The usage policy in force for a company (US13): the company's own values where it set them, the
 * platform defaults elsewhere. The minimum battery (BR1) is a platform rule, not set per company.
 *
 * @param companyId  the company, or {@code null} for the platform defaults
 * @param customized whether the company has set any value of its own
 * @param updatedAt  when the company last changed its policy; {@code null} if never
 */
public record EffectivePolicy(
        Long companyId,
        Duration maxUsageDuration,
        BigDecimal depositAmount,
        BigDecimal overtimeRatePerMinute,
        int maxActiveReservationsPerCourier,
        int minBatteryLevel,
        boolean customized,
        LocalDateTime updatedAt,
        Integer configuredMaxUsageDurationMinutes,
        BigDecimal configuredDepositAmount,
        BigDecimal configuredOvertimeRatePerMinute,
        Integer configuredMaxActiveReservationsPerCourier) {

    /** BR8: a deposit is required when the amount is positive. */
    public boolean isDepositRequired() {
        return depositAmount != null && depositAmount.signum() > 0;
    }
}

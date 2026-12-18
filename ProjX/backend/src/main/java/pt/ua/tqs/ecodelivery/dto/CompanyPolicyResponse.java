package pt.ua.tqs.ecodelivery.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** The usage policy in force for a company's couriers (US13), as returned by the API. */
public record CompanyPolicyResponse(
        Long companyId,
        long maxUsageDurationMinutes,
        BigDecimal depositAmount,
        boolean depositRequired,
        BigDecimal overtimeRatePerMinute,
        int maxActiveReservationsPerCourier,
        int minBatteryLevel,
        boolean customized,
        LocalDateTime updatedAt,
        Integer configuredMaxUsageDurationMinutes,
        BigDecimal configuredDepositAmount,
        BigDecimal configuredOvertimeRatePerMinute,
        Integer configuredMaxActiveReservationsPerCourier) {
}

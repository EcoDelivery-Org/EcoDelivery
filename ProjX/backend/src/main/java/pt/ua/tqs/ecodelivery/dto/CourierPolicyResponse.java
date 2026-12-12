package pt.ua.tqs.ecodelivery.dto;

import java.math.BigDecimal;

/**
 * The rules that apply to one courier, shown in the courier's web app before they reserve or start
 * a session: minimum battery (BR1), deposit (BR8, US15), usage limit and overtime rate (US13/US16),
 * and how long a hold lasts (US09).
 */
public record CourierPolicyResponse(
        Long courierId,
        Long companyId,
        int minBatteryLevel,
        BigDecimal depositAmount,
        boolean depositRequired,
        long maxUsageDurationMinutes,
        BigDecimal overtimeRatePerMinute,
        long holdDurationMinutes,
        long startWindowMinutes,
        boolean returnPositionRequired) {
}

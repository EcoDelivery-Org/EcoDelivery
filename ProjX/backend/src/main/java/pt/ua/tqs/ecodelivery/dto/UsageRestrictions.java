package pt.ua.tqs.ecodelivery.dto;

import java.time.LocalTime;
import java.util.Map;
import java.util.Set;

/**
 * US13: when and by whom vehicles may be used.
 *
 * @param windowStart    start of the authorized daily schedule, or {@code null} for any time
 * @param windowEnd      end of the schedule; before the start when it crosses midnight
 * @param eligibleByType vehicle type (bike model) to the couriers allowed to use it
 */
public record UsageRestrictions(LocalTime windowStart, LocalTime windowEnd, Map<String, Set<Long>> eligibleByType) {
}

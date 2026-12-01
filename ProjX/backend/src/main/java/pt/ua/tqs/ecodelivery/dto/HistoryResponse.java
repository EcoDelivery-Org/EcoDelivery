package pt.ua.tqs.ecodelivery.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * A courier's usage history for a date range (US 12).
 *
 * @param owedLimitReached whether the owed amount blocks new reservations and sessions (DEC-33)
 * @param currentSession   the session in use, shown apart from the trips; {@code null} if none (DEC-28)
 * @param trips            completed trips, newest first (DEC-28, DEC-34)
 */
public record HistoryResponse(
        Long courierId,
        LocalDate from,
        LocalDate to,
        BigDecimal owedAmount,
        boolean owedLimitReached,
        ReservationResponse currentSession,
        List<TripResponse> trips) {
}

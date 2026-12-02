package pt.ua.tqs.ecodelivery.dto;

import java.util.List;
import pt.ua.tqs.ecodelivery.model.BikeStatus;

/**
 * Outcome of completing a ticket (US04): the closed ticket, whether the bike returned to service
 * and, if not, the conditions that still block it (BR6).
 */
public record TicketCompletionResponse(
        TicketResponse ticket,
        BikeStatus bikeStatus,
        boolean returnedToService,
        List<String> blockers) {
}

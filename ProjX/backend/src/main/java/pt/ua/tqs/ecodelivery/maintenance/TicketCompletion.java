package pt.ua.tqs.ecodelivery.maintenance;

import java.util.List;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;

/** Result of completing a ticket: the closed ticket, the bike and what (if anything) still blocks it. */
public record TicketCompletion(MaintenanceTicket ticket, Bike bike, boolean returnedToService, List<String> blockers) {
}

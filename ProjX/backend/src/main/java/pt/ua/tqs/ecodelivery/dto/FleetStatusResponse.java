package pt.ua.tqs.ecodelivery.dto;

import java.util.Map;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.TicketStatus;

/** Fleet overview for the operator dashboard. */
public record FleetStatusResponse(
        Map<BikeStatus,
        Long> bikesByStatus,
        long openTickets,
        long totalVehicles,
        long inactiveVehicles,
        long bookableVehicles,
        long activeRentals,
        Map<TicketStatus, Long> ticketsByStatus) {
}

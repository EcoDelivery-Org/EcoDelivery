package pt.ua.tqs.ecodelivery.service;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.dto.FleetStatusResponse;
import pt.ua.tqs.ecodelivery.maintenance.MaintenanceService;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.model.TicketStatus;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

/** Current operational counts, computed from persisted fleet, session and ticket state. */
@Service
public class FleetDashboardService {
    private final BikeService bikes;
    private final BikeRepository bikeRepository;
    private final ReservationRepository reservations;
    private final MaintenanceService maintenance;

    public FleetDashboardService(BikeService bikes, BikeRepository bikeRepository,
                                 ReservationRepository reservations, MaintenanceService maintenance) {
        this.bikes = bikes;
        this.bikeRepository = bikeRepository;
        this.reservations = reservations;
        this.maintenance = maintenance;
    }

    @Transactional(readOnly = true)
    public FleetStatusResponse currentStatus() {
        Map<BikeStatus, Long> states = bikes.countByStatus();
        long total = states.values().stream().mapToLong(Long::longValue).sum();
        List<MaintenanceTicket> outstanding = maintenance.findOpenTickets();
        Map<TicketStatus, Long> ticketStates = new EnumMap<>(TicketStatus.class);
        for (TicketStatus status : TicketStatus.values()) {
            if (status != TicketStatus.CLOSED) ticketStates.put(status, 0L);
        }
        for (MaintenanceTicket ticket : outstanding) {
            ticketStates.merge(ticket.getStatus(), 1L, Long::sum);
        }
        return new FleetStatusResponse(states, outstanding.size(), total,
                bikeRepository.countByActiveFalse(), bikes.findBikes(null, BikeStatus.AVAILABLE).size(),
                reservations.countByStatus(ReservationStatus.IN_USE), ticketStates);
    }
}

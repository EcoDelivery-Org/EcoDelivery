package pt.ua.tqs.ecodelivery.maintenance;

import org.springframework.beans.factory.annotation.Value;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.dto.BikeUpdateRequest;
import pt.ua.tqs.ecodelivery.dto.TicketCompletionRequest;
import pt.ua.tqs.ecodelivery.dto.TicketRequest;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.DefectCategory;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;
import pt.ua.tqs.ecodelivery.model.TicketPriority;
import pt.ua.tqs.ecodelivery.model.TicketStatus;
import pt.ua.tqs.ecodelivery.repository.MaintenanceTicketRepository;
import pt.ua.tqs.ecodelivery.service.BikeService;

/** Business logic for maintenance tickets and their SLA deadlines. */
@Service
public class MaintenanceService {

    private final MaintenanceTicketRepository ticketRepository;
    private final BikeService bikeService;
    private final PolicyService policyService;
    private final Clock clock;

    @Value("${ecodelivery.maintenance.sla-hours.high:4}")
    private int highSlaHours = 4;

    @Value("${ecodelivery.maintenance.sla-hours.medium:24}")
    private int mediumSlaHours = 24;

    @Value("${ecodelivery.maintenance.sla-hours.low:72}")
    private int lowSlaHours = 72;

    public MaintenanceService(MaintenanceTicketRepository ticketRepository, BikeService bikeService,
                              PolicyService policyService, Clock clock) {
        this.ticketRepository = ticketRepository;
        this.bikeService = bikeService;
        this.policyService = policyService;
        this.clock = clock;
    }

    /**
     * US03: opens a work order for a bike. The bike goes to MAINTENANCE (so it leaves courier
     * discovery and its pending reservations are cancelled) and the SLA deadline is set from the
     * requested target window or, if none, from the priority. A technician can be assigned right away.
     */
    @Transactional
    public MaintenanceTicket openTicket(TicketRequest request) {
        if (request == null || request.bikeId() == null) {
            throw new IllegalArgumentException("Bike id must not be null");
        }
        if (request.description() == null || request.description().isBlank()) {
            throw new IllegalArgumentException("Ticket description must not be empty");
        }
        if (request.priority() == null) {
            throw new IllegalArgumentException("Ticket priority must not be null");
        }
        if (request.targetResolutionHours() != null && request.targetResolutionHours() <= 0) {
            throw new IllegalArgumentException("Target resolution time must be greater than zero hours");
        }
        DefectCategory category = request.defectCategory() != null ? request.defectCategory() : DefectCategory.OTHER;

        // Throws ResourceNotFoundException when the bike does not exist
        Bike bike = bikeService.getBike(request.bikeId());
        if (bike.getStatus() == BikeStatus.RETIRED) {
            throw new BusinessRuleException("Bike " + bike.getId() + " is retired and cannot be sent to maintenance");
        }
        bikeService.changeStatus(bike.getId(), BikeStatus.MAINTENANCE);

        LocalDateTime now = LocalDateTime.now(clock);
        MaintenanceTicket ticket = new MaintenanceTicket();
        ticket.setBike(bike);
        ticket.setDescription(request.description().trim());
        ticket.setDefectCategory(category);
        ticket.setPriority(request.priority());
        ticket.setOpenedAt(now);
        ticket.setSlaDeadline(request.targetResolutionHours() != null
                ? now.plusHours(request.targetResolutionHours())
                : calculateSlaDeadline(request.priority(), now));
        ticket.setStatus(TicketStatus.OPEN);

        String technician = request.technician();
        if (technician != null && !technician.isBlank()) {
            ticket.setTechnician(technician.trim());
            ticket.setStatus(TicketStatus.ASSIGNED);
        }
        return ticketRepository.save(ticket);
    }

    /** US03: assigns (or reassigns) an unfinished ticket to a technician; it then shows on their dashboard. */
    @Transactional
    public MaintenanceTicket assignTechnician(Long ticketId, String technician) {
        if (technician == null || technician.isBlank()) {
            throw new IllegalArgumentException("Technician must not be empty");
        }
        MaintenanceTicket ticket = getTicket(ticketId);
        if (ticket.getStatus() == TicketStatus.CLOSED) {
            throw new BusinessRuleException("Ticket " + ticketId + " is already closed");
        }
        ticket.setTechnician(technician.trim());
        ticket.setStatus(TicketStatus.ASSIGNED);
        return ticketRepository.save(ticket);
    }

    /** US04: the assigned technician starts working on a ticket (ASSIGNED -> IN_PROGRESS). */
    @Transactional
    public MaintenanceTicket startWork(Long ticketId, String technician) {
        if (technician == null || technician.isBlank()) {
            throw new IllegalArgumentException("Technician must not be empty");
        }
        MaintenanceTicket ticket = getTicket(ticketId);
        if (ticket.getStatus() == TicketStatus.CLOSED) {
            throw new BusinessRuleException("Ticket " + ticketId + " is already closed");
        }
        if (ticket.getStatus() == TicketStatus.IN_PROGRESS) {
            throw new BusinessRuleException("Ticket " + ticketId + " is already in progress");
        }
        requireAssignedTechnician(ticket, technician);
        ticket.setTechnician(technician.trim());
        ticket.setStatus(TicketStatus.IN_PROGRESS);
        ticket.setStartedAt(LocalDateTime.now(clock));
        return ticketRepository.save(ticket);
    }

    /**
     * US04 / BR6: the technician records the intervention and completes the ticket. The bike goes back
     * to AVAILABLE only if nothing else blocks it: no other unresolved ticket, no active fault, the
     * bike is active and its battery meets the minimum level. Otherwise it stays in MAINTENANCE and the
     * outstanding blockers are reported.
     */
    @Transactional
    public TicketCompletion completeTicket(Long ticketId, TicketCompletionRequest request) {
        if (request == null || request.technician() == null || request.technician().isBlank()) {
            throw new IllegalArgumentException("Technician must not be empty");
        }
        return complete(ticketId, request.technician(), request.resolution(), request.partsReplaced(),
                request.batteryLevel(), Boolean.TRUE.equals(request.faultResolved()));
    }

    /** Closes a ticket without technician details (operator shortcut); BR6 still decides the bike's fate. */
    @Transactional
    public MaintenanceTicket closeTicket(Long ticketId, String resolution) {
        return complete(ticketId, null, resolution, null, null, false).ticket();
    }

    private TicketCompletion complete(Long ticketId, String technician, String resolution, String partsReplaced,
                                      Integer batteryLevel, boolean faultResolved) {
        if (resolution == null || resolution.isBlank()) {
            throw new IllegalArgumentException("Resolution must not be empty");
        }
        if (batteryLevel != null && (batteryLevel < 0 || batteryLevel > 100)) {
            throw new IllegalArgumentException("Battery level must be between 0 and 100");
        }
        MaintenanceTicket ticket = getTicket(ticketId);
        if (ticket.getStatus() == TicketStatus.CLOSED) {
            throw new BusinessRuleException("Ticket " + ticketId + " is already closed");
        }
        if (technician != null) {
            requireAssignedTechnician(ticket, technician);
            ticket.setTechnician(technician.trim());
        }

        Long bikeId = ticket.getBike().getId();
        if (batteryLevel != null) {
            bikeService.updateBike(bikeId, new BikeUpdateRequest(null, null, batteryLevel));
        }
        if (faultResolved) {
            bikeService.clearFault(bikeId);
        }

        ticket.setStatus(TicketStatus.CLOSED);
        ticket.setResolution(resolution.trim());
        if (partsReplaced != null && !partsReplaced.isBlank()) {
            ticket.setPartsReplaced(partsReplaced.trim());
        }
        ticket.setClosedAt(LocalDateTime.now(clock));
        MaintenanceTicket saved = ticketRepository.save(ticket);

        Bike bike = bikeService.getBike(bikeId);
        List<String> blockers = returnToServiceBlockers(bike);
        boolean returned = false;
        if (bike.getStatus() == BikeStatus.MAINTENANCE && blockers.isEmpty()) {
            bike = bikeService.changeStatus(bikeId, BikeStatus.AVAILABLE);
            returned = true;
        }
        return new TicketCompletion(saved, bike, returned, blockers);
    }

    /** BR6: what still prevents a bike from returning to service after a completed ticket. */
    List<String> returnToServiceBlockers(Bike bike) {
        List<String> blockers = new ArrayList<>();
        if (ticketRepository.existsByBikeIdAndStatusNot(bike.getId(), TicketStatus.CLOSED)) {
            blockers.add("Bike has other unresolved maintenance tickets");
        }
        if (bikeService.hasSessionInUse(bike.getId())) {
            blockers.add("Bike is still in an active session");
        }
        if (bike.isFault()) {
            blockers.add("Bike still reports an unresolved fault");
        }
        if (!bike.isActive()) {
            blockers.add("Bike is administratively deactivated");
        }
        if (!policyService.isBatterySufficient(bike.getBatteryLevel())) {
            blockers.add("Battery level " + bike.getBatteryLevel() + "% is below the minimum required");
        }
        return blockers;
    }

    private void requireAssignedTechnician(MaintenanceTicket ticket, String technician) {
        String assigned = ticket.getTechnician();
        if (assigned != null && !assigned.isBlank() && !assigned.equalsIgnoreCase(technician.trim())) {
            throw new BusinessRuleException("Ticket " + ticket.getId() + " is assigned to " + assigned);
        }
    }

    public MaintenanceTicket getTicket(Long ticketId) {
        return ticketRepository.findById(ticketId)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket " + ticketId + " not found"));
    }

    /**
     * Lists tickets, optionally filtered by status and/or technician. With a technician this is the
     * technician's dashboard feed, ordered by SLA deadline (most urgent first).
     */
    public List<MaintenanceTicket> findTickets(TicketStatus status, String technician) {
        boolean hasTechnician = technician != null && !technician.isBlank();
        if (hasTechnician && status != null) {
            return ticketRepository.findByTechnicianAndStatusOrderBySlaDeadlineAsc(technician.trim(), status);
        }
        if (hasTechnician) {
            return ticketRepository.findByTechnicianOrderBySlaDeadlineAsc(technician.trim());
        }
        if (status != null) {
            return ticketRepository.findByStatusOrderByOpenedAtDesc(status);
        }
        return ticketRepository.findAllByOrderByOpenedAtDesc();
    }

    /** Tickets that are not closed yet, most urgent SLA first. */
    public List<MaintenanceTicket> findOpenTickets() {
        return ticketRepository.findByStatusNotOrderBySlaDeadlineAsc(TicketStatus.CLOSED);
    }

    /** Open tickets whose SLA deadline has passed. */
    public List<MaintenanceTicket> findSlaBreaches() {
        LocalDateTime now = LocalDateTime.now(clock);
        return findOpenTickets().stream()
                .filter(t -> t.getSlaDeadline() != null && t.getSlaDeadline().isBefore(now))
                .toList();
    }

    /** Default SLA window per priority (ecodelivery.maintenance.sla-hours.*): 4h, 24h and 72h. */
    LocalDateTime calculateSlaDeadline(TicketPriority priority, LocalDateTime openedAt) {
        return switch (priority) {
            case HIGH -> openedAt.plusHours(highSlaHours);
            case MEDIUM -> openedAt.plusHours(mediumSlaHours);
            case LOW -> openedAt.plusHours(lowSlaHours);
        };
    }
}

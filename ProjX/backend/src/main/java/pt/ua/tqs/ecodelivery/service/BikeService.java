package pt.ua.tqs.ecodelivery.service;

import pt.ua.tqs.ecodelivery.model.TicketStatus;
import pt.ua.tqs.ecodelivery.model.InventoryAction;
import pt.ua.tqs.ecodelivery.repository.MaintenanceTicketRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.dto.BikeRequest;
import pt.ua.tqs.ecodelivery.dto.BikeUpdateRequest;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeEvent;
import pt.ua.tqs.ecodelivery.model.BikeEventType;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.repository.BikeEventRepository;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.HubRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

/** Business logic for cargo e-bikes and vehicle inventory management (US01). */
@Service
public class BikeService {

    private final BikeRepository bikeRepository;
    private final HubRepository hubRepository;
    private final BikeEventRepository bikeEventRepository;
    private final PolicyService policyService;
    private final InventoryLogService inventoryLogService;
    private final ReservationRepository reservationRepository;
    private final Clock clock;

    private MaintenanceTicketRepository ticketRepository;

    @Autowired
    void setTicketRepository(MaintenanceTicketRepository ticketRepository) {
        this.ticketRepository = ticketRepository;
    }

    public BikeService(BikeRepository bikeRepository, HubRepository hubRepository,
                       BikeEventRepository bikeEventRepository, PolicyService policyService,
                       InventoryLogService inventoryLogService, ReservationRepository reservationRepository,
                       Clock clock) {
        this.bikeRepository = bikeRepository;
        this.hubRepository = hubRepository;
        this.bikeEventRepository = bikeEventRepository;
        this.policyService = policyService;
        this.inventoryLogService = inventoryLogService;
        this.reservationRepository = reservationRepository;
        this.clock = clock;
    }

    /** Registers a new bike at a hub with hardware/serial attributes and validates hub capacity (US01). */
    public Bike registerBike(BikeRequest request) {
        if (request.serialNumber() == null || request.serialNumber().isBlank()) {
            throw new BusinessRuleException("Bike serial number cannot be empty");
        }
        if (bikeRepository.existsBySerialNumber(request.serialNumber().trim())) {
            throw new BusinessRuleException("Bike with serial number '" + request.serialNumber().trim() + "' already exists");
        }
        if (request.cargoCapacityKg() <= 0) {
            throw new BusinessRuleException("Cargo capacity must be greater than zero");
        }

        Hub hub = null;
        if (request.hubId() != null) {
            hub = hubRepository.findById(request.hubId())
                    .orElseThrow(() -> new ResourceNotFoundException("Hub not found with id: " + request.hubId()));
            long currentCount = bikeRepository.countByCurrentHubId(hub.getId());
            if (currentCount >= hub.getCapacity()) {
                throw new BusinessRuleException("Hub '" + hub.getName() + "' is at maximum capacity (" + hub.getCapacity() + ")");
            }
        }

        int battery = request.batteryLevel() != null ? request.batteryLevel() : 100;
        if (battery < 0 || battery > 100) {
            throw new BusinessRuleException("Battery level must be between 0 and 100");
        }

        BikeStatus status = request.status() != null ? request.status() : BikeStatus.AVAILABLE;
        if (status == BikeStatus.RESERVED || status == BikeStatus.IN_USE) {
            throw new BusinessRuleException("A new bike cannot be registered as " + status);
        }

        Bike bike = new Bike();
        bike.setSerialNumber(request.serialNumber().trim());
        bike.setModel(request.model() != null ? request.model().trim() : "Standard Cargo E-Bike");
        bike.setCargoCapacityKg(request.cargoCapacityKg());
        bike.setBatteryLevel(battery);
        bike.setStatus(status);
        bike.setActive(true);
        bike.setCurrentHub(hub);

        Bike saved = bikeRepository.save(bike);

        recordEvent(saved, BikeEventType.PROVISIONED,
                "Bike registered with serial " + saved.getSerialNumber() + (hub != null ? " at hub " + hub.getName() : ""));
        inventoryLogService.logBikeProvisioned(saved);

        return saved;
    }

    /** Lists bikes in inventory, optionally filtered by hub and/or status (US01). */
    public List<Bike> findBikes(Long hubId, BikeStatus status) {
        // An AVAILABLE search is the courier discovery view; other queries remain inventory views.
        if (status == BikeStatus.AVAILABLE) {
            List<Bike> candidates = hubId == null ? bikeRepository.findByStatus(status)
                    : bikeRepository.findByCurrentHubIdAndStatus(hubId, status);
            return candidates.stream().filter(this::isAvailableForReservation).toList();
        }
        if (hubId != null && status != null) {
            return bikeRepository.findByCurrentHubIdAndStatus(hubId, status);
        } else if (hubId != null) {
            return bikeRepository.findByCurrentHubId(hubId);
        } else if (status != null) {
            return bikeRepository.findByStatus(status);
        } else {
            return bikeRepository.findAll();
        }
    }

    /** Gets bike by ID (US01). */
    public Bike getBike(Long id) {
        return bikeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Bike not found with id: " + id));
    }

    /** Changes the lifecycle status of a bike (US02). */
    @Transactional
    public Bike changeStatus(Long id, BikeStatus newStatus) {
        Bike bike = getBike(id);
        BikeStatus oldStatus = bike.getStatus();
        if (oldStatus == newStatus) {
            return bike;
        }
        if (newStatus == null || newStatus == BikeStatus.RESERVED || newStatus == BikeStatus.IN_USE
                || oldStatus == BikeStatus.RETIRED
                || !(switch (oldStatus) {
                    case AVAILABLE -> newStatus == BikeStatus.MAINTENANCE || newStatus == BikeStatus.RETIRED;
                    case RESERVED -> newStatus == BikeStatus.AVAILABLE || newStatus == BikeStatus.MAINTENANCE
                            || newStatus == BikeStatus.RETIRED;
                    case MAINTENANCE -> newStatus == BikeStatus.AVAILABLE || newStatus == BikeStatus.RETIRED;
                    case IN_USE -> newStatus == BikeStatus.MAINTENANCE;
                    case RETIRED -> false;
                })) {
            throw new BusinessRuleException("Invalid bike lifecycle transition from " + oldStatus + " to " + newStatus);
        }
        if (oldStatus == BikeStatus.RESERVED && newStatus == BikeStatus.AVAILABLE
                && !reservationRepository.findByBikeIdAndStatus(id, ReservationStatus.RESERVED).isEmpty()) {
            throw new BusinessRuleException("Bike has pending reservations");
        }
        if (oldStatus == BikeStatus.MAINTENANCE && newStatus == BikeStatus.AVAILABLE) {
            checkCanLeaveMaintenance(bike);
        }
        bike.setStatus(newStatus);
        Bike saved = bikeRepository.save(bike);
        if (newStatus == BikeStatus.MAINTENANCE || newStatus == BikeStatus.RETIRED) {
            cancelPendingReservations(id);
        }
        recordEvent(saved, BikeEventType.STATUS_CHANGED, oldStatus + " -> " + newStatus);
        inventoryLogService.logBikeChange(saved, InventoryAction.STATUS_CHANGED, oldStatus + " -> " + newStatus);
        return saved;
    }

    /** Moves a bike to another hub, checking the target hub capacity. */
    @Transactional
    public Bike moveToHub(Long bikeId, Long hubId) {
        Bike bike = getBike(bikeId);
        if (bike.getStatus() == BikeStatus.IN_USE) {
            throw new BusinessRuleException("A bike in use cannot be relocated");
        }
        Hub hub = hubRepository.findById(hubId)
                .orElseThrow(() -> new ResourceNotFoundException("Hub not found with id: " + hubId));
        if (bike.getCurrentHub() != null && bike.getCurrentHub().getId().equals(hubId)) {
            return bike;
        }
        if (bikeRepository.countByCurrentHubId(hubId) >= hub.getCapacity()) {
            throw new BusinessRuleException("Hub '" + hub.getName() + "' is at maximum capacity (" + hub.getCapacity() + ")");
        }
        String from = bike.getCurrentHub() != null ? bike.getCurrentHub().getName() : "no hub";
        bike.setCurrentHub(hub);
        Bike saved = bikeRepository.save(bike);
        recordEvent(saved, BikeEventType.MOVED, "Moved from " + from + " to " + hub.getName());
        inventoryLogService.logBikeChange(saved, InventoryAction.MOVED, "Moved from " + from + " to " + hub.getName());
        return saved;
    }

    /** Updates the descriptive attributes of a bike (model, capacity, battery); null fields are unchanged. */
    @Transactional
    public Bike updateBike(Long id, BikeUpdateRequest request) {
        Bike bike = getBike(id);
        if (request.model() != null && !request.model().isBlank()) {
            bike.setModel(request.model().trim());
        }
        if (request.cargoCapacityKg() != null) {
            if (request.cargoCapacityKg() <= 0) {
                throw new BusinessRuleException("Cargo capacity must be greater than zero");
            }
            bike.setCargoCapacityKg(request.cargoCapacityKg());
        }
        if (request.batteryLevel() != null) {
            if (request.batteryLevel() < 0 || request.batteryLevel() > 100) {
                throw new BusinessRuleException("Battery level must be between 0 and 100");
            }
            bike.setBatteryLevel(request.batteryLevel());
        }
        Bike saved = bikeRepository.save(bike);
        inventoryLogService.logBikeChange(saved, InventoryAction.UPDATED, "Bike attributes updated");
        return saved;
    }

    /** Clears the fault flag after a technician repaired the bike (US04). */
    @Transactional
    public Bike clearFault(Long bikeId) {
        Bike bike = getBike(bikeId);
        if (!bike.isFault()) {
            return bike;
        }
        bike.setFault(false);
        Bike saved = bikeRepository.save(bike);
        recordEvent(saved, BikeEventType.FAULT_CLEARED, "Fault cleared after maintenance");
        return saved;
    }

    /** Activates a bike, making it part of the operating fleet (US02). */
    @Transactional
    public Bike activate(Long bikeId) {
        Bike bike = getBike(bikeId);
        if (bike.getStatus() == BikeStatus.RETIRED) {
            throw new BusinessRuleException("Retired bikes cannot be activated");
        }
        if (bike.isActive()) {
            return bike;
        }
        bike.setActive(true);
        Bike saved = bikeRepository.save(bike);
        recordEvent(saved, BikeEventType.ACTIVATED, "Bike activated");
        return saved;
    }

    /** Deactivates a bike, taking it out of the operating fleet (US02). */
    @Transactional
    public Bike deactivate(Long bikeId) {
        Bike bike = getBike(bikeId);
        if (!bike.isActive()) {
            return bike;
        }
        bike.setActive(false);
        // its hold is cancelled below, so the bike must not stay locked in RESERVED
        if (bike.getStatus() == BikeStatus.RESERVED) {
            bike.setStatus(BikeStatus.AVAILABLE);
        }
        Bike saved = bikeRepository.save(bike);
        cancelPendingReservations(bikeId);
        recordEvent(saved, BikeEventType.DEACTIVATED, "Bike deactivated");
        inventoryLogService.logBikeChange(saved, InventoryAction.DEACTIVATED, "Bike deactivated");
        return saved;
    }

    /** Whether the bike is being used right now. */
    public boolean hasSessionInUse(Long bikeId) {
        return !reservationRepository.findByBikeIdAndStatus(bikeId, ReservationStatus.IN_USE).isEmpty();
    }

    /** BR6: a manual override must not skip what completing a ticket would check. */
    private void checkCanLeaveMaintenance(Bike bike) {
        if (bike.isFault()) {
            throw new BusinessRuleException("Bike still reports an unresolved fault");
        }
        if (ticketRepository != null && ticketRepository.existsByBikeIdAndStatusNot(bike.getId(), TicketStatus.CLOSED)) {
            throw new BusinessRuleException("Bike has unresolved maintenance tickets");
        }
        if (hasSessionInUse(bike.getId())) {
            throw new BusinessRuleException("Bike is still in an active session");
        }
    }

    /** Whether a bike can be reserved now (US02). */
    public boolean isAvailableForReservation(Long bikeId) {
        return isAvailableForReservation(getBike(bikeId));
    }

    private boolean isAvailableForReservation(Bike bike) {
        return bike.isActive() && bike.getStatus() == BikeStatus.AVAILABLE
                && policyService.isBatterySufficient(bike.getBatteryLevel())
                && !bike.isFault()
                && bike.getCurrentHub() != null;
    }

    private void cancelPendingReservations(Long bikeId) {
        List<Reservation> pending = reservationRepository.findByBikeIdAndStatus(bikeId, ReservationStatus.RESERVED);
        pending.forEach(reservation -> reservation.setStatus(ReservationStatus.CANCELLED));
        reservationRepository.saveAll(pending);
    }

    /** Number of bikes per status, for the operator dashboard (Reserved for US06). */
    public Map<BikeStatus, Long> countByStatus() {
        Map<BikeStatus, Long> counts = new java.util.EnumMap<>(BikeStatus.class);
        for (BikeStatus status : BikeStatus.values()) {
            counts.put(status, bikeRepository.countByStatus(status));
        }
        return counts;
    }

    /** Records an entry in the bike's history (US01 asset audit). */
    private void recordEvent(Bike bike, BikeEventType type, String details) {
        BikeEvent event = new BikeEvent();
        event.setBike(bike);
        event.setType(type);
        event.setTimestamp(LocalDateTime.now(clock));
        event.setDetails(details);
        bikeEventRepository.save(event);
    }
}

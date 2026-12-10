package pt.ua.tqs.ecodelivery.reservation;

import java.time.Duration;
import pt.ua.tqs.ecodelivery.policy.EffectivePolicy;
import pt.ua.tqs.ecodelivery.policy.CompanyPolicyService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.exception.DepositFailedException;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.payment.BillingService;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.port.HubPort;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.HubRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

/** Business logic for reservations and usage sessions, from booking to the end of use. */
@Service
public class SessionService {

    /** DEC-4: reservations in these states count as active. */
    private static final List<ReservationStatus> ACTIVE_STATUSES =
            List.of(ReservationStatus.RESERVED, ReservationStatus.IN_USE);

    private final ReservationRepository reservationRepository;
    private final CourierRepository courierRepository;
    private final BikeRepository bikeRepository;
    private final HubRepository hubRepository;
    private final PolicyService policyService;
    private final BillingService billingService;
    private final HubPort hubPort;
    private final Clock clock;

    /** US13: per-company rules; {@code null} means platform defaults only. */
    private CompanyPolicyService companyPolicies;

    @Autowired
    void setCompanyPolicies(CompanyPolicyService companyPolicies) {
        this.companyPolicies = companyPolicies;
    }

    /** Kept for backwards compatibility; {@link #returnBike} needs the hub repository of the other constructor. */
    public SessionService(ReservationRepository reservationRepository, CourierRepository courierRepository,
                          BikeRepository bikeRepository, PolicyService policyService,
                          BillingService billingService, HubPort hubPort, Clock clock) {
        this(reservationRepository, courierRepository, bikeRepository, null, policyService, billingService,
                hubPort, clock);
    }

    @Autowired
    public SessionService(ReservationRepository reservationRepository, CourierRepository courierRepository,
                          BikeRepository bikeRepository, HubRepository hubRepository, PolicyService policyService,
                          BillingService billingService, HubPort hubPort, Clock clock) {
        this.reservationRepository = reservationRepository;
        this.courierRepository = courierRepository;
        this.bikeRepository = bikeRepository;
        this.hubRepository = hubRepository;
        this.policyService = policyService;
        this.billingService = billingService;
        this.hubPort = hubPort;
        this.clock = clock;
    }

    /**
     * US09: Reserves a bike for a courier, placing a temporal hold on an available e-bike.
     * Locks the vehicle state (RESERVED) for the configured policy window.
     */
    @Transactional
    public Reservation reserve(Long courierId, Long bikeId, LocalDateTime start, LocalDateTime end) {
        if (courierId == null) {
            throw new IllegalArgumentException("Courier id must not be null");
        }
        if (bikeId == null) {
            throw new IllegalArgumentException("Bike id must not be null");
        }

        // Return any expired holds to active availability before creating a new reservation
        expireHolds();

        Courier courier = courierRepository.findById(courierId)
                .orElseThrow(() -> new ResourceNotFoundException("Courier " + courierId + " not found"));
        Bike bike = bikeRepository.findById(bikeId)
                .orElseThrow(() -> new ResourceNotFoundException("Bike " + bikeId + " not found"));

        checkCourierIsEligible(courier);
        checkCourierOwesLessThanTheLimit(courierId);
        EffectivePolicy policy = policyFor(courier);
        checkCourierHasNoOtherActiveUse(courierId, policy);

        checkBikeCanBeUsed(bike);
        if (bike.getStatus() != BikeStatus.AVAILABLE) {
            throw new BusinessRuleException("Bike " + bikeId + " is not available (" + bike.getStatus() + ")");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (start == null) {
            start = now;
        }
        if (end == null) {
            Duration hold = policyService.getHoldDuration();
            end = start.plus(hold.compareTo(policy.maxUsageDuration()) < 0 ? hold : policy.maxUsageDuration());
        }

        if (start.isBefore(now.minusSeconds(60))) {
            throw new BusinessRuleException("Reservation start time cannot be in the past");
        }
        // US09/DEC-5: the hold locks the bike now, so it may only start within the start window;
        // otherwise a booking far ahead would keep the bike RESERVED until then
        LocalDateTime latestStart = now.plus(policyService.getStartWindowTolerance());
        if (start.isAfter(latestStart)) {
            throw new BusinessRuleException("Reservation must start within "
                    + policyService.getStartWindowTolerance().toMinutes() + " minutes from now");
        }

        policyService.validateReservationWindow(start, end, policy.maxUsageDuration());
        checkCompanyAllows(courier, bike, start);

        if (reservationRepository.existsConflictingReservation(bikeId, start, end)) {
            throw new BusinessRuleException("Bike " + bikeId + " has a conflicting reservation");
        }

        // Lock vehicle state for the configured policy window
        bike.setStatus(BikeStatus.RESERVED);
        bikeRepository.save(bike);

        Reservation reservation = new Reservation();
        reservation.setCourier(courier);
        reservation.setBike(bike);
        reservation.setStartHub(bike.getCurrentHub());
        reservation.setPlannedStart(start);
        reservation.setPlannedEnd(end);
        reservation.setStatus(ReservationStatus.RESERVED);

        return reservationRepository.save(reservation);
    }

    /**
     * US 10, path B: starts using a bike immediately, without a prior reservation.
     *
     * <p>All checks run first; then the deposit is charged (BR8); only if it succeeds does the
     * session start and the hub release the bike. A failed deposit is not rolled back, so it stays
     * recorded, and the attempt is kept as a CANCELLED reservation.
     */
    @Transactional(noRollbackFor = DepositFailedException.class)
    public Reservation startImmediateUse(Long courierId, Long bikeId) {
        if (courierId == null || bikeId == null) {
            throw new IllegalArgumentException("Courier id and bike id must not be null");
        }
        expireHolds();
        Courier courier = courierRepository.findById(courierId)
                .orElseThrow(() -> new ResourceNotFoundException("Courier " + courierId + " not found"));
        Bike bike = bikeRepository.findById(bikeId)
                .orElseThrow(() -> new ResourceNotFoundException("Bike " + bikeId + " not found"));

        checkCourierIsEligible(courier);
        checkCourierOwesLessThanTheLimit(courierId);
        EffectivePolicy policy = policyFor(courier);
        checkCourierHasNoOtherActiveUse(courierId, policy);
        checkBikeCanBeUsed(bike);
        if (bike.getStatus() != BikeStatus.AVAILABLE) {
            throw new BusinessRuleException("Bike " + bikeId + " is not available (" + bike.getStatus() + ")");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        checkCompanyAllows(courier, bike, now);
        LocalDateTime plannedEnd = now.plus(policy.maxUsageDuration());
        if (reservationRepository.existsConflictingReservation(bikeId, now, plannedEnd)) {
            throw new BusinessRuleException("Bike " + bikeId + " is reserved before " + plannedEnd);
        }

        Reservation session = new Reservation();
        session.setCourier(courier);
        session.setBike(bike);
        session.setStartHub(bike.getCurrentHub());
        session.setPlannedStart(now);
        session.setPlannedEnd(plannedEnd);
        session.setStatus(ReservationStatus.RESERVED);
        session = reservationRepository.save(session);

        return start(session, bike, now, true);
    }

    /**
     * US 10, path A: the courier starts the usage session of his reservation.
     *
     * <p>All checks run first; then the deposit is charged (BR8); only if it succeeds does the
     * session start and the hub release the bike. A failed deposit is not rolled back, so it stays
     * recorded; the reservation itself is left unchanged.
     */
    @Transactional(noRollbackFor = DepositFailedException.class)
    public Reservation startSession(Long reservationId, Long courierId) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation " + reservationId + " not found"));

        Courier courier = reservation.getCourier();
        if (courier == null || !Objects.equals(courier.getId(), courierId)) {
            throw new BusinessRuleException("Reservation " + reservationId + " does not belong to courier " + courierId);
        }
        if (reservation.getStatus() != ReservationStatus.RESERVED) {
            throw new BusinessRuleException("Reservation " + reservationId + " cannot be started (" + reservation.getStatus() + ")");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (!policyService.isWithinStartWindow(reservation.getPlannedStart(), now)) {
            throw new BusinessRuleException("Reservation " + reservationId + " can only be started around " + reservation.getPlannedStart());
        }
        checkCourierIsEligible(courier);
        checkCourierOwesLessThanTheLimit(courierId);

        Bike bike = reservation.getBike();
        checkBikeCanBeUsed(bike);
        if (bike.getStatus() != BikeStatus.AVAILABLE && bike.getStatus() != BikeStatus.RESERVED) {
            throw new BusinessRuleException("Bike " + bike.getId() + " is not available (" + bike.getStatus() + ")");
        }

        checkCompanyAllows(courier, bike, now);

        return start(reservation, bike, now, false);
    }

    /**
     * US 11: a dock reports that a bike was returned to a hub (DEC-10), and the bike's session in
     * use ends there.
     *
     * <p>All checks run first, so a rejected return changes nothing (PROP-10); then the session
     * ends, the bike becomes AVAILABLE at the hub with the reported battery (DEC-15) unless it was
     * sent to maintenance during the session (DEC-27), the usage fee
     * is charged (DEC-19), any overtime penalised (US16) and the deposit refunded (DEC-18); the hub locks the bike only once all
     * of this is committed (DEC-16, PROP-11).
     */
    @Transactional
    public Reservation returnBike(Long hubId, Long bikeId, int batteryLevel) {
        if (batteryLevel < 0 || batteryLevel > 100) {
            throw new IllegalArgumentException("Battery level must be between 0 and 100, was " + batteryLevel);
        }
        Hub hub = hubRepository.findById(hubId)
                .orElseThrow(() -> new ResourceNotFoundException("Hub " + hubId + " not found"));
        Bike bike = bikeRepository.findById(bikeId)
                .orElseThrow(() -> new ResourceNotFoundException("Bike " + bikeId + " not found"));
        Reservation session = findSessionInUse(bikeId);
        hubRepository.lockById(hubId);
        checkHubHasRoom(hub);

        session.setEndHub(hub);
        session.setActualEnd(LocalDateTime.now(clock));
        session.setStatus(ReservationStatus.COMPLETED);
        bike.setCurrentHub(hub);
        // DEC-27: a bike sent to maintenance during its session stays there, so it cannot be booked
        if (bike.getStatus() != BikeStatus.MAINTENANCE) {
            bike.setStatus(BikeStatus.AVAILABLE);
        }
        bike.setBatteryLevel(batteryLevel);
        bike.setLocked(true);
        Reservation completed = reservationRepository.save(session);
        bikeRepository.save(bike);

        billingService.chargeUsage(completed);
        // US16: time beyond the planned end is penalised through the payment gateway
        billingService.chargeOvertime(completed);
        // with company policies the deposit charged may differ from today's rule, so always look for it
        if (companyPolicies != null || policyService.isDepositRequired()) {
            billingService.refundDeposit(completed);
        }

        afterCommit(() -> hubPort.lockBike(hub.getId(), bike.getId()));
        return completed;
    }

    /**
     * US 11: as {@link #returnBike(Long, Long, int)}, also checking that the position reported for
     * the bike is inside the hub's geofence.
     */
    @Transactional(rollbackFor = Exception.class)
    public Reservation returnBike(Long hubId, Long bikeId, int batteryLevel, double latitude, double longitude) {
        Hub hub = hubRepository.findById(hubId)
                .orElseThrow(() -> new ResourceNotFoundException("Hub " + hubId + " not found"));
        double distance = hub.distanceMetersTo(latitude, longitude);
        if (distance > hub.getBoundaryRadiusMeters()) {
            throw new BusinessRuleException("The bike is " + Math.round(distance) + " m from hub '" + hub.getName()
                    + "', outside its " + Math.round(hub.getBoundaryRadiusMeters()) + " m boundary");
        }
        return returnBike(hubId, bikeId, batteryLevel);
    }

    /** The session in use of a bike. */
    public Reservation findSessionInUse(Long bikeId) {
        return reservationRepository.findByBikeIdAndStatus(bikeId, ReservationStatus.IN_USE)
                .stream().findFirst()
                .orElseThrow(() -> new BusinessRuleException("Bike " + bikeId + " has no session in use"));
    }

    /**
     * US09: Returns expired holds automatically to active availability.
     * Identifies reservations in RESERVED status where plannedEnd is past or the start window elapsed,
     * updates their status to EXPIRED and unlocks the vehicle back to AVAILABLE.
     */
    @Transactional
    public List<Reservation> expireHolds() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime cutoff = now.minus(policyService.getStartWindowTolerance());
        List<Reservation> expiredReservations = reservationRepository.findExpiredReservations(now, cutoff);
        for (Reservation r : expiredReservations) {
            r.setStatus(ReservationStatus.EXPIRED);
            reservationRepository.save(r);

            Bike bike = r.getBike();
            if (bike != null && bike.getStatus() == BikeStatus.RESERVED) {
                bike.setStatus(BikeStatus.AVAILABLE);
                bikeRepository.save(bike);
            }
        }
        return expiredReservations;
    }

    /**
     * US09: when a hold expires if it is not started, by the same rule as {@link #expireHolds}: the
     * end of the hold or the end of the start window, whichever comes first. {@code null} unless RESERVED.
     * Reservation times are in the platform's zone (the clock's), so the instant is taken in that zone.
     */
    public Instant holdExpiresAt(Reservation reservation) {
        if (reservation.getStatus() != ReservationStatus.RESERVED || reservation.getPlannedStart() == null) {
            return null;
        }
        LocalDateTime windowEnd = reservation.getPlannedStart().plus(policyService.getStartWindowTolerance());
        LocalDateTime holdEnd = reservation.getPlannedEnd();
        LocalDateTime expiry = holdEnd != null && holdEnd.isBefore(windowEnd) ? holdEnd : windowEnd;
        return expiry.atZone(clock.getZone()).toInstant();
    }

    /**
     * Periodic scheduled trigger to clean up expired holds automatically. It needs its own
     * transaction: the call to {@link #expireHolds} does not go through the Spring proxy.
     */
    @Transactional
    @org.springframework.scheduling.annotation.Scheduled(fixedRateString = "${ecodelivery.policy.hold-expiration-interval:10000}")
    public void scheduledExpireHolds() {
        expireHolds();
    }

    /** Cancels a reservation not yet started: the bike becomes AVAILABLE (no deposit was charged yet). */
    @Transactional
    public Reservation cancel(Long reservationId) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation " + reservationId + " not found"));

        if (reservation.getStatus() != ReservationStatus.RESERVED) {
            throw new BusinessRuleException("Reservation " + reservationId + " cannot be cancelled (" + reservation.getStatus() + ")");
        }

        reservation.setStatus(ReservationStatus.CANCELLED);
        Bike bike = reservation.getBike();
        if (bike != null && bike.getStatus() == BikeStatus.RESERVED) {
            bike.setStatus(BikeStatus.AVAILABLE);
            bikeRepository.save(bike);
        }

        return reservationRepository.save(reservation);
    }

    public Reservation getReservation(Long reservationId) {
        return reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation " + reservationId + " not found"));
    }

    /** Lists reservations, optionally filtered by courier and/or status; newest first. */
    public List<Reservation> findReservations(Long courierId, ReservationStatus status) {
        List<Reservation> result = courierId != null ? findByCourier(courierId)
                : reservationRepository.findAll(org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Direction.DESC, "plannedStart"));
        return status == null ? result : result.stream().filter(r -> r.getStatus() == status).toList();
    }

    public List<Reservation> findByCourier(Long courierId) {
        courierRepository.findById(courierId)
                .orElseThrow(() -> new ResourceNotFoundException("Courier " + courierId + " not found"));
        return reservationRepository.findByCourierIdOrderByPlannedStartDesc(courierId);
    }

    /** The rules in force for the courier: their company's (US13), or the platform defaults. */
    private EffectivePolicy policyFor(Courier courier) {
        if (companyPolicies != null) {
            return companyPolicies.forCourier(courier);
        }
        return new EffectivePolicy(null, policyService.getMaxReservationDuration(), policyService.getDepositAmount(),
                policyService.getOvertimeRatePerMinute(), policyService.getMaxActiveReservationsPerCourier(),
                policyService.getMinBatteryLevel(), false, null, null, null, null, null);
    }

    private void checkCompanyAllows(Courier courier, Bike bike, LocalDateTime when) {
        if (companyPolicies != null) {
            companyPolicies.checkUsageAllowed(courier, bike, when);
        }
    }

    /** DEC-4. The courier row is locked so two simultaneous requests cannot both pass. */
    private void checkCourierHasNoOtherActiveUse(Long courierId, EffectivePolicy policy) {
        courierRepository.lockById(courierId);
        long active = reservationRepository.countByCourierIdAndStatusIn(courierId, ACTIVE_STATUSES);
        if (active >= policy.maxActiveReservationsPerCourier()) {
            throw new BusinessRuleException("Courier " + courierId + " already has an active reservation or session");
        }
    }

    /** BR7/DEC-8: the courier must belong to a registered company. */
    private void checkCourierIsEligible(Courier courier) {
        if (!policyService.isCourierEligible(courier)) {
            throw new BusinessRuleException("Courier " + courier.getId() + " is not eligible to use the fleet");
        }
    }

    /**
     * PROP-11: runs {@code action} once the current transaction has committed, so a rolled-back
     * change never reaches the hub. Without a transaction (e.g. plain unit tests) it runs now.
     */
    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    /** Runs {@code action} only if the current transaction is rolled back. */
    private static void afterRollback(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    action.run();
                }
            }
        });
    }

    /** BR5/DEC-13: a bike can be returned only while the hub holds fewer bikes than its capacity. */
    private void checkHubHasRoom(Hub hub) {
        if (bikeRepository.countByCurrentHubId(hub.getId()) >= hub.getCapacity()) {
            throw new BusinessRuleException("Hub '" + hub.getName() + "' is at maximum capacity (" + hub.getCapacity() + ")");
        }
    }

    /** DEC-33: a courier who owes the limit or more must pay before using the fleet again. */
    private void checkCourierOwesLessThanTheLimit(Long courierId) {
        BigDecimal owed = billingService.getOwedAmount(courierId);
        if (!policyService.isOwedAmountAllowed(owed)) {
            throw new BusinessRuleException("Courier " + courierId + " owes " + owed
                    + " €; the amount owed must be paid before using a bike");
        }
    }

        /** BR2, BR1 and PROP-2: the bike must be in service, charged enough and parked at a hub. */
    private void checkBikeCanBeUsed(Bike bike) {
        if (!bike.isActive() || bike.getStatus() == BikeStatus.MAINTENANCE || bike.getStatus() == BikeStatus.RETIRED) {
            throw new BusinessRuleException("Bike " + bike.getId() + " is out of service");
        }
        if (bike.isFault()) {
            throw new BusinessRuleException("Bike " + bike.getId() + " has a reported hardware fault");
        }
        if (!policyService.isBatterySufficient(bike.getBatteryLevel())) {
            throw new BusinessRuleException("Bike " + bike.getId() + " has " + bike.getBatteryLevel()
                    + " % battery; the minimum is " + policyService.getMinBatteryLevel() + " %");
        }
        if (bike.getCurrentHub() == null) {
            throw new BusinessRuleException("Bike " + bike.getId() + " is not parked at a hub");
        }
    }

    /**
     * Deposit (BR8), then the state changes, then the hub releases the bike.
     *
     * @param immediateUse whether the reservation was created just now for an immediate use; if its
     *                     deposit fails, that attempt is kept as CANCELLED so it blocks nothing
     */
    private Reservation start(Reservation reservation, Bike bike, LocalDateTime now, boolean immediateUse) {
        EffectivePolicy policy = policyFor(reservation.getCourier());
        if (policy.isDepositRequired()) {
            Payment deposit = billingService.chargeDeposit(reservation);
            if (deposit == null || deposit.getStatus() != PaymentStatus.SUCCEEDED) {
                if (immediateUse) {
                    reservation.setStatus(ReservationStatus.CANCELLED);
                    reservationRepository.save(reservation);
                }
                throw new DepositFailedException("The deposit for reservation " + reservation.getId() + " was refused");
            }
            afterRollback(() -> billingService.releaseDeposit(deposit));
        }

        Hub hub = bike.getCurrentHub();
        reservation.setStatus(ReservationStatus.IN_USE);
        reservation.setActualStart(now);
        // US13: the usage limit runs from the actual start (the end of a hold is not a usage limit)
        reservation.setPlannedEnd(now.plus(policy.maxUsageDuration()));
        bike.setLocked(false);
        bike.setStatus(BikeStatus.IN_USE);
        bike.setCurrentHub(null);
        Reservation started = reservationRepository.save(reservation);
        bikeRepository.save(bike);

        afterCommit(() -> hubPort.releaseBike(hub.getId(), bike.getId()));
        return started;
    }
}

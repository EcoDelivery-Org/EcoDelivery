package pt.ua.tqs.ecodelivery.history;

import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.dto.HistoryResponse;
import pt.ua.tqs.ecodelivery.dto.PaymentResponse;
import pt.ua.tqs.ecodelivery.dto.ReservationResponse;
import pt.ua.tqs.ecodelivery.dto.TripResponse;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentType;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.payment.BillingService;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;
import pt.ua.tqs.ecodelivery.security.AuthenticatedUser;

/** US 12: a courier's usage history, i.e. his trips with their itemized charges, and what he owes. */
@Service
public class HistoryService {

    /** DEC-39: how far back the trip history goes. */
    static final Period RETENTION = Period.ofMonths(6);

    private final ReservationRepository reservationRepository;
    private final PaymentRepository paymentRepository;
    private final CourierRepository courierRepository;
    private final BillingService billingService;
    private final PolicyService policyService;
    private final Clock clock;

    public HistoryService(ReservationRepository reservationRepository, PaymentRepository paymentRepository,
                          CourierRepository courierRepository, BillingService billingService,
                          PolicyService policyService, Clock clock) {
        this.reservationRepository = reservationRepository;
        this.paymentRepository = paymentRepository;
        this.courierRepository = courierRepository;
        this.billingService = billingService;
        this.policyService = policyService;
        this.clock = clock;
    }

    /**
     * The courier's history from {@code from} to {@code to}, both days included (DEC-34, DEC-41).
     * Without a range, the last 6 months up to today (DEC-39).
     */
    @Transactional(readOnly = true)
    public HistoryResponse getHistory(Long courierId, LocalDate from, LocalDate to) {
        Courier courier = courierRepository.findById(courierId)
                .orElseThrow(() -> new ResourceNotFoundException("Courier " + courierId + " not found"));
        AuthenticatedUser.requireCourier(courier);   // DEC-43: a manager, only his company's couriers

        LocalDate today = LocalDate.now(clock);
        LocalDate oldest = today.minus(RETENTION);
        LocalDate first = from != null ? from : oldest;
        LocalDate last = to != null ? to : today;
        if (first.isAfter(last)) {
            throw new IllegalArgumentException("The range starts (" + first + ") after it ends (" + last + ")");
        }
        if (first.isBefore(oldest)) {
            throw new IllegalArgumentException("The history only goes back to " + oldest);
        }

        List<TripResponse> trips = reservationRepository
                .findTrips(courierId, first.atStartOfDay(), last.plusDays(1).atStartOfDay()).stream()
                .map(this::toTrip)
                .toList();
        ReservationResponse current = reservationRepository
                .findByCourierIdAndStatus(courierId, ReservationStatus.IN_USE).stream()
                .findFirst().map(ReservationResponse::from).orElse(null);
        BigDecimal owed = billingService.getOwedAmount(courierId);
        if (owed == null) {
            owed = BigDecimal.ZERO.setScale(2);
        }
        return new HistoryResponse(courierId, first, last, owed, !policyService.isOwedAmountAllowed(owed),
                current, trips);
    }

    private TripResponse toTrip(Reservation trip) {
        List<Payment> payments = paymentRepository.findByReservationIdOrderByCreatedAtAsc(trip.getId());
        // DEC-30: no usage payment means the fee was 0 € (DEC-26)
        BigDecimal usageFee = sum(payments, p -> p.getType() == PaymentType.USAGE);
        // DEC-32: empty until the trip has a penalty (US 16)
        BigDecimal penalty = payments.stream().anyMatch(p -> p.getType() == PaymentType.OVERTIME)
                ? sum(payments, p -> p.getType() == PaymentType.OVERTIME) : null;
        // DEC-29: charges − refunds
        // a refused deposit and a refused refund moved no money and are not owed
        BigDecimal total = sum(payments, p -> p.getType() != PaymentType.REFUND
                && !(p.getType() == PaymentType.DEPOSIT && p.getStatus() == PaymentStatus.FAILED))
                .subtract(sum(payments, p -> p.getType() == PaymentType.REFUND
                        && p.getStatus() != PaymentStatus.FAILED));

        return new TripResponse(
                trip.getId(),
                trip.getActualStart(),
                trip.getActualEnd(),
                format(trip.getUsageDuration()),
                trip.getStartHub() != null ? trip.getStartHub().getId() : null,
                trip.getEndHub() != null ? trip.getEndHub().getId() : null,
                trip.getBike() != null ? trip.getBike().getSerialNumber() : null,
                usageFee,
                penalty,
                total,
                payments.stream().map(PaymentResponse::from).toList());
    }

    private static BigDecimal sum(List<Payment> payments, Predicate<Payment> which) {
        return payments.stream().filter(which).map(Payment::getAmount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    /** DEC-31: h:mm, seconds dropped. */
    static String format(Duration duration) {
        if (duration == null) {
            return null;
        }
        return String.format("%d:%02d", duration.toHours(), duration.toMinutesPart());
    }
}

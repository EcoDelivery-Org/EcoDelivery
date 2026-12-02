package pt.ua.tqs.ecodelivery.payment;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;
import org.springframework.stereotype.Service;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.port.PaymentGatewayPort;
import pt.ua.tqs.ecodelivery.port.PaymentGatewayPort.GatewayResult;
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;

/** Business logic for deposits, overtime charges, usage fees and refunds. */
@Service
public class BillingService {

    /** DEC-19: price of each started hour of use, after the free first hour. */
    private static final BigDecimal USAGE_RATE_PER_HOUR = new BigDecimal("1.00");

    private final PaymentRepository paymentRepository;
    private final PolicyService policyService;
    private final PaymentGatewayPort gateway;
    private final Clock clock;

    @Autowired
    public BillingService(PaymentRepository paymentRepository, PolicyService policyService,
                          PaymentGatewayPort gateway, Clock clock) {
        this.paymentRepository = paymentRepository;
        this.policyService = policyService;
        this.gateway = gateway;
        this.clock = clock;
    }

    /** Backwards-compatible constructor that uses a gateway which approves everything. */
    public BillingService(PaymentRepository paymentRepository, PolicyService policyService, Clock clock) {
        this(paymentRepository, policyService, new PaymentGatewayPort() {
            @Override
            public GatewayResult charge(Long courierId, BigDecimal amount) {
                return GatewayResult.approved("SIM-" + UUID.randomUUID());
            }

            @Override
            public GatewayResult refund(String originalReference, BigDecimal amount) {
                return GatewayResult.approved("SIM-" + UUID.randomUUID());
            }
        }, clock);
    }

    /**
     * BR8: charges the security deposit through the gateway. A declined charge is recorded with
     * status {@code FAILED} so callers can refuse the release of the bike.
     */
    @Transactional
    public Payment chargeDeposit(Reservation reservation) {
        return record(reservation, PaymentType.DEPOSIT, policyService.getDepositAmount());
    }

    /** Refunds the deposit that was charged for the reservation; {@code null} if none was charged. */
    @Transactional
    public Payment refundDeposit(Reservation reservation) {
        return paymentRepository
                .findByReservationIdAndTypeAndStatus(reservation.getId(), PaymentType.DEPOSIT, PaymentStatus.SUCCEEDED)
                .stream().findFirst()
                .map(deposit -> record(reservation, PaymentType.REFUND, deposit.getAmount(),
                        gateway.refund(deposit.getGatewayReference(), deposit.getAmount())))
                .orElse(null);
    }

    /** Charges the time used beyond the reservation's planned end, if any. */
    @Transactional
    public Payment chargeOvertime(Reservation reservation) {
        if (reservation.getPlannedEnd() == null || reservation.getActualEnd() == null) {
            return null;
        }
        Duration overtime = Duration.between(reservation.getPlannedEnd().atZone(clock.getZone()),
                reservation.getActualEnd().atZone(clock.getZone()));
        BigDecimal fee = calculateOvertimeFee(overtime);
        if (fee.signum() <= 0) {
            return null;
        }
        return record(reservation, PaymentType.OVERTIME, fee);
    }

    /** Overtime fee: each started minute is billed at the configured rate. */
    public BigDecimal calculateOvertimeFee(Duration overtime) {
        if (overtime == null || overtime.isNegative() || overtime.isZero()) {
            return BigDecimal.ZERO.setScale(2);
        }
        long minutes = overtime.toMinutes() + (overtime.toSecondsPart() > 0 || overtime.toNanosPart() > 0 ? 1 : 0);
        return policyService.getOvertimeRatePerMinute().multiply(BigDecimal.valueOf(minutes))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * DEC-19/DEC-20: charges the usage fee of a completed session. The gateway is simulated and
     * always accepts; a 0 € fee is not recorded (DEC-26), so {@code null} is returned.
     */
    @Transactional
    public Payment chargeUsage(Reservation session) {
        BigDecimal fee = calculateUsageFee(session.getUsageDuration());
        if (fee.signum() <= 0) {
            return null;
        }
        return record(session, PaymentType.USAGE, fee);
    }

    /** DEC-19: usage fee = max(0, ceil(D in hours) − 1) × 1 €, i.e. each started hour after the first. */
    public BigDecimal calculateUsageFee(Duration used) {
        if (used == null || used.isNegative() || used.isZero()) {
            return BigDecimal.ZERO.setScale(2);
        }
        long startedHours = used.minusNanos(1).toHours() + 1;
        return USAGE_RATE_PER_HOUR.multiply(BigDecimal.valueOf(Math.max(0, startedHours - 1)))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** DEC-33: what the courier owes, i.e. the sum of his charges whose payment failed (refunds excluded). */
    public BigDecimal getOwedAmount(Long courierId) {
        return paymentRepository.findByCourierIdAndStatus(courierId, PaymentStatus.FAILED).stream()
                .filter(p -> p.getType() != PaymentType.REFUND)
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    public Payment getPayment(Long paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment " + paymentId + " not found"));
    }

    public List<Payment> findByCourier(Long courierId) {
        return paymentRepository.findByCourierIdOrderByCreatedAtDesc(courierId);
    }

    private Payment record(Reservation reservation, PaymentType type, BigDecimal amount) {
        Long courierId = reservation.getCourier() != null ? reservation.getCourier().getId() : null;
        return record(reservation, type, amount, gateway.charge(courierId, amount));
    }

    private Payment record(Reservation reservation, PaymentType type, BigDecimal amount, GatewayResult result) {
        Payment payment = new Payment();
        payment.setReservation(reservation);
        payment.setCourier(reservation.getCourier());
        payment.setType(type);
        payment.setAmount(amount);
        payment.setStatus(result.approved() ? PaymentStatus.SUCCEEDED : PaymentStatus.FAILED);
        payment.setGatewayReference(result.reference());
        payment.setCreatedAt(LocalDateTime.now(clock));
        return paymentRepository.save(payment);
    }
}

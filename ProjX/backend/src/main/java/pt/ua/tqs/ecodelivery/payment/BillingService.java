package pt.ua.tqs.ecodelivery.payment;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.adapter.SandboxPaymentGatewayAdapter;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.port.PaymentGatewayPort;
import pt.ua.tqs.ecodelivery.port.PaymentResult;
import pt.ua.tqs.ecodelivery.port.PaymentGatewayPort.GatewayResult;
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;

/** Business logic for deposits, overtime charges and refunds. */
@Service
public class BillingService {

    private final PaymentRepository paymentRepository;
    private final PolicyService policyService;
    private final PaymentGatewayPort paymentGateway;
    private final Clock clock;

    /** Kept for backwards compatibility: uses an approving payment sandbox as the gateway. */
    public BillingService(PaymentRepository paymentRepository, PolicyService policyService, Clock clock) {
        this(paymentRepository, policyService, new SandboxPaymentGatewayAdapter(true), clock);
    }

    @Autowired
    public BillingService(PaymentRepository paymentRepository, PolicyService policyService,
                          PaymentGatewayPort paymentGateway, Clock clock) {
        this.paymentRepository = paymentRepository;
        this.policyService = policyService;
        this.paymentGateway = paymentGateway;
        this.clock = clock;
    }

    /**
     * BR8 / US15: charges the security deposit through the payment gateway and records the result,
     * approved or not. It never throws for a declined or failed charge: the caller reads the
     * returned payment's status to decide whether the session may start.
     */
    @Transactional
    public Payment chargeDeposit(Reservation reservation) {
        BigDecimal amount = policyService.getDepositAmount();
        String payer = "courier-" + (reservation.getCourier() != null ? reservation.getCourier().getId() : null);
        PaymentResult result = callGateway(() -> paymentGateway.charge(payer, amount,
                "Security deposit for reservation " + reservation.getId()));
        return record(reservation, PaymentType.DEPOSIT, amount, result);
    }

    /**
     * US15: refunds, through the payment gateway, the deposit that was charged for the reservation;
     * {@code null} if none was charged. A declined refund is recorded as FAILED.
     */
    @Transactional
    public Payment refundDeposit(Reservation reservation) {
        return paymentRepository
                .findByReservationIdAndTypeAndStatus(reservation.getId(), PaymentType.DEPOSIT, PaymentStatus.SUCCEEDED)
                .stream().findFirst()
                .map(deposit -> record(reservation, PaymentType.REFUND, deposit.getAmount(),
                        callGateway(() -> paymentGateway.refund(deposit.getGatewayReference(), deposit.getAmount()))))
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

    public Payment getPayment(Long paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment " + paymentId + " not found"));
    }

    public List<Payment> findByCourier(Long courierId) {
        return paymentRepository.findByCourierIdOrderByCreatedAtDesc(courierId);
    }

    /** A gateway that cannot be reached or answers nothing counts as a declined payment. */
    private static PaymentResult callGateway(Supplier<PaymentResult> call) {
        try {
            PaymentResult result = call.get();
            return result != null ? result : PaymentResult.declined("No answer from the payment gateway");
        } catch (RuntimeException e) {
            return PaymentResult.declined("Payment gateway error: " + e.getMessage());
        }
    }

    private Payment record(Reservation reservation, PaymentType type, BigDecimal amount, PaymentResult result) {
        Payment payment = new Payment();
        payment.setReservation(reservation);
        payment.setCourier(reservation.getCourier());
        payment.setType(type);
        payment.setAmount(amount);
        payment.setStatus(result.approved() ? PaymentStatus.SUCCEEDED : PaymentStatus.FAILED);
        payment.setGatewayReference(result.reference());
        payment.setFailureReason(result.failureReason());
        payment.setCreatedAt(LocalDateTime.now(clock));
        return paymentRepository.save(payment);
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

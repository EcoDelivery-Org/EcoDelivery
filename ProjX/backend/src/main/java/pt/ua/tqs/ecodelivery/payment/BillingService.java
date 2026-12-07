package pt.ua.tqs.ecodelivery.payment;

import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import org.springframework.beans.factory.annotation.Value;
import pt.ua.tqs.ecodelivery.policy.CompanyPolicyService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;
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
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;

/** Business logic for deposits, overtime charges, usage fees and refunds. */
@Service
public class BillingService {

    /** DEC-19: price of each started hour of use, after the free first hour. */
    @Value("${ecodelivery.billing.usage-rate-per-hour:1.00}")
    private BigDecimal usageRatePerHour = new BigDecimal("1.00");

    private final PaymentRepository paymentRepository;
    private final PolicyService policyService;
    private final PaymentGatewayPort paymentGateway;
    private final Clock clock;

    /** US13: the company's deposit amount; {@code null} means platform defaults only. */
    private CompanyPolicyService companyPolicies;

    @Autowired
    void setCompanyPolicies(CompanyPolicyService companyPolicies) {
        this.companyPolicies = companyPolicies;
    }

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
        BigDecimal amount = companyPolicies == null ? policyService.getDepositAmount()
                : companyPolicies.forCourier(reservation.getCourier()).depositAmount();
        PaymentResult result = callGateway(() -> paymentGateway.charge(payer(reservation.getCourier()), amount,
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

    /** Gives back a deposit whose session could not be saved, so no money is kept without a record. */
    public void releaseDeposit(Payment deposit) {
        callGateway(() -> paymentGateway.refund(deposit.getGatewayReference(), deposit.getAmount()));
    }

    /**
     * US16: charges, through the payment gateway, the time used beyond the reservation's planned end
     * at the courier's company rate (platform rate when the company has none). A bike returned on
     * time is not charged and {@code null} is returned. A declined charge is recorded as FAILED, so
     * it becomes a debt of the courier (DEC-33) that never blocks the return.
     */
    @Transactional
    public Payment chargeOvertime(Reservation reservation) {
        if (reservation.getPlannedEnd() == null || reservation.getActualEnd() == null) {
            return null;
        }
        Duration overtime = Duration.between(reservation.getPlannedEnd().atZone(clock.getZone()),
                reservation.getActualEnd().atZone(clock.getZone()));
        BigDecimal rate = companyPolicies == null ? policyService.getOvertimeRatePerMinute()
                : companyPolicies.forCourier(reservation.getCourier()).overtimeRatePerMinute();
        BigDecimal fee = calculateOvertimeFee(overtime, rate);
        if (fee.signum() <= 0) {
            return null;
        }
        PaymentResult result = callGateway(() -> paymentGateway.charge(payer(reservation.getCourier()), fee,
                "Overtime penalty for reservation " + reservation.getId()));
        return record(reservation, PaymentType.OVERTIME, fee, result);
    }

    /** Overtime fee at the platform rate: each started minute is billed. */
    public BigDecimal calculateOvertimeFee(Duration overtime) {
        return calculateOvertimeFee(overtime, policyService.getOvertimeRatePerMinute());
    }

    /** Overtime fee: each started minute is billed at the given rate. */
    public BigDecimal calculateOvertimeFee(Duration overtime, BigDecimal ratePerMinute) {
        if (overtime == null || overtime.isNegative() || overtime.isZero()) {
            return BigDecimal.ZERO.setScale(2);
        }
        long minutes = overtime.toMinutes() + (overtime.toSecondsPart() > 0 || overtime.toNanosPart() > 0 ? 1 : 0);
        return ratePerMinute.multiply(BigDecimal.valueOf(minutes)).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * DEC-19/DEC-20: charges the usage fee of a completed session through the payment gateway; a
     * 0 € fee is not recorded (DEC-26), so {@code null} is returned.
     */
    @Transactional
    public Payment chargeUsage(Reservation session) {
        BigDecimal fee = calculateUsageFee(session.getUsageDuration());
        if (fee.signum() <= 0) {
            return null;
        }
        PaymentResult result = callGateway(() -> paymentGateway.charge(payer(session.getCourier()), fee,
                "Usage fee for reservation " + session.getId()));
        return record(session, PaymentType.USAGE, fee, result);
    }

    /** DEC-19: usage fee = max(0, ceil(D in hours) − 1) × 1 €, i.e. each started hour after the first. */
    public BigDecimal calculateUsageFee(Duration used) {
        if (used == null || used.isNegative() || used.isZero()) {
            return BigDecimal.ZERO.setScale(2);
        }
        long startedHours = used.minusNanos(1).toHours() + 1;
        return usageRatePerHour.multiply(BigDecimal.valueOf(Math.max(0, startedHours - 1)))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * DEC-33: what the courier owes, i.e. the charges for use whose payment failed. A refused deposit
     * is not a debt (its session never started), and a failed refund is not owed by the courier.
     */
    public BigDecimal getOwedAmount(Long courierId) {
        return paymentRepository.findByCourierIdAndStatus(courierId, PaymentStatus.FAILED).stream()
                .filter(p -> p.getType() != PaymentType.REFUND && p.getType() != PaymentType.DEPOSIT)
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    /** Pays a usage fee or penalty that had failed, which clears that debt (DEC-33). */
    @Transactional
    public Payment retry(Long paymentId) {
        Payment payment = getPayment(paymentId);
        if (payment.getStatus() != PaymentStatus.FAILED
                || (payment.getType() != PaymentType.USAGE && payment.getType() != PaymentType.OVERTIME)) {
            throw new BusinessRuleException("Only a failed usage fee or penalty can be paid again");
        }
        PaymentResult result = callGateway(() -> paymentGateway.charge(payer(payment.getCourier()),
                payment.getAmount(), "Retry of payment " + payment.getId()));
        if (result.approved()) {
            payment.setStatus(PaymentStatus.SUCCEEDED);
            payment.setGatewayReference(result.reference());
            payment.setFailureReason(null);
        } else {
            payment.setFailureReason(result.failureReason());
        }
        return paymentRepository.save(payment);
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

    private static String payer(Courier courier) {
        return "courier-" + (courier != null ? courier.getId() : null);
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
}

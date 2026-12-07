package pt.ua.tqs.ecodelivery.payment;

import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.port.PaymentGatewayPort;
import pt.ua.tqs.ecodelivery.port.PaymentResult;
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BillingServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 23, 10, 0);

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private PaymentGatewayPort gateway;

    private BillingService billing;

    @BeforeEach
    void setUp() {
        PolicyService policy = new PolicyService(20, Duration.ofHours(6), new BigDecimal("10.00"),
                new BigDecimal("0.10"), 1, Duration.ofMinutes(15));
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        billing = new BillingService(paymentRepository, policy, gateway, clock);
        when(paymentRepository.save(any(Payment.class))).then(returnsFirstArg());
        when(gateway.charge(anyString(), any(BigDecimal.class), anyString()))
                .thenReturn(PaymentResult.approved("GW-1"));
        when(gateway.refund(anyString(), any(BigDecimal.class))).thenReturn(PaymentResult.approved("GW-2"));
    }

    private Reservation reservation(LocalDateTime plannedEnd, LocalDateTime actualEnd) {
        Reservation r = new Reservation();
        ReflectionTestUtils.setField(r, "id", 5L);
        Courier courier = new Courier();
        ReflectionTestUtils.setField(courier, "id", 9L);
        r.setCourier(courier);
        r.setPlannedEnd(plannedEnd);
        r.setActualEnd(actualEnd);
        return r;
    }

    // ----------------- US15: Security Deposit Processing (BR8) -----------------

    @Test
    @DisplayName("BR8: the deposit is charged through the payment gateway at the configured amount (US15)")
    void chargeDepositThroughGateway() {
        billing.chargeDeposit(reservation(NOW, null));

        verify(gateway).charge(eq("courier-9"), eq(new BigDecimal("10.00")), anyString());
    }

    @Test
    @DisplayName("BR8: an approved deposit is recorded as SUCCEEDED with the gateway reference (US15)")
    void approvedDepositIsRecorded() {
        Payment p = billing.chargeDeposit(reservation(NOW, null));

        assertThat(p.getType()).isEqualTo(PaymentType.DEPOSIT);
        assertThat(p.getAmount()).isEqualByComparingTo("10.00");
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(p.getGatewayReference()).isEqualTo("GW-1");
        assertThat(p.getFailureReason()).isNull();
        assertThat(p.getCreatedAt()).isEqualTo(NOW);
        verify(paymentRepository).save(p);
    }

    @Test
    @DisplayName("BR8: a declined deposit is recorded as FAILED with the reason, and not thrown (US15)")
    void declinedDepositIsRecorded() {
        when(gateway.charge(anyString(), any(BigDecimal.class), anyString()))
                .thenReturn(PaymentResult.declined("Insufficient funds"));

        Payment p = billing.chargeDeposit(reservation(NOW, null));

        assertThat(p.getType()).isEqualTo(PaymentType.DEPOSIT);
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(p.getFailureReason()).isEqualTo("Insufficient funds");
        assertThat(p.getGatewayReference()).isNull();
        verify(paymentRepository).save(p);
    }

    @Test
    @DisplayName("BR8: when the gateway cannot be reached the deposit is recorded as FAILED (US15)")
    void gatewayErrorIsRecordedAsFailed() {
        when(gateway.charge(anyString(), any(BigDecimal.class), anyString()))
                .thenThrow(new IllegalStateException("connection refused"));

        Payment p = billing.chargeDeposit(reservation(NOW, null));

        assertThat(p.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(p.getFailureReason()).contains("connection refused");
        verify(paymentRepository).save(p);
    }

    @Test
    @DisplayName("Refund goes through the gateway for the charged deposit and repeats its amount (US15)")
    void refundDeposit() {
        Payment deposit = new Payment();
        deposit.setAmount(new BigDecimal("10.00"));
        deposit.setGatewayReference("GW-1");
        when(paymentRepository.findByReservationIdAndTypeAndStatus(5L, PaymentType.DEPOSIT, PaymentStatus.SUCCEEDED))
                .thenReturn(List.of(deposit));

        Payment refund = billing.refundDeposit(reservation(NOW, null));

        verify(gateway).refund("GW-1", new BigDecimal("10.00"));
        assertThat(refund.getType()).isEqualTo(PaymentType.REFUND);
        assertThat(refund.getAmount()).isEqualByComparingTo("10.00");
        assertThat(refund.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(refund.getGatewayReference()).isEqualTo("GW-2");
    }

    @Test
    @DisplayName("A refund the gateway declines is recorded as FAILED, so it can be retried (US15)")
    void declinedRefundIsRecorded() {
        Payment deposit = new Payment();
        deposit.setAmount(new BigDecimal("10.00"));
        deposit.setGatewayReference("GW-1");
        when(paymentRepository.findByReservationIdAndTypeAndStatus(5L, PaymentType.DEPOSIT, PaymentStatus.SUCCEEDED))
                .thenReturn(List.of(deposit));
        when(gateway.refund(anyString(), any(BigDecimal.class))).thenReturn(PaymentResult.declined("Expired"));

        Payment refund = billing.refundDeposit(reservation(NOW, null));

        assertThat(refund.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(refund.getFailureReason()).isEqualTo("Expired");
    }

    @Test
    @DisplayName("No refund when no deposit was charged")
    void refundWithoutDeposit() {
        when(paymentRepository.findByReservationIdAndTypeAndStatus(5L, PaymentType.DEPOSIT, PaymentStatus.SUCCEEDED))
                .thenReturn(List.of());

        assertThat(billing.refundDeposit(reservation(NOW, null))).isNull();
        verify(gateway, never()).refund(anyString(), any(BigDecimal.class));
    }

    @Test
    @DisplayName("Overtime is charged per started minute")
    void chargeOvertime() {
        Payment p = billing.chargeOvertime(reservation(NOW, NOW.plusMinutes(30).plusSeconds(1)));

        assertThat(p.getType()).isEqualTo(PaymentType.OVERTIME);
        assertThat(p.getAmount()).isEqualByComparingTo("3.10");
    }

    @Test
    @DisplayName("US16: the overtime penalty goes through the payment gateway and is recorded as SUCCEEDED")
    void overtimeIsChargedThroughGateway() {
        Payment p = billing.chargeOvertime(reservation(NOW, NOW.plusMinutes(10)));

        verify(gateway).charge(eq("courier-9"), eq(new BigDecimal("1.00")), anyString());
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(p.getGatewayReference()).isEqualTo("GW-1");
        verify(paymentRepository).save(p);
    }

    @Test
    @DisplayName("US16: a declined overtime penalty is recorded as FAILED, becomes a debt and is not thrown")
    void declinedOvertimeIsRecordedAsFailed() {
        when(gateway.charge(anyString(), any(BigDecimal.class), anyString()))
                .thenReturn(PaymentResult.declined("Insufficient funds"));

        Payment p = billing.chargeOvertime(reservation(NOW, NOW.plusMinutes(10)));

        assertThat(p.getType()).isEqualTo(PaymentType.OVERTIME);
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(p.getFailureReason()).isEqualTo("Insufficient funds");
        assertThat(p.getAmount()).isEqualByComparingTo("1.00");
    }

    @Test
    @DisplayName("US16: no gateway call when there is no overtime")
    void noGatewayCallWithoutOvertime() {
        billing.chargeOvertime(reservation(NOW, NOW));

        verify(gateway, never()).charge(anyString(), any(BigDecimal.class), anyString());
    }

    @Test
    @DisplayName("US16: the courier's company rate is used instead of the platform rate")
    void companyRateIsUsed() {
        pt.ua.tqs.ecodelivery.policy.CompanyPolicyService companies =
                org.mockito.Mockito.mock(pt.ua.tqs.ecodelivery.policy.CompanyPolicyService.class);
        when(companies.forCourier(any())).thenReturn(new pt.ua.tqs.ecodelivery.policy.EffectivePolicy(
                1L, Duration.ofHours(6), new BigDecimal("10.00"), new BigDecimal("0.50"), 1, 20, true,
                null, null, null, null, null));
        ReflectionTestUtils.invokeMethod(billing, "setCompanyPolicies", companies);

        Payment p = billing.chargeOvertime(reservation(NOW, NOW.plusMinutes(10)));

        assertThat(p.getAmount()).isEqualByComparingTo("5.00");
    }

    @Test
    @DisplayName("No overtime charge when the bike came back on time or the session has no end")
    void noOvertime() {
        assertThat(billing.chargeOvertime(reservation(NOW, NOW.minusMinutes(5)))).isNull();
        assertThat(billing.chargeOvertime(reservation(NOW, NOW))).isNull();
        assertThat(billing.chargeOvertime(reservation(NOW, null))).isNull();
        assertThat(billing.chargeOvertime(reservation(null, NOW))).isNull();
    }

    @Test
    @DisplayName("Overtime fee: zero for none, exact minutes and rounded up for started minutes")
    void overtimeFee() {
        assertThat(billing.calculateOvertimeFee(null)).isEqualByComparingTo("0");
        assertThat(billing.calculateOvertimeFee(Duration.ZERO)).isEqualByComparingTo("0");
        assertThat(billing.calculateOvertimeFee(Duration.ofMinutes(-3))).isEqualByComparingTo("0");
        assertThat(billing.calculateOvertimeFee(Duration.ofMinutes(10))).isEqualByComparingTo("1.00");
        assertThat(billing.calculateOvertimeFee(Duration.ofSeconds(61))).isEqualByComparingTo("0.20");
    }

    // ---------------------------------------------------------------- US 11: usage fee

    private Reservation session(Duration used) {
        Reservation r = reservation(null, NOW);
        r.setActualStart(NOW.minus(used));
        return r;
    }

    @ParameterizedTest(name = "{0} used costs {1} €")
    @CsvSource({
            "PT0S,       0.00",
            "PT59M,      0.00",
            "PT1H,       0.00",
            "PT1H0M1S,   1.00",
            "PT2H30M,    2.00",
            "PT4H,       3.00"})
    @DisplayName("DEC-19: usage fee = 1 € per started hour, the first hour free")
    void usageFee(Duration used, BigDecimal expectedFee) {
        assertThat(billing.calculateUsageFee(used)).isEqualByComparingTo(expectedFee);
    }

    @Test
    @DisplayName("DEC-19: the usage fee is charged through the gateway and recorded with the session")
    void chargeUsage() {
        Reservation session = session(Duration.ofHours(2).plusMinutes(30));

        Payment p = billing.chargeUsage(session);

        assertThat(p.getType()).isEqualTo(PaymentType.USAGE);
        assertThat(p.getAmount()).isEqualByComparingTo("2.00");
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(p.getGatewayReference()).isEqualTo("GW-1");
        assertThat(p.getReservation()).isSameAs(session);
        assertThat(p.getCourier()).isSameAs(session.getCourier());
        assertThat(p.getCreatedAt()).isEqualTo(NOW);
        verify(paymentRepository).save(p);
    }

    @Test
    @DisplayName("DEC-26: a usage fee of 0 € (first hour) is not recorded as a payment")
    void freeUsageIsNotRecorded() {
        assertThat(billing.chargeUsage(session(Duration.ofMinutes(60)))).isNull();
        verify(paymentRepository, never()).save(any());
    }

    @Test
    @DisplayName("A refused usage fee is recorded as failed, with the reason")
    void refusedUsageFee() {
        when(gateway.charge(anyString(), any(BigDecimal.class), anyString()))
                .thenReturn(PaymentResult.declined("no funds"));

        Payment p = billing.chargeUsage(session(Duration.ofHours(2)));

        assertThat(p.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(p.getFailureReason()).isEqualTo("no funds");
    }

    @Test
    @DisplayName("US12: a failed usage fee that is paid again stops being owed")
    void retryFailedUsageFee() {
        Payment p = failed(PaymentType.USAGE, "2.00");
        p.setFailureReason("no funds");
        when(paymentRepository.findById(3L)).thenReturn(Optional.of(p));

        Payment paid = billing.retry(3L);

        assertThat(paid.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(paid.getGatewayReference()).isEqualTo("GW-1");
        assertThat(paid.getFailureReason()).isNull();
    }

    @Test
    @DisplayName("A refused deposit cannot be paid again: no bike was released for it")
    void depositCannotBeRetried() {
        when(paymentRepository.findById(4L)).thenReturn(Optional.of(failed(PaymentType.DEPOSIT, "10.00")));

        assertThatThrownBy(() -> billing.retry(4L)).isInstanceOf(BusinessRuleException.class);
        verify(gateway, never()).charge(anyString(), any(BigDecimal.class), anyString());
    }

    // ---------------------------------------------------------------- US 12: owed amount

    private Payment failed(PaymentType type, String amount) {
        Payment p = new Payment();
        p.setType(type);
        p.setAmount(new BigDecimal(amount));
        p.setStatus(PaymentStatus.FAILED);
        return p;
    }

    @Test
    @DisplayName("DEC-33: the owed amount is the sum of the courier's failed charges (failed refunds are not owed by him)")
    void owedAmountIsTheSumOfFailedCharges() {
        when(paymentRepository.findByCourierIdAndStatus(9L, PaymentStatus.FAILED)).thenReturn(List.of(
                failed(PaymentType.USAGE, "3.00"),
                failed(PaymentType.OVERTIME, "4.50"),
                failed(PaymentType.REFUND, "10.00")));

        assertThat(billing.getOwedAmount(9L)).isEqualByComparingTo("7.50");
    }

    @Test
    @DisplayName("DEC-33: a courier without failed charges owes nothing")
    void nothingOwedWithoutFailedCharges() {
        when(paymentRepository.findByCourierIdAndStatus(9L, PaymentStatus.FAILED)).thenReturn(List.of());

        assertThat(billing.getOwedAmount(9L)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("A payment is found by id, and an unknown id is reported")
    void getPayment() {
        Payment payment = new Payment();
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.findById(2L)).thenReturn(Optional.empty());

        assertThat(billing.getPayment(1L)).isSameAs(payment);
        assertThatThrownBy(() -> billing.getPayment(2L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("Payments of a courier come from the repository")
    void findByCourier() {
        Payment payment = new Payment();
        when(paymentRepository.findByCourierIdOrderByCreatedAtDesc(9L)).thenReturn(List.of(payment));

        assertThat(billing.findByCourier(9L)).containsExactly(payment);
    }
}

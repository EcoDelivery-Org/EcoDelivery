package pt.ua.tqs.ecodelivery.payment;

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

    @Test
    @DisplayName("A declined deposit is recorded as FAILED with the gateway reference")
    void declinedDeposit() {
        PaymentGatewayPort gateway = org.mockito.Mockito.mock(PaymentGatewayPort.class);
        when(gateway.charge(any(), any())).thenReturn(GatewayResult.declined("REF-1", "Card declined"));
        BillingService b = new BillingService(paymentRepository,
                new PolicyService(20, Duration.ofHours(6), new BigDecimal("10.00"), new BigDecimal("0.10"), 1,
                        Duration.ofMinutes(15)), gateway, Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));

        Payment p = b.chargeDeposit(reservation(NOW, null));

        assertThat(p.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(p.getGatewayReference()).isEqualTo("REF-1");
    }

    @Test
    @DisplayName("Refund goes through the gateway using the deposit's reference")
    void refundUsesGateway() {
        PaymentGatewayPort gateway = org.mockito.Mockito.mock(PaymentGatewayPort.class);
        when(gateway.refund("DEP-1", new BigDecimal("10.00"))).thenReturn(GatewayResult.approved("RF-1"));
        Payment deposit = new Payment();
        deposit.setAmount(new BigDecimal("10.00"));
        deposit.setGatewayReference("DEP-1");
        when(paymentRepository.findByReservationIdAndTypeAndStatus(5L, PaymentType.DEPOSIT, PaymentStatus.SUCCEEDED))
                .thenReturn(List.of(deposit));
        BillingService b = new BillingService(paymentRepository,
                new PolicyService(20, Duration.ofHours(6), new BigDecimal("10.00"), new BigDecimal("0.10"), 1,
                        Duration.ofMinutes(15)), gateway, Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));

        Payment refund = b.refundDeposit(reservation(NOW, null));

        assertThat(refund.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(refund.getGatewayReference()).isEqualTo("RF-1");
    }
}

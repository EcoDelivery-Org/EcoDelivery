package pt.ua.tqs.ecodelivery.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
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
import pt.ua.tqs.ecodelivery.port.PaymentGatewayPort.GatewayResult;
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BillingServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 23, 10, 0);

    @Mock
    private PaymentRepository paymentRepository;

    private BillingService billing;

    @BeforeEach
    void setUp() {
        PolicyService policy = new PolicyService(20, Duration.ofHours(6), new BigDecimal("10.00"),
                new BigDecimal("0.10"), 1, Duration.ofMinutes(15));
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        billing = new BillingService(paymentRepository, policy, clock);
        when(paymentRepository.save(any(Payment.class))).then(returnsFirstArg());
    }

    private Reservation reservation(LocalDateTime plannedEnd, LocalDateTime actualEnd) {
        Reservation r = new Reservation();
        ReflectionTestUtils.setField(r, "id", 5L);
        r.setCourier(new Courier());
        r.setPlannedEnd(plannedEnd);
        r.setActualEnd(actualEnd);
        return r;
    }

    @Test
    @DisplayName("The deposit is charged at the configured amount and recorded as succeeded")
    void chargeDeposit() {
        Payment p = billing.chargeDeposit(reservation(NOW, null));

        assertThat(p.getType()).isEqualTo(PaymentType.DEPOSIT);
        assertThat(p.getAmount()).isEqualByComparingTo("10.00");
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(p.getGatewayReference()).startsWith("SIM-");
        assertThat(p.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("Refund repeats the amount of the deposit that was charged")
    void refundDeposit() {
        Payment deposit = new Payment();
        deposit.setAmount(new BigDecimal("10.00"));
        when(paymentRepository.findByReservationIdAndTypeAndStatus(5L, PaymentType.DEPOSIT, PaymentStatus.SUCCEEDED))
                .thenReturn(List.of(deposit));

        Payment refund = billing.refundDeposit(reservation(NOW, null));

        assertThat(refund.getType()).isEqualTo(PaymentType.REFUND);
        assertThat(refund.getAmount()).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("No refund when no deposit was charged")
    void refundWithoutDeposit() {
        when(paymentRepository.findByReservationIdAndTypeAndStatus(5L, PaymentType.DEPOSIT, PaymentStatus.SUCCEEDED))
                .thenReturn(List.of());

        assertThat(billing.refundDeposit(reservation(NOW, null))).isNull();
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
    @DisplayName("DEC-19/DEC-20: the usage fee is recorded with the session as a succeeded (simulated) payment")
    void chargeUsage() {
        Reservation session = session(Duration.ofHours(2).plusMinutes(30));

        Payment p = billing.chargeUsage(session);

        assertThat(p.getType()).isEqualTo(PaymentType.USAGE);
        assertThat(p.getAmount()).isEqualByComparingTo("2.00");
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(p.getGatewayReference()).startsWith("SIM-");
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

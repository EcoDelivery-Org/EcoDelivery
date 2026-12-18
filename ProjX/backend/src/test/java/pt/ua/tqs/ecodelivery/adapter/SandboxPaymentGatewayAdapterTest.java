package pt.ua.tqs.ecodelivery.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import pt.ua.tqs.ecodelivery.port.PaymentResult;

/** The payment sandbox used in place of a real gateway (US15). */
class SandboxPaymentGatewayAdapterTest {

    @Test
    @DisplayName("Approving sandbox: a positive charge is approved with a unique sandbox reference")
    void approvesCharge() {
        SandboxPaymentGatewayAdapter sandbox = new SandboxPaymentGatewayAdapter(true);

        PaymentResult first = sandbox.charge("courier-1", new BigDecimal("10.00"), "Deposit");
        PaymentResult second = sandbox.charge("courier-1", new BigDecimal("10.00"), "Deposit");

        assertThat(first.approved()).isTrue();
        assertThat(first.reference()).startsWith("SBX-");
        assertThat(first.failureReason()).isNull();
        assertThat(second.reference()).isNotEqualTo(first.reference());
    }

    @Test
    @DisplayName("Declining sandbox: every charge is declined with a reason and no reference")
    void declinesCharge() {
        SandboxPaymentGatewayAdapter sandbox = new SandboxPaymentGatewayAdapter(false);

        PaymentResult result = sandbox.charge("courier-1", new BigDecimal("10.00"), "Deposit");

        assertThat(result.approved()).isFalse();
        assertThat(result.reference()).isNull();
        assertThat(result.failureReason()).isNotBlank();
    }

    @Test
    @DisplayName("A missing payer or a zero or negative amount is declined")
    void declinesInvalidCharge() {
        SandboxPaymentGatewayAdapter sandbox = new SandboxPaymentGatewayAdapter(true);

        assertThat(sandbox.charge(null, BigDecimal.TEN, "Deposit").approved()).isFalse();
        assertThat(sandbox.charge(" ", BigDecimal.TEN, "Deposit").approved()).isFalse();
        assertThat(sandbox.charge("courier-1", null, "Deposit").approved()).isFalse();
        assertThat(sandbox.charge("courier-1", BigDecimal.ZERO, "Deposit").approved()).isFalse();
        assertThat(sandbox.charge("courier-1", new BigDecimal("-1"), "Deposit").approved()).isFalse();
    }

    @Test
    @DisplayName("A refund of a known charge is approved, also when charges are being declined")
    void approvesRefund() {
        SandboxPaymentGatewayAdapter sandbox = new SandboxPaymentGatewayAdapter(false);

        PaymentResult result = sandbox.refund("SBX-123", new BigDecimal("10.00"));

        assertThat(result.approved()).isTrue();
        assertThat(result.reference()).startsWith("SBX-");
    }

    @Test
    @DisplayName("A refund without the original charge reference or with no amount is declined")
    void declinesInvalidRefund() {
        SandboxPaymentGatewayAdapter sandbox = new SandboxPaymentGatewayAdapter(true);

        assertThat(sandbox.refund(null, BigDecimal.TEN).approved()).isFalse();
        assertThat(sandbox.refund("", BigDecimal.TEN).approved()).isFalse();
        assertThat(sandbox.refund("SBX-1", BigDecimal.ZERO).approved()).isFalse();
    }
}

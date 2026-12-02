package pt.ua.tqs.ecodelivery.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SimulatedPaymentGatewayAdapterTest {

    @Test
    @DisplayName("Approves valid charges and refunds")
    void approves() {
        var gw = new SimulatedPaymentGatewayAdapter(false, null);
        var charge = gw.charge(1L, new BigDecimal("10.00"));
        assertThat(charge.approved()).isTrue();
        assertThat(charge.reference()).startsWith("SIM-");
        assertThat(gw.refund(charge.reference(), new BigDecimal("10.00")).approved()).isTrue();
    }

    @Test
    @DisplayName("Declines when simulating decline, above the limit, or for invalid amounts")
    void declines() {
        assertThat(new SimulatedPaymentGatewayAdapter(true, null).charge(1L, BigDecimal.TEN).approved()).isFalse();
        var limited = new SimulatedPaymentGatewayAdapter(false, new BigDecimal("5"));
        assertThat(limited.charge(1L, BigDecimal.TEN).approved()).isFalse();
        assertThat(limited.charge(1L, new BigDecimal("5")).approved()).isTrue();
        assertThat(limited.charge(1L, BigDecimal.ZERO).failureReason()).isEqualTo("Invalid amount");
        assertThat(limited.refund(null, BigDecimal.TEN).approved()).isFalse();
    }
}

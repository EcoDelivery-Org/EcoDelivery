package pt.ua.tqs.ecodelivery.adapter;

import java.math.BigDecimal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pt.ua.tqs.ecodelivery.port.PaymentGatewayPort;

/**
 * Simulated payment gateway. It approves every request unless
 * {@code ecodelivery.payment.gateway.simulate-decline=true}, or the amount exceeds
 * {@code ecodelivery.payment.gateway.decline-above} (when set). A real provider adapter can replace
 * it without changing the billing logic.
 */
@Component
public class SimulatedPaymentGatewayAdapter implements PaymentGatewayPort {

    private static final Logger log = LoggerFactory.getLogger(SimulatedPaymentGatewayAdapter.class);

    private final boolean simulateDecline;
    private final BigDecimal declineAbove;

    public SimulatedPaymentGatewayAdapter(
            @Value("${ecodelivery.payment.gateway.simulate-decline:false}") boolean simulateDecline,
            @Value("${ecodelivery.payment.gateway.decline-above:#{null}}") BigDecimal declineAbove) {
        this.simulateDecline = simulateDecline;
        this.declineAbove = declineAbove;
    }

    @Override
    public GatewayResult charge(Long courierId, BigDecimal amount) {
        String reference = "SIM-" + UUID.randomUUID();
        if (amount == null || amount.signum() <= 0) {
            return GatewayResult.declined(reference, "Invalid amount");
        }
        if (simulateDecline || (declineAbove != null && amount.compareTo(declineAbove) > 0)) {
            log.warn("Gateway declined charge of {} for courier {}", amount, courierId);
            return GatewayResult.declined(reference, "Card declined");
        }
        log.info("Gateway approved charge of {} for courier {} ({})", amount, courierId, reference);
        return GatewayResult.approved(reference);
    }

    @Override
    public GatewayResult refund(String originalReference, BigDecimal amount) {
        String reference = "SIM-RF-" + UUID.randomUUID();
        if (originalReference == null || amount == null || amount.signum() <= 0) {
            return GatewayResult.declined(reference, "Nothing to refund");
        }
        log.info("Gateway refunded {} of {} ({})", amount, originalReference, reference);
        return GatewayResult.approved(reference);
    }
}

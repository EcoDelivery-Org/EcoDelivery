package pt.ua.tqs.ecodelivery.adapter;

import java.math.BigDecimal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pt.ua.tqs.ecodelivery.port.PaymentGatewayPort;
import pt.ua.tqs.ecodelivery.port.PaymentResult;

/**
 * Payment sandbox: a stand-in for a real payment provider (US15). No money moves. With
 * {@code ecodelivery.payment.sandbox.approve=false} every charge is declined, which lets the
 * refused-deposit path (BR8) be exercised end to end. Refunds of a known charge are always approved.
 */
@Component
public class SandboxPaymentGatewayAdapter implements PaymentGatewayPort {

    private static final Logger log = LoggerFactory.getLogger(SandboxPaymentGatewayAdapter.class);

    private final boolean approve;

    public SandboxPaymentGatewayAdapter(@Value("${ecodelivery.payment.sandbox.approve:true}") boolean approve) {
        this.approve = approve;
    }

    @Override
    public PaymentResult charge(String payerReference, BigDecimal amount, String description) {
        if (payerReference == null || payerReference.isBlank()) {
            return PaymentResult.declined("Unknown payer");
        }
        if (!isPositive(amount)) {
            return PaymentResult.declined("Invalid amount");
        }
        if (!approve) {
            log.info("Sandbox: declined {} for {} ({})", amount, payerReference, description);
            return PaymentResult.declined("Card declined by the payment sandbox");
        }
        String reference = newReference();
        log.info("Sandbox: charged {} to {} ({}) as {}", amount, payerReference, description, reference);
        return PaymentResult.approved(reference);
    }

    @Override
    public PaymentResult refund(String originalReference, BigDecimal amount) {
        if (originalReference == null || originalReference.isBlank()) {
            return PaymentResult.declined("Unknown original charge");
        }
        if (!isPositive(amount)) {
            return PaymentResult.declined("Invalid amount");
        }
        String reference = newReference();
        log.info("Sandbox: refunded {} of {} as {}", amount, originalReference, reference);
        return PaymentResult.approved(reference);
    }

    private static boolean isPositive(BigDecimal amount) {
        return amount != null && amount.signum() > 0;
    }

    private static String newReference() {
        return "SBX-" + UUID.randomUUID();
    }
}

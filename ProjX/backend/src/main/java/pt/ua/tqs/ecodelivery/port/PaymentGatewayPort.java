package pt.ua.tqs.ecodelivery.port;

import java.math.BigDecimal;

/**
 * Port to the payment gateway (US15). The business logic charges and refunds through it, so the
 * sandbox used today can be replaced by a real provider without changing the billing rules.
 */
public interface PaymentGatewayPort {

    /** Charges {@code amount} to the payer identified by {@code payerReference}. */
    PaymentResult charge(String payerReference, BigDecimal amount, String description);

    /** Refunds {@code amount} of the earlier charge identified by {@code originalReference}. */
    PaymentResult refund(String originalReference, BigDecimal amount);
}

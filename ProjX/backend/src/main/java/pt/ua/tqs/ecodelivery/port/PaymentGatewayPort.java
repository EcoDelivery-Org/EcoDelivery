package pt.ua.tqs.ecodelivery.port;

import java.math.BigDecimal;

/** Port to a payment gateway: charges and refunds amounts. */
public interface PaymentGatewayPort {

    /** Charges {@code amount} to the courier's company; never throws for a refusal. */
    GatewayResult charge(Long courierId, BigDecimal amount);

    /** Refunds {@code amount} of the earlier charge identified by {@code originalReference}. */
    GatewayResult refund(String originalReference, BigDecimal amount);

    /** Outcome of a gateway call. */
    record GatewayResult(boolean approved, String reference, String failureReason) {

        public static GatewayResult approved(String reference) {
            return new GatewayResult(true, reference, null);
        }

        public static GatewayResult declined(String reference, String reason) {
            return new GatewayResult(false, reference, reason);
        }
    }
}

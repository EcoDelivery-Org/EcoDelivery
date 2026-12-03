package pt.ua.tqs.ecodelivery.port;

/**
 * Answer of the payment gateway: approved with the gateway's reference, or declined with a reason.
 */
public record PaymentResult(boolean approved, String reference, String failureReason) {

    public static PaymentResult approved(String reference) {
        return new PaymentResult(true, reference, null);
    }

    public static PaymentResult declined(String failureReason) {
        return new PaymentResult(false, null, failureReason);
    }
}

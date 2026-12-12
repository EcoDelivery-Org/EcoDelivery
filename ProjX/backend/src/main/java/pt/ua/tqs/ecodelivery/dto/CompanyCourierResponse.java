package pt.ua.tqs.ecodelivery.dto;

import java.math.BigDecimal;

/** A courier of an institutional client, as the backoffice lists it, with what they owe (DEC-44, DEC-33). */
public record CompanyCourierResponse(Long id, String name, String email, String phone, BigDecimal owedAmount) {
}

package pt.ua.tqs.ecodelivery.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;

/** The payments of a company's couriers in a period, for the costs of the backoffice (DEC-46). */
@DataJpaTest
@DisplayName("PaymentRepository — payments of a company's couriers in a period (DEC-46)")
class PaymentRepositoryTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 1, 0, 0);
    private static final LocalDateTime END = LocalDateTime.of(2026, 12, 3, 0, 0);

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private PaymentRepository paymentRepository;

    private Company company;
    private Courier courier;
    private Courier otherCourier;

    @BeforeEach
    void setUp() {
        company = company("Rapid Parcels");
        courier = courier("ana@rapidparcels.pt", company);
        otherCourier = courier("rui@other.pt", company("Other"));
    }

    private Company company(String name) {
        Company c = new Company();
        c.setName(name);
        return entityManager.persist(c);
    }

    private Courier courier(String email, Company of) {
        Courier c = new Courier();
        c.setName(email);
        c.setEmail(email);
        c.setCompany(of);
        return entityManager.persist(c);
    }

    private Payment payment(Courier of, LocalDateTime createdAt) {
        Payment p = new Payment();
        p.setCourier(of);
        p.setType(PaymentType.USAGE);
        p.setAmount(new BigDecimal("1.00"));
        p.setStatus(PaymentStatus.SUCCEEDED);
        p.setCreatedAt(createdAt);
        return entityManager.persist(p);
    }

    @Test
    @DisplayName("DEC-46: only the payments of the company's couriers created from the start (included) "
            + "to the end (excluded)")
    void companyPaymentsInThePeriod() {
        Payment atStart = payment(courier, START);
        Payment inside = payment(courier, START.plusDays(1));
        payment(courier, START.minusSeconds(1));       // before the period
        payment(courier, END);                         // the end is excluded
        payment(otherCourier, START.plusHours(1));     // another company

        assertThat(paymentRepository.findCompanyPayments(company.getId(), START, END))
                .containsExactlyInAnyOrder(atStart, inside);
    }
}

package pt.ua.tqs.ecodelivery.repository;

import java.util.List;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;

/** Data access for Payment. */
@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findByCourierIdOrderByCreatedAtDesc(Long courierId);

    List<Payment> findByReservationIdAndTypeAndStatus(Long reservationId, PaymentType type, PaymentStatus status);

    List<Payment> findByReservationIdOrderByCreatedAtAsc(Long reservationId);

    List<Payment> findByCourierIdAndStatus(Long courierId, PaymentStatus status);

    /** Payments of the company's couriers created from {@code start} (included) to {@code end} (excluded). */
    @Query("select p from Payment p where p.courier.company.id = :companyId"
            + " and p.createdAt >= :start and p.createdAt < :end")
    List<Payment> findCompanyPayments(@Param("companyId") Long companyId, @Param("start") LocalDateTime start,
                                      @Param("end") LocalDateTime end);
}

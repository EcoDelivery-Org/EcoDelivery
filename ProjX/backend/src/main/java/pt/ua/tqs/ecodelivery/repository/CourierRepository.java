package pt.ua.tqs.ecodelivery.repository;

import java.util.Optional;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import pt.ua.tqs.ecodelivery.model.Courier;

/** Data access for Courier. */
@Repository
public interface CourierRepository extends JpaRepository<Courier, Long> {
    List<Courier> findByCompanyId(Long companyId);

    boolean existsByEmailIgnoreCase(String email);

    Optional<Courier> findFirstByEmailIgnoreCase(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Courier c where c.id = :id")
    Optional<Courier> lockById(@Param("id") Long id);
}

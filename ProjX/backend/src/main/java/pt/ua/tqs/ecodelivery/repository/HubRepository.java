package pt.ua.tqs.ecodelivery.repository;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import pt.ua.tqs.ecodelivery.model.Hub;

/** Data access for Hub. Query methods are added with the stories that need them. */
@Repository
public interface HubRepository extends JpaRepository<Hub, Long> {
    boolean existsByName(String name);
    Optional<Hub> findByName(String name);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from Hub h where h.id = :id")
    Optional<Hub> lockById(@Param("id") Long id);
}

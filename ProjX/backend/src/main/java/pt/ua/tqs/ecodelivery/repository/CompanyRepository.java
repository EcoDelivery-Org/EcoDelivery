package pt.ua.tqs.ecodelivery.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import pt.ua.tqs.ecodelivery.model.Company;

/** Data access for Company. */
@Repository
public interface CompanyRepository extends JpaRepository<Company, Long> {
    boolean existsByNameIgnoreCase(String name);

    Optional<Company> findFirstByNameIgnoreCase(String name);
}

package pt.ua.tqs.ecodelivery.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import pt.ua.tqs.ecodelivery.model.CompanyPolicy;

/** Data access for the usage policies of the institutional clients (US13). */
@Repository
public interface CompanyPolicyRepository extends JpaRepository<CompanyPolicy, Long> {

    Optional<CompanyPolicy> findByCompanyId(Long companyId);
}

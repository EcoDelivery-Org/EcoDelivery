package pt.ua.tqs.ecodelivery.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import pt.ua.tqs.ecodelivery.model.UserAccount;
import pt.ua.tqs.ecodelivery.model.UserRole;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {
    Optional<UserAccount> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByRole(UserRole role);

    long countByRoleAndEnabledTrue(UserRole role);
}
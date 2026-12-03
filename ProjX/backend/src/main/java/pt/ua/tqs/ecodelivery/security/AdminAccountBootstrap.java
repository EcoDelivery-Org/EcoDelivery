package pt.ua.tqs.ecodelivery.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.StringUtils;
import pt.ua.tqs.ecodelivery.model.UserAccount;
import pt.ua.tqs.ecodelivery.model.UserRole;
import pt.ua.tqs.ecodelivery.repository.UserAccountRepository;

@Configuration
@ConditionalOnProperty(name = "ecodelivery.security.enabled", havingValue = "true")
public class AdminAccountBootstrap {

    @Bean
    ApplicationRunner bootstrapAdmin(UserAccountRepository userRepository, PasswordEncoder passwordEncoder,
                                     @Value("${ecodelivery.security.bootstrap-admin.email:}") String email,
                                     @Value("${ecodelivery.security.bootstrap-admin.password:}") String password) {
        return args -> {
            if (userRepository.existsByRole(UserRole.ADMIN)) {
                return;
            }
            if (!StringUtils.hasText(email) || !StringUtils.hasText(password)) {
                throw new IllegalStateException("Configure ECODELIVERY_ADMIN_EMAIL and ECODELIVERY_ADMIN_PASSWORD "
                        + "to bootstrap the first admin while security is enabled");
            }
            UserAccount admin = new UserAccount(email.trim().toLowerCase(), passwordEncoder.encode(password),
                    UserRole.ADMIN);
            userRepository.save(admin);
        };
    }
}
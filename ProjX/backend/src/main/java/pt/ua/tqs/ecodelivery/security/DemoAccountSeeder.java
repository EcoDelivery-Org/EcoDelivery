package pt.ua.tqs.ecodelivery.security;

import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import pt.ua.tqs.ecodelivery.model.UserAccount;
import pt.ua.tqs.ecodelivery.model.UserRole;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.UserAccountRepository;

/**
 * Creates one account per role for the demo data, so every view of the web client can be tried out.
 * Runs only with security enabled and ECODELIVERY_DEMO_PASSWORD set; existing accounts are never touched.
 */
@Component
@Order(10)
@ConditionalOnProperty(name = "ecodelivery.security.enabled", havingValue = "true")
public class DemoAccountSeeder implements ApplicationRunner {

    static final String OPERATOR_EMAIL = "operador@ecodelivery.pt";
    static final String TECHNICIAN_EMAIL = "tecnico@ecodelivery.pt";
    static final String MANAGER_EMAIL = "gestor@ecocargo.pt";
    static final String COURIER_EMAIL = "ana.silva@ecocargo.pt";
    static final String DEMO_COMPANY = "EcoCargo Lda";

    private static final Logger log = LoggerFactory.getLogger(DemoAccountSeeder.class);

    private final UserAccountRepository userRepository;
    private final CourierRepository courierRepository;
    private final CompanyRepository companyRepository;
    private final PasswordEncoder passwordEncoder;
    private final String demoPassword;

    public DemoAccountSeeder(UserAccountRepository userRepository, CourierRepository courierRepository,
                             CompanyRepository companyRepository, PasswordEncoder passwordEncoder,
                             @Value("${ecodelivery.security.demo-password:}") String demoPassword) {
        this.userRepository = userRepository;
        this.courierRepository = courierRepository;
        this.companyRepository = companyRepository;
        this.passwordEncoder = passwordEncoder;
        this.demoPassword = demoPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!StringUtils.hasText(demoPassword)) {
            return;
        }
        create(OPERATOR_EMAIL, UserRole.OPERATOR, account -> { });
        create(TECHNICIAN_EMAIL, UserRole.TECHNICIAN, account -> { });
        companyRepository.findFirstByNameIgnoreCase(DEMO_COMPANY).ifPresent(company ->
                create(MANAGER_EMAIL, UserRole.COMPANY_MANAGER, account -> account.setCompany(company)));
        courierRepository.findFirstByEmailIgnoreCase(COURIER_EMAIL).ifPresent(courier ->
                create(COURIER_EMAIL, UserRole.COURIER, account -> account.setCourier(courier)));
    }

    private void create(String email, UserRole role, Consumer<UserAccount> link) {
        if (userRepository.existsByEmailIgnoreCase(email)) {
            return;
        }
        UserAccount account = new UserAccount(email, passwordEncoder.encode(demoPassword), role);
        link.accept(account);
        userRepository.save(account);
        log.info("Created demo {} account {}", role, email);
    }
}

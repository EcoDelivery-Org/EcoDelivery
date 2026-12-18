package pt.ua.tqs.ecodelivery.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.UserAccount;
import pt.ua.tqs.ecodelivery.model.UserRole;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.UserAccountRepository;

@ExtendWith(MockitoExtension.class)
class DemoAccountSeederTest {

    @Mock
    private UserAccountRepository userRepository;
    @Mock
    private CourierRepository courierRepository;
    @Mock
    private CompanyRepository companyRepository;
    @Mock
    private PasswordEncoder passwordEncoder;

    private final Company company = new Company();
    private final Courier courier = new Courier();

    @BeforeEach
    void setUp() {
        lenient().when(passwordEncoder.encode("demo-password")).thenReturn("hashed");
        lenient().when(companyRepository.findFirstByNameIgnoreCase(DemoAccountSeeder.DEMO_COMPANY))
                .thenReturn(Optional.of(company));
        lenient().when(courierRepository.findFirstByEmailIgnoreCase(DemoAccountSeeder.COURIER_EMAIL))
                .thenReturn(Optional.of(courier));
    }

    private DemoAccountSeeder seeder(String password) {
        return new DemoAccountSeeder(userRepository, courierRepository, companyRepository, passwordEncoder, password);
    }

    @Test
    void createsNothingWithoutDemoPassword() {
        seeder("").run(null);

        verify(userRepository, never()).save(any());
    }

    @Test
    void createsOneLinkedAccountPerRole() {
        when(userRepository.existsByEmailIgnoreCase(anyString())).thenReturn(false);

        seeder("demo-password").run(null);

        ArgumentCaptor<UserAccount> saved = ArgumentCaptor.forClass(UserAccount.class);
        verify(userRepository, times(4)).save(saved.capture());
        List<UserAccount> accounts = saved.getAllValues();
        assertThat(accounts).extracting(UserAccount::getRole).containsExactly(
                UserRole.OPERATOR, UserRole.TECHNICIAN, UserRole.COMPANY_MANAGER, UserRole.COURIER);
        assertThat(accounts).allSatisfy(account -> assertThat(account.getPasswordHash()).isEqualTo("hashed"));
        assertThat(accounts.get(2).getCompany()).isSameAs(company);
        assertThat(accounts.get(3).getCourier()).isSameAs(courier);
        assertThat(accounts.get(0).getCompany()).isNull();
        assertThat(accounts.get(0).getCourier()).isNull();
    }

    @Test
    void keepsExistingAccountsAndSkipsMissingDemoData() {
        when(userRepository.existsByEmailIgnoreCase(anyString())).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase(DemoAccountSeeder.OPERATOR_EMAIL)).thenReturn(true);
        when(companyRepository.findFirstByNameIgnoreCase(DemoAccountSeeder.DEMO_COMPANY)).thenReturn(Optional.empty());
        when(courierRepository.findFirstByEmailIgnoreCase(DemoAccountSeeder.COURIER_EMAIL)).thenReturn(Optional.empty());

        seeder("demo-password").run(null);

        ArgumentCaptor<UserAccount> saved = ArgumentCaptor.forClass(UserAccount.class);
        verify(userRepository).save(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo(UserRole.TECHNICIAN);
    }
}

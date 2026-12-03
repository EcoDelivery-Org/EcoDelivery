package pt.ua.tqs.ecodelivery.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import pt.ua.tqs.ecodelivery.dto.CompanyPolicyRequest;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.CompanyPolicy;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.repository.CompanyPolicyRepository;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;

/** US13: usage policies configured by each institutional client, on top of the platform defaults. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CompanyPolicyServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 10, 0);

    @Mock
    private CompanyPolicyRepository policyRepository;

    @Mock
    private CompanyRepository companyRepository;

    private CompanyPolicyService service;
    private Company company;

    @BeforeEach
    void setUp() {
        PolicyService defaults = new PolicyService(20, Duration.ofHours(4), new BigDecimal("10.00"),
                new BigDecimal("0.10"), 1, Duration.ofMinutes(15));
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        service = new CompanyPolicyService(policyRepository, companyRepository, defaults, clock);

        company = new Company();
        ReflectionTestUtils.setField(company, "id", 7L);
        company.setName("ACME");
        when(companyRepository.findById(7L)).thenReturn(Optional.of(company));
        when(companyRepository.findById(99L)).thenReturn(Optional.empty());
        when(policyRepository.findByCompanyId(7L)).thenReturn(Optional.empty());
        when(policyRepository.save(any(CompanyPolicy.class))).then(returnsFirstArg());
    }

    private CompanyPolicy stored(Integer minutes, String deposit, String rate, Integer maxActive) {
        CompanyPolicy p = new CompanyPolicy(company);
        p.setMaxUsageDurationMinutes(minutes);
        p.setDepositAmount(deposit == null ? null : new BigDecimal(deposit));
        p.setOvertimeRatePerMinute(rate == null ? null : new BigDecimal(rate));
        p.setMaxActiveReservationsPerCourier(maxActive);
        when(policyRepository.findByCompanyId(7L)).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    @DisplayName("A company without its own policy gets the platform defaults (US13)")
    void defaultsWhenNotConfigured() {
        EffectivePolicy p = service.getPolicy(7L);

        assertThat(p.companyId()).isEqualTo(7L);
        assertThat(p.maxUsageDuration()).isEqualTo(Duration.ofHours(4));
        assertThat(p.depositAmount()).isEqualByComparingTo("10.00");
        assertThat(p.overtimeRatePerMinute()).isEqualByComparingTo("0.10");
        assertThat(p.maxActiveReservationsPerCourier()).isEqualTo(1);
        assertThat(p.minBatteryLevel()).isEqualTo(20);
        assertThat(p.customized()).isFalse();
        assertThat(p.updatedAt()).isNull();
        assertThat(p.configuredMaxUsageDurationMinutes()).isNull();
        assertThat(p.configuredDepositAmount()).isNull();
    }

    @Test
    @DisplayName("Values set by the company replace the defaults; values it left empty keep the default (US13)")
    void companyValuesOverrideDefaults() {
        stored(360, null, "0.25", null);

        EffectivePolicy p = service.getPolicy(7L);

        assertThat(p.maxUsageDuration()).isEqualTo(Duration.ofHours(6));
        assertThat(p.overtimeRatePerMinute()).isEqualByComparingTo("0.25");
        assertThat(p.depositAmount()).isEqualByComparingTo("10.00");
        assertThat(p.maxActiveReservationsPerCourier()).isEqualTo(1);
        assertThat(p.customized()).isTrue();
        assertThat(p.configuredMaxUsageDurationMinutes()).isEqualTo(360);
        assertThat(p.configuredOvertimeRatePerMinute()).isEqualByComparingTo("0.25");
    }

    @Test
    @DisplayName("Scenario D: the manager changes the maximum usage duration and the new value is stored (US13)")
    void updateStoresNewValues() {
        EffectivePolicy p = service.updatePolicy(7L,
                new CompanyPolicyRequest(300, new BigDecimal("5.00"), new BigDecimal("0.20"), 2));

        assertThat(p.maxUsageDuration()).isEqualTo(Duration.ofMinutes(300));
        assertThat(p.depositAmount()).isEqualByComparingTo("5.00");
        assertThat(p.overtimeRatePerMinute()).isEqualByComparingTo("0.20");
        assertThat(p.maxActiveReservationsPerCourier()).isEqualTo(2);
        assertThat(p.customized()).isTrue();
        assertThat(p.updatedAt()).isEqualTo(NOW);
        verify(policyRepository).save(any(CompanyPolicy.class));
    }

    @Test
    @DisplayName("An update replaces the earlier company values: an empty field goes back to the default (US13)")
    void updateReplacesEarlierValues() {
        CompanyPolicy existing = stored(360, "5.00", "0.25", 3);

        EffectivePolicy p = service.updatePolicy(7L, new CompanyPolicyRequest(120, null, null, null));

        assertThat(existing.getMaxUsageDurationMinutes()).isEqualTo(120);
        assertThat(p.maxUsageDuration()).isEqualTo(Duration.ofMinutes(120));
        assertThat(p.depositAmount()).isEqualByComparingTo("10.00");
        assertThat(p.overtimeRatePerMinute()).isEqualByComparingTo("0.10");
        assertThat(p.maxActiveReservationsPerCourier()).isEqualTo(1);
    }

    @Test
    @DisplayName("A company can set the deposit to zero, so no deposit is required for its couriers (US13, BR8)")
    void zeroDepositMeansNoDeposit() {
        EffectivePolicy p = service.updatePolicy(7L, new CompanyPolicyRequest(null, BigDecimal.ZERO, null, null));

        assertThat(p.depositAmount()).isEqualByComparingTo("0");
        assertThat(p.isDepositRequired()).isFalse();
    }

    @Test
    @DisplayName("Resetting the policy removes the company values, so the defaults apply again (US13)")
    void resetGoesBackToDefaults() {
        CompanyPolicy existing = stored(360, "5.00", "0.25", 3);

        EffectivePolicy p = service.resetPolicy(7L);

        verify(policyRepository).delete(existing);
        assertThat(p.customized()).isFalse();
        assertThat(p.maxUsageDuration()).isEqualTo(Duration.ofHours(4));
    }

    @Test
    @DisplayName("An unknown company is reported and nothing is stored (US13)")
    void unknownCompany() {
        CompanyPolicyRequest request = new CompanyPolicyRequest(60, null, null, null);

        assertThatThrownBy(() -> service.getPolicy(99L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.updatePolicy(99L, request)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.resetPolicy(99L)).isInstanceOf(ResourceNotFoundException.class);
        verify(policyRepository, never()).save(any());
    }

    @Test
    @DisplayName("The policy of a courier is the policy of their company; defaults when they have no company (US13)")
    void policyForCourier() {
        stored(360, null, null, null);
        Courier withCompany = new Courier();
        withCompany.setCompany(company);

        assertThat(service.forCourier(withCompany).maxUsageDuration()).isEqualTo(Duration.ofHours(6));
        EffectivePolicy none = service.forCourier(new Courier());
        assertThat(none.companyId()).isNull();
        assertThat(none.maxUsageDuration()).isEqualTo(Duration.ofHours(4));
        assertThat(service.forCourier(null).customized()).isFalse();
    }
}

package pt.ua.tqs.ecodelivery.policy;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.dto.CompanyPolicyRequest;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.CompanyPolicy;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.repository.CompanyPolicyRepository;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;

/**
 * US13: usage policies configured by each institutional client. A company's own values take the
 * place of the platform defaults read by {@link PolicyService}; values it did not set keep the default.
 */
@Service
public class CompanyPolicyService {

    private final CompanyPolicyRepository policyRepository;
    private final CompanyRepository companyRepository;
    private final PolicyService defaults;
    private final Clock clock;

    public CompanyPolicyService(CompanyPolicyRepository policyRepository, CompanyRepository companyRepository,
                                PolicyService defaults, Clock clock) {
        this.policyRepository = policyRepository;
        this.companyRepository = companyRepository;
        this.defaults = defaults;
        this.clock = clock;
    }

    /** The policy in force for the company. */
    @Transactional(readOnly = true)
    public EffectivePolicy getPolicy(Long companyId) {
        Company company = findCompany(companyId);
        return effective(company.getId(), policyRepository.findByCompanyId(company.getId()).orElse(null));
    }

    /**
     * The policy that applies to a courier: their company's, or the platform defaults when they
     * have no company. Entry point for the reservation and session rules.
     */
    @Transactional(readOnly = true)
    public EffectivePolicy forCourier(Courier courier) {
        if (courier == null || courier.getCompany() == null) {
            return effective(null, null);
        }
        Long companyId = courier.getCompany().getId();
        return effective(companyId, policyRepository.findByCompanyId(companyId).orElse(null));
    }

    /** Scenario D: the company replaces its policy values; empty values go back to the defaults. */
    @Transactional
    public EffectivePolicy updatePolicy(Long companyId, CompanyPolicyRequest request) {
        Company company = findCompany(companyId);
        CompanyPolicy policy = policyRepository.findByCompanyId(company.getId())
                .orElseGet(() -> new CompanyPolicy(company));
        policy.setMaxUsageDurationMinutes(request.maxUsageDurationMinutes());
        policy.setDepositAmount(request.depositAmount());
        policy.setOvertimeRatePerMinute(request.overtimeRatePerMinute());
        policy.setMaxActiveReservationsPerCourier(request.maxActiveReservationsPerCourier());
        policy.setUpdatedAt(LocalDateTime.now(clock));
        return effective(company.getId(), policyRepository.save(policy));
    }

    /** Removes the company's own values, so the platform defaults apply again. */
    @Transactional
    public EffectivePolicy resetPolicy(Long companyId) {
        Company company = findCompany(companyId);
        policyRepository.findByCompanyId(company.getId()).ifPresent(policyRepository::delete);
        return effective(company.getId(), null);
    }

    private Company findCompany(Long companyId) {
        return companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company " + companyId + " not found"));
    }

    private EffectivePolicy effective(Long companyId, CompanyPolicy own) {
        if (own == null) {
            return new EffectivePolicy(companyId, defaults.getMaxReservationDuration(), defaults.getDepositAmount(),
                    defaults.getOvertimeRatePerMinute(), defaults.getMaxActiveReservationsPerCourier(),
                    defaults.getMinBatteryLevel(), false, null, null, null, null, null);
        }
        boolean customized = own.getMaxUsageDurationMinutes() != null || own.getDepositAmount() != null
                || own.getOvertimeRatePerMinute() != null || own.getMaxActiveReservationsPerCourier() != null;
        return new EffectivePolicy(companyId,
                own.getMaxUsageDurationMinutes() != null
                        ? Duration.ofMinutes(own.getMaxUsageDurationMinutes()) : defaults.getMaxReservationDuration(),
                own.getDepositAmount() != null ? own.getDepositAmount() : defaults.getDepositAmount(),
                own.getOvertimeRatePerMinute() != null
                        ? own.getOvertimeRatePerMinute() : defaults.getOvertimeRatePerMinute(),
                own.getMaxActiveReservationsPerCourier() != null
                        ? own.getMaxActiveReservationsPerCourier() : defaults.getMaxActiveReservationsPerCourier(),
                defaults.getMinBatteryLevel(), customized, own.getUpdatedAt(), own.getMaxUsageDurationMinutes(),
                own.getDepositAmount(), own.getOvertimeRatePerMinute(), own.getMaxActiveReservationsPerCourier());
    }
}

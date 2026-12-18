package pt.ua.tqs.ecodelivery.policy;

import java.util.stream.Collectors;
import java.util.TreeMap;
import java.util.Set;
import java.util.Map;
import java.util.List;
import java.util.HashSet;
import java.time.LocalTime;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.model.VehicleEligibility;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.dto.UsageRestrictions;
import org.springframework.beans.factory.annotation.Autowired;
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

    private CourierRepository courierRepository;

    @Autowired
    void setCourierRepository(CourierRepository courierRepository) {
        this.courierRepository = courierRepository;
    }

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

    /** US13: the schedule and eligibility rules of the company. */
    @Transactional(readOnly = true)
    public UsageRestrictions getRestrictions(Long companyId) {
        Company company = findCompany(companyId);
        return restrictions(policyRepository.findByCompanyId(company.getId()).orElse(null));
    }

    /** US13: replaces the schedule and eligibility rules of the company. */
    @Transactional
    public UsageRestrictions updateRestrictions(Long companyId, UsageRestrictions request) {
        Company company = findCompany(companyId);
        if ((request.windowStart() == null) != (request.windowEnd() == null)) {
            throw new IllegalArgumentException("Set both ends of the schedule window, or neither");
        }
        Set<VehicleEligibility> rules = new HashSet<>();
        if (request.eligibleByType() != null) {
            request.eligibleByType().forEach((type, couriers) -> {
                if (type == null || type.isBlank() || couriers == null || couriers.isEmpty()) {
                    throw new IllegalArgumentException("Each vehicle type needs at least one eligible courier");
                }
                couriers.forEach(courierId -> {
                    checkBelongsTo(courierId, company.getId());
                    rules.add(new VehicleEligibility(type.trim(), courierId));
                });
            });
        }
        CompanyPolicy policy = policyRepository.findByCompanyId(company.getId())
                .orElseGet(() -> new CompanyPolicy(company));
        policy.setUsageWindow(request.windowStart(), request.windowEnd());
        policy.getVehicleEligibility().clear();
        policy.getVehicleEligibility().addAll(rules);
        policy.setUpdatedAt(LocalDateTime.now(clock));
        return restrictions(policyRepository.save(policy));
    }

    /** US13: rejects a use outside the company's schedule or by a courier not eligible for the vehicle type. */
    @Transactional(readOnly = true)
    public void checkUsageAllowed(Courier courier, Bike bike, LocalDateTime when) {
        CompanyPolicy policy = policyOf(courier);
        if (policy == null) {
            return;
        }
        if (!isWithinWindow(policy.getUsageWindowStart(), policy.getUsageWindowEnd(), when.toLocalTime())) {
            throw new BusinessRuleException("Vehicles may only be used between " + policy.getUsageWindowStart()
                    + " and " + policy.getUsageWindowEnd());
        }
        if (!isEligible(policy, courier.getId(), bike.getModel())) {
            throw new BusinessRuleException("Courier " + courier.getId()
                    + " is not eligible to use vehicles of type " + bike.getModel());
        }
    }

    /** US08: the bikes whose type the courier is eligible to use. */
    @Transactional(readOnly = true)
    public List<Bike> eligibleBikes(Long courierId, List<Bike> bikes) {
        Courier courier = courierRepository.findById(courierId)
                .orElseThrow(() -> new ResourceNotFoundException("Courier " + courierId + " not found"));
        CompanyPolicy policy = policyOf(courier);
        return policy == null ? bikes
                : bikes.stream().filter(bike -> isEligible(policy, courierId, bike.getModel())).toList();
    }

    private CompanyPolicy policyOf(Courier courier) {
        if (courier == null || courier.getCompany() == null) {
            return null;
        }
        return policyRepository.findByCompanyId(courier.getCompany().getId()).orElse(null);
    }

    private void checkBelongsTo(Long courierId, Long companyId) {
        boolean belongs = courierRepository.findById(courierId)
                .map(c -> c.getCompany() != null && companyId.equals(c.getCompany().getId()))
                .orElse(false);
        if (!belongs) {
            throw new BusinessRuleException("Courier " + courierId + " does not belong to company " + companyId);
        }
    }

    private static boolean isEligible(CompanyPolicy policy, Long courierId, String vehicleType) {
        List<VehicleEligibility> forType = policy.getVehicleEligibility().stream()
                .filter(rule -> rule.vehicleType().equalsIgnoreCase(vehicleType))
                .toList();
        return forType.isEmpty() || forType.stream().anyMatch(rule -> rule.courierId().equals(courierId));
    }

    static boolean isWithinWindow(LocalTime start, LocalTime end, LocalTime now) {
        if (start == null || end == null) {
            return true;
        }
        return start.isAfter(end)
                ? !now.isBefore(start) || !now.isAfter(end)
                : !now.isBefore(start) && !now.isAfter(end);
    }

    private static UsageRestrictions restrictions(CompanyPolicy policy) {
        if (policy == null) {
            return new UsageRestrictions(null, null, Map.of());
        }
        Map<String, Set<Long>> byType = policy.getVehicleEligibility().stream().collect(Collectors.groupingBy(
                VehicleEligibility::vehicleType, TreeMap::new,
                Collectors.mapping(VehicleEligibility::courierId, Collectors.toSet())));
        return new UsageRestrictions(policy.getUsageWindowStart(), policy.getUsageWindowEnd(), byType);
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

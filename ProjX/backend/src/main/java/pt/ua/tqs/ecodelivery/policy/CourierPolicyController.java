package pt.ua.tqs.ecodelivery.policy;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.dto.CourierPolicyResponse;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.security.AuthenticatedUser;

/**
 * The policy in force for one courier, read-only. Couriers cannot read their company's policy
 * resource, so this gives them only the values they need before a reservation or session.
 */
@RestController
public class CourierPolicyController {

    private final CourierRepository courierRepository;
    private final CompanyPolicyService companyPolicies;
    private final PolicyService platformPolicy;

    public CourierPolicyController(CourierRepository courierRepository, CompanyPolicyService companyPolicies,
                                   PolicyService platformPolicy) {
        this.courierRepository = courierRepository;
        this.companyPolicies = companyPolicies;
        this.platformPolicy = platformPolicy;
    }

    /** GET /api/couriers/{courierId}/policy - deposit, battery, usage limit and hold for this courier */
    @GetMapping("/api/couriers/{courierId}/policy")
    public CourierPolicyResponse getPolicy(@PathVariable Long courierId) {
        Courier courier = courierRepository.findById(courierId)
                .orElseThrow(() -> new ResourceNotFoundException("Courier " + courierId + " not found"));
        AuthenticatedUser.requireCourier(courier);
        EffectivePolicy policy = companyPolicies.forCourier(courier);
        return new CourierPolicyResponse(courier.getId(), policy.companyId(), policy.minBatteryLevel(),
                policy.depositAmount(), policy.isDepositRequired(), policy.maxUsageDuration().toMinutes(),
                policy.overtimeRatePerMinute(), platformPolicy.getHoldDuration().toMinutes(),
                platformPolicy.getStartWindowTolerance().toMinutes(),
                platformPolicy.isCourierReturnPositionRequired());
    }
}

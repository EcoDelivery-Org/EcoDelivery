package pt.ua.tqs.ecodelivery.policy;

import pt.ua.tqs.ecodelivery.dto.UsageRestrictions;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.dto.CompanyPolicyRequest;
import pt.ua.tqs.ecodelivery.dto.CompanyPolicyResponse;
import pt.ua.tqs.ecodelivery.security.AuthenticatedUser;

/** REST boundary for the usage policies of the institutional clients (US13). */
@RestController
@RequestMapping("/api/companies/{companyId}/policy")
public class CompanyPolicyController {

    private final CompanyPolicyService service;

    public CompanyPolicyController(CompanyPolicyService service) {
        this.service = service;
    }

    /** GET /api/companies/{companyId}/policy - the policy in force for the company's couriers */
    @GetMapping
    public CompanyPolicyResponse getPolicy(@PathVariable Long companyId) {
        AuthenticatedUser.requireCompanyId(companyId);
        return toResponse(service.getPolicy(companyId));
    }

    /** PUT /api/companies/{companyId}/policy - the company sets its own values (empty = default) */
    @PutMapping
    public CompanyPolicyResponse updatePolicy(@PathVariable Long companyId,
                                              @Valid @RequestBody CompanyPolicyRequest request) {
        AuthenticatedUser.requireCompanyId(companyId);
        return toResponse(service.updatePolicy(companyId, request));
    }

    /** DELETE /api/companies/{companyId}/policy - back to the platform defaults */
    @DeleteMapping
    public CompanyPolicyResponse resetPolicy(@PathVariable Long companyId) {
        AuthenticatedUser.requireCompanyId(companyId);
        return toResponse(service.resetPolicy(companyId));
    }

    /** GET /api/companies/{companyId}/policy/restrictions - schedule and vehicle eligibility (US13) */
    @GetMapping("/restrictions")
    public UsageRestrictions getRestrictions(@PathVariable Long companyId) {
        AuthenticatedUser.requireCompanyId(companyId);
        return service.getRestrictions(companyId);
    }

    /** PUT /api/companies/{companyId}/policy/restrictions - replaces schedule and eligibility (US13) */
    @PutMapping("/restrictions")
    public UsageRestrictions updateRestrictions(@PathVariable Long companyId,
                                                @RequestBody UsageRestrictions request) {
        AuthenticatedUser.requireCompanyId(companyId);
        return service.updateRestrictions(companyId, request);
    }

    private static CompanyPolicyResponse toResponse(EffectivePolicy p) {
        return new CompanyPolicyResponse(p.companyId(), p.maxUsageDuration().toMinutes(), p.depositAmount(),
                p.isDepositRequired(), p.overtimeRatePerMinute(), p.maxActiveReservationsPerCourier(),
            p.minBatteryLevel(), p.customized(), p.updatedAt(), p.configuredMaxUsageDurationMinutes(),
            p.configuredDepositAmount(), p.configuredOvertimeRatePerMinute(),
            p.configuredMaxActiveReservationsPerCourier());
    }
}

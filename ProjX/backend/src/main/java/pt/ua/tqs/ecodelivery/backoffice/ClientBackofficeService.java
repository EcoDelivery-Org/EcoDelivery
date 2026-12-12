package pt.ua.tqs.ecodelivery.backoffice;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.dto.CompanyCourierResponse;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.payment.BillingService;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;

/** What the institutional client backoffice reads besides the dashboard and the policy (ECO-50). */
@Service
public class ClientBackofficeService {

    private final CompanyRepository companies;
    private final CourierRepository couriers;
    private final BikeRepository bikes;
    private final BillingService billing;

    public ClientBackofficeService(CompanyRepository companies, CourierRepository couriers,
                                   BikeRepository bikes, BillingService billing) {
        this.companies = companies;
        this.couriers = couriers;
        this.bikes = bikes;
        this.billing = billing;
    }

    /** DEC-44: the company's couriers, sorted by name, each with what they owe. */
    @Transactional(readOnly = true)
    public List<CompanyCourierResponse> couriers(Long companyId) {
        Company company = findCompany(companyId);
        return couriers.findByCompanyId(company.getId()).stream()
                .map(c -> new CompanyCourierResponse(c.getId(), c.getName(), c.getEmail(), c.getPhone(),
                        billing.getOwedAmount(c.getId())))
                .sorted(Comparator.comparing(CompanyCourierResponse::name,
                        Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();
    }

    /** DEC-47: the models of the bikes in service, to choose in the eligibility rules (US13). */
    @Transactional(readOnly = true)
    public List<String> vehicleTypes(Long companyId) {
        findCompany(companyId);
        return bikes.findAll().stream()
                .filter(b -> b.getStatus() != BikeStatus.RETIRED)
                .map(Bike::getModel)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(model -> !model.isEmpty())
                .distinct()
                .sorted()
                .toList();
    }

    private Company findCompany(Long companyId) {
        return companies.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company " + companyId + " not found"));
    }
}

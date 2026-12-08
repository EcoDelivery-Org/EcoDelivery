package pt.ua.tqs.ecodelivery.backoffice;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.dto.CompanyCourierResponse;
import pt.ua.tqs.ecodelivery.security.AuthenticatedUser;

/** REST boundary of the institutional client backoffice: its couriers and vehicle types (ECO-50). */
@RestController
@RequestMapping("/api/companies/{companyId}")
public class ClientBackofficeController {

    private final ClientBackofficeService service;

    public ClientBackofficeController(ClientBackofficeService service) {
        this.service = service;
    }

    /** GET /api/companies/{companyId}/couriers - read-only, with each courier's owed amount (DEC-44, DEC-45) */
    @GetMapping("/couriers")
    public List<CompanyCourierResponse> couriers(@PathVariable Long companyId) {
        AuthenticatedUser.requireCompanyId(companyId);
        return service.couriers(companyId);
    }

    /** GET /api/companies/{companyId}/vehicle-types - bike models for the eligibility rules (DEC-47) */
    @GetMapping("/vehicle-types")
    public List<String> vehicleTypes(@PathVariable Long companyId) {
        AuthenticatedUser.requireCompanyId(companyId);
        return service.vehicleTypes(companyId);
    }
}

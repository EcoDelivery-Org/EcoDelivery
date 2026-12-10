package pt.ua.tqs.ecodelivery.security;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.model.UserRole;
import pt.ua.tqs.ecodelivery.repository.UserAccountRepository;

/**
 * US03: the technicians an operator can assign a work order to. A technician works under the email
 * of their account (see {@link AuthenticatedUser#technicianOrRequested}), so that is the name given.
 */
@RestController
public class TechnicianDirectoryController {

    /** A technician account as the operator sees it. */
    public record TechnicianResponse(Long id, String email) {
    }

    private final UserAccountRepository userRepository;

    public TechnicianDirectoryController(UserAccountRepository userRepository) {
        this.userRepository = userRepository;
    }

    /** GET /api/operator/technicians - active technician accounts, by email */
    @GetMapping("/api/operator/technicians")
    public List<TechnicianResponse> listTechnicians() {
        return userRepository.findByRoleAndEnabledTrueOrderByEmailAsc(UserRole.TECHNICIAN).stream()
                .map(account -> new TechnicianResponse(account.getId(), account.getEmail()))
                .toList();
    }
}

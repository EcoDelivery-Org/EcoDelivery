package pt.ua.tqs.ecodelivery.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the web app whether accounts and login are enabled (US14). When they are not, the login
 * endpoint does not exist and the web app offers a demo mode where the user picks a role.
 */
@RestController
public class AuthModeController {

    /** Whether {@code POST /api/auth/login} is available. */
    public record AuthModeResponse(boolean securityEnabled) {
    }

    private final boolean securityEnabled;

    public AuthModeController(@Value("${ecodelivery.security.enabled:false}") boolean securityEnabled) {
        this.securityEnabled = securityEnabled;
    }

    /** GET /api/auth/mode - public */
    @GetMapping("/api/auth/mode")
    public AuthModeResponse mode() {
        return new AuthModeResponse(securityEnabled);
    }
}

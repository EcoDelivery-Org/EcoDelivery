package pt.ua.tqs.ecodelivery.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.AuthStatusResponse;

/** Public: tells the web client whether it must sign in before calling the API (US14). */
@RestController
@RequestMapping("/api/auth")
public class AuthStatusController {

    private final boolean securityEnabled;

    public AuthStatusController(@Value("${ecodelivery.security.enabled:false}") boolean securityEnabled) {
        this.securityEnabled = securityEnabled;
    }

    @GetMapping("/status")
    public AuthStatusResponse status() {
        return new AuthStatusResponse(securityEnabled);
    }
}

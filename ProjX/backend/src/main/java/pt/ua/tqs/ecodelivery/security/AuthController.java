package pt.ua.tqs.ecodelivery.security;

import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.LoginRequest;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.LoginResponse;

@RestController
@RequestMapping("/api/auth")
@ConditionalOnProperty(name = "ecodelivery.security.enabled", havingValue = "true")
public class AuthController {

    private final UserAccountService userAccountService;

    public AuthController(UserAccountService userAccountService) {
        this.userAccountService = userAccountService;
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return userAccountService.login(request);
    }
}
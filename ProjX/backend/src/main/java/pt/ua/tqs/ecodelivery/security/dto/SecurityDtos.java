package pt.ua.tqs.ecodelivery.security.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import pt.ua.tqs.ecodelivery.model.UserRole;

public final class SecurityDtos {

    private SecurityDtos() {
    }

    public record AuthStatusResponse(boolean securityEnabled) {
    }

    public record LoginRequest(@Email @NotBlank String email, @NotBlank String password) {
    }

    public record LoginResponse(String accessToken, String tokenType, Instant expiresAt, Long userId,
                                String email, UserRole role, Long courierId, Long companyId) {
    }

    public record CreateUserAccountRequest(
            @Email @NotBlank String email,
            @NotBlank String password,
            @NotNull UserRole role,
            Long courierId,
            Long companyId) {
    }

    public record UpdateUserAccountRequest(Boolean enabled, String password) {
    }

    public record UserAccountResponse(Long id, String email, UserRole role, boolean enabled,
                                      Long courierId, Long companyId) {
    }
}
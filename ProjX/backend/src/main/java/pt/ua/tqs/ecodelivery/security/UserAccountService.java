package pt.ua.tqs.ecodelivery.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.UserAccount;
import pt.ua.tqs.ecodelivery.model.UserRole;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.UserAccountRepository;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.CreateUserAccountRequest;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.LoginRequest;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.LoginResponse;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.UpdateUserAccountRequest;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.UserAccountResponse;

@Service
@ConditionalOnProperty(name = "ecodelivery.security.enabled", havingValue = "true")
public class UserAccountService {

    private final UserAccountRepository userRepository;
    private final CourierRepository courierRepository;
    private final CompanyRepository companyRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final Clock clock;
    private final Duration accessTokenTtl;

    public UserAccountService(UserAccountRepository userRepository, CourierRepository courierRepository,
                              CompanyRepository companyRepository, PasswordEncoder passwordEncoder,
                              JwtEncoder jwtEncoder, Clock clock,
                              @Value("${ecodelivery.security.access-token-ttl:PT30M}") Duration accessTokenTtl) {
        this.userRepository = userRepository;
        this.courierRepository = courierRepository;
        this.companyRepository = companyRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.clock = clock;
        this.accessTokenTtl = accessTokenTtl;
    }

    @Transactional(readOnly = true)
    public List<UserAccountResponse> listAccounts() {
        return userRepository.findAll().stream().map(UserAccountService::toResponse).toList();
    }

    @Transactional
    public UserAccountResponse createAccount(CreateUserAccountRequest request) {
        String email = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists");
        }
        UserAccount account = new UserAccount(email, passwordEncoder.encode(request.password()), request.role());
        applyAssociation(account, request.role(), request.courierId(), request.companyId());
        return toResponse(userRepository.save(account));
    }

    @Transactional
    public UserAccountResponse updateAccount(Long id, UpdateUserAccountRequest request) {
        UserAccount account = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found"));
        if (request.enabled() == null && (request.password() == null || request.password().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide enabled or password to update");
        }
        if (Boolean.FALSE.equals(request.enabled()) && account.isEnabled() && account.getRole() == UserRole.ADMIN
                && userRepository.countByRoleAndEnabledTrue(UserRole.ADMIN) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot disable the last active admin");
        }
        if (request.enabled() != null) {
            account.setEnabled(request.enabled());
        }
        if (request.password() != null && !request.password().isBlank()) {
            account.setPasswordHash(passwordEncoder.encode(request.password()));
        }
        return toResponse(userRepository.save(account));
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        UserAccount account = userRepository.findByEmailIgnoreCase(request.email().trim())
                .filter(UserAccount::isEnabled)
                .filter(candidate -> passwordEncoder.matches(request.password(), candidate.getPasswordHash()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));
        Instant issuedAt = clock.instant();
        Instant expiresAt = issuedAt.plus(accessTokenTtl);
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
            .issuer("ecodelivery")
            .subject(account.getEmail())
            .issuedAt(issuedAt)
            .expiresAt(expiresAt)
            .claim("userId", account.getId())
            .claim("roles", List.of("ROLE_" + account.getRole().name()));
        if (account.getCourier() != null) {
            claims.claim("courierId", account.getCourier().getId());
        }
        if (account.getCompany() != null) {
            claims.claim("companyId", account.getCompany().getId());
        }
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(),
            claims.build())).getTokenValue();
        return new LoginResponse(token, "Bearer", expiresAt, account.getId(), account.getEmail(), account.getRole(),
                account.getCourier() == null ? null : account.getCourier().getId(),
                account.getCompany() == null ? null : account.getCompany().getId());
    }

    private void applyAssociation(UserAccount account, UserRole role, Long courierId, Long companyId) {
        if (role == UserRole.COURIER) {
            if (courierId == null || companyId != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "COURIER requires courierId only");
            }
            Courier courier = courierRepository.findById(courierId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Courier not found"));
            account.setCourier(courier);
        } else if (role == UserRole.COMPANY_MANAGER) {
            if (companyId == null || courierId != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "COMPANY_MANAGER requires companyId only");
            }
            Company company = companyRepository.findById(companyId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Company not found"));
            account.setCompany(company);
        } else if (courierId != null || companyId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This role cannot be linked to a courier or company");
        }
    }

    private static UserAccountResponse toResponse(UserAccount account) {
        return new UserAccountResponse(account.getId(), account.getEmail(), account.getRole(), account.isEnabled(),
                account.getCourier() == null ? null : account.getCourier().getId(),
                account.getCompany() == null ? null : account.getCompany().getId());
    }
}
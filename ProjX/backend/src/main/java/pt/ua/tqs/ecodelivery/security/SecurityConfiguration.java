package pt.ua.tqs.ecodelivery.security;

import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jose.proc.SecurityContext;
import pt.ua.tqs.ecodelivery.model.UserAccount;
import pt.ua.tqs.ecodelivery.repository.UserAccountRepository;

/** Security filters are intentionally permissive until US14 is explicitly enabled. */
@Configuration
public class SecurityConfiguration {

    @Bean
    @SuppressWarnings("java:S4502") // CSRF is inapplicable to this stateless API: it uses no cookie/session authentication.
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            @Value("${ecodelivery.security.enabled:false}") boolean enabled) throws Exception {
        // Keep CSRF enabled for browser endpoints. API requests use stateless bearer authentication
        // when enabled; no authentication credentials are sent automatically by browsers.
        http.csrf(csrf -> csrf.ignoringRequestMatchers("/api/**"))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        if (!enabled) {
            http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll());
        } else {
            http.authorizeHttpRequests(requests -> requests
                    .requestMatchers("/api/auth/login", "/api/auth/mode", "/api/auth/status", "/v3/api-docs/**",
                            "/swagger-ui/**", "/swagger-ui.html", "/actuator/health", "/actuator/prometheus",
                            "/", "/index.html", "/app.js",
                            "/style.css", "/logo.png", "/favicon.ico", "/assets/**")
                        .permitAll()
                    .requestMatchers("/actuator/**").denyAll()
                    // the producer authenticates with its own key, checked by TelemetryController
                    .requestMatchers(HttpMethod.POST, "/api/telemetry").permitAll()
                    .requestMatchers("/api/admin/users/**").hasRole("ADMIN")
                    .requestMatchers("/api/operator/**", "/api/inventory/logs/**")
                        .hasAnyRole("ADMIN", "OPERATOR")
                    // US03: the operator creates and assigns; US04: the technician executes
                    .requestMatchers(HttpMethod.GET, "/api/maintenance/tickets/sla-breaches")
                        .hasAnyRole("ADMIN", "OPERATOR")
                    .requestMatchers(HttpMethod.GET, "/api/maintenance/tickets/**")
                        .hasAnyRole("ADMIN", "OPERATOR", "TECHNICIAN")
                    .requestMatchers(HttpMethod.PATCH, "/api/maintenance/tickets/*/start")
                        .hasAnyRole("ADMIN", "TECHNICIAN")
                    .requestMatchers(HttpMethod.POST, "/api/maintenance/tickets/*/complete")
                        .hasAnyRole("ADMIN", "TECHNICIAN")
                    .requestMatchers("/api/maintenance/tickets/**")
                        .hasAnyRole("ADMIN", "OPERATOR")
                    .requestMatchers("/api/companies/*/policy/**", "/api/companies/*/dashboard")
                        .hasAnyRole("ADMIN", "COMPANY_MANAGER")
                    // ECO-50: the backoffice reads the company's couriers and vehicle types
                    .requestMatchers(HttpMethod.GET, "/api/companies/*/couriers", "/api/companies/*/vehicle-types")
                        .hasAnyRole("ADMIN", "COMPANY_MANAGER")
                    .requestMatchers("/api/companies/**").hasRole("ADMIN")
                    .requestMatchers(HttpMethod.GET, "/api/couriers/*/history/**")
                        .hasAnyRole("ADMIN", "COURIER", "COMPANY_MANAGER")
                    // the rules a courier sees before reserving (US15 deposit, US13 limits)
                    .requestMatchers(HttpMethod.GET, "/api/couriers/*/policy")
                        .hasAnyRole("ADMIN", "COURIER", "COMPANY_MANAGER")
                    .requestMatchers(HttpMethod.GET, "/api/couriers")
                        .hasAnyRole("ADMIN", "COMPANY_MANAGER")
                    .requestMatchers(HttpMethod.GET, "/api/couriers/*")
                        .hasAnyRole("ADMIN", "COURIER", "COMPANY_MANAGER")
                    .requestMatchers("/api/couriers/**").hasRole("ADMIN")
                    .requestMatchers(HttpMethod.POST, "/api/reservations/expire")
                        .hasAnyRole("ADMIN", "OPERATOR")
                    .requestMatchers("/api/reservations/**", "/api/payments/**")
                        .hasAnyRole("ADMIN", "COURIER")
                    .requestMatchers(HttpMethod.POST, "/api/hubs/*/docked")
                        .hasAnyRole("ADMIN", "OPERATOR", "COURIER")
                    .requestMatchers(HttpMethod.GET, "/api/bikes/**", "/api/hubs/**")
                        .hasAnyRole("ADMIN", "OPERATOR", "COURIER", "TECHNICIAN")
                    .requestMatchers("/api/bikes/**", "/api/hubs/**")
                        .hasAnyRole("ADMIN", "OPERATOR")
                    .requestMatchers("/api/**").denyAll()
                    .anyRequest().permitAll())
                    .oauth2ResourceServer(resourceServer -> resourceServer.jwt(jwt ->
                            jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));
        }
        return http.build();
    }

    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> jwt.getClaimAsStringList("roles").stream()
            .map(role -> (GrantedAuthority) new SimpleGrantedAuthority(role)).toList());
        return converter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    @ConditionalOnProperty(name = "ecodelivery.security.enabled", havingValue = "true")
    SecretKey jwtSigningKey(@Value("${ecodelivery.security.jwt-secret:}") String secret) {
        byte[] key = secret.getBytes(StandardCharsets.UTF_8);
        if (key.length < 32) {
            throw new IllegalStateException("ECODELIVERY_JWT_SECRET must contain at least 32 bytes when security is enabled");
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    @ConditionalOnProperty(name = "ecodelivery.security.enabled", havingValue = "true")
        JwtDecoder jwtDecoder(SecretKey jwtSigningKey, UserAccountRepository userRepository) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSigningKey)
            .macAlgorithm(MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> accountValidator = jwt -> userRepository.findByEmailIgnoreCase(jwt.getSubject())
            .filter(UserAccount::isEnabled)
            .filter(account -> {
                List<String> roles = jwt.getClaimAsStringList("roles");
                return roles != null && roles.contains("ROLE_" + account.getRole().name());
            })
            .map(account -> OAuth2TokenValidatorResult.success())
            .orElseGet(() -> OAuth2TokenValidatorResult.failure(
                new OAuth2Error("invalid_token", "Account is disabled or its role changed", null)));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer("ecodelivery"), accountValidator));
        return decoder;
    }

    @Bean
    @ConditionalOnProperty(name = "ecodelivery.security.enabled", havingValue = "true")
    JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<SecurityContext>(jwtSigningKey));
    }
}

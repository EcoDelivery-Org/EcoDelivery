package pt.ua.tqs.ecodelivery.security;

import java.util.Objects;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.UserRole;

public final class AuthenticatedUser {

    private AuthenticatedUser() {
    }

    public static boolean securityEnabled() {
        return jwt() != null;
    }

    public static boolean hasRole(UserRole role) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_" + role.name()));
    }

    public static Long courierIdOrRequested(Long requestedId) {
        if (!hasRole(UserRole.COURIER)) {
            return requestedId;
        }
        Long ownId = claimId("courierId");
        if (requestedId != null && !Objects.equals(requestedId, ownId)) {
            throw new AccessDeniedException("A courier can only access their own records");
        }
        return ownId;
    }

    public static void requireCourierId(Long courierId) {
        if (hasRole(UserRole.COURIER) && !Objects.equals(courierId, claimId("courierId"))) {
            throw new AccessDeniedException("A courier can only access their own records");
        }
    }

    public static void requireCompanyId(Long companyId) {
        if (hasRole(UserRole.COMPANY_MANAGER) && !Objects.equals(companyId, claimId("companyId"))) {
            throw new AccessDeniedException("A company manager can only access their own company");
        }
    }

    public static Long companyIdOrRequested(Long requestedId) {
        if (!hasRole(UserRole.COMPANY_MANAGER)) {
            return requestedId;
        }
        if (requestedId != null) {
            requireCompanyId(requestedId);
        }
        return claimId("companyId");
    }

    /** A technician acts only under their own name, which is the email of their account. */
    public static String technicianOrRequested(String requested) {
        if (!hasRole(UserRole.TECHNICIAN)) {
            return requested;
        }
        Jwt jwt = jwt();
        String own = jwt == null ? null : jwt.getSubject();
        if (requested != null && !requested.isBlank() && !requested.trim().equalsIgnoreCase(own)) {
            throw new AccessDeniedException("A technician can only act on their own work orders");
        }
        return own;
    }

    public static void requireCourier(Courier courier) {
        if (hasRole(UserRole.COURIER)) {
            requireCourierId(courier.getId());
        } else if (hasRole(UserRole.COMPANY_MANAGER)
                && (courier.getCompany() == null
                || !Objects.equals(courier.getCompany().getId(), claimId("companyId")))) {
            throw new AccessDeniedException("A company manager can only access their own couriers");
        }
    }

    public static void requireReservation(Reservation reservation) {
        if (hasRole(UserRole.COURIER)) {
            requireCourierId(reservation.getCourier() == null ? null : reservation.getCourier().getId());
        } else if (hasRole(UserRole.COMPANY_MANAGER)) {
            requireCourier(reservation.getCourier());
        }
    }

    public static void requirePayment(Payment payment) {
        if (hasRole(UserRole.COURIER)) {
            requireCourierId(payment.getCourier() == null ? null : payment.getCourier().getId());
        }
    }

    private static Long claimId(String name) {
        Jwt jwt = jwt();
        if (jwt == null) {
            return null;
        }
        Object value = jwt.getClaim(name);
        return value instanceof Number number ? number.longValue() : null;
    }

    private static Jwt jwt() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof Jwt jwt ? jwt : null;
    }
}
package pt.ua.tqs.ecodelivery.reservation;

import pt.ua.tqs.ecodelivery.model.UserRole;
import pt.ua.tqs.ecodelivery.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.dto.DockingRequest;
import pt.ua.tqs.ecodelivery.dto.ReservationResponse;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import org.springframework.beans.factory.annotation.Autowired;

/** REST boundary called by a hub's dock when a bike is docked there (US 11). */
@RestController
@RequestMapping("/api/hubs")
public class DockingController {

    private final SessionService sessionService;
    private final PolicyService policyService;

    /** Kept for backwards compatibility: a courier's position is never required. */
    public DockingController(SessionService sessionService) {
        this(sessionService, null);
    }

    @Autowired
    public DockingController(SessionService sessionService, PolicyService policyService) {
        this.sessionService = sessionService;
        this.policyService = policyService;
    }

    /** POST /api/hubs/{hubId}/docked: ends the docked bike's session (US 11, DEC-10, PROP-12) */
    @PostMapping("/{hubId}/docked")
    public ReservationResponse docked(@PathVariable Long hubId, @Valid @RequestBody DockingRequest request) {
        // US11: a courier may end only their own session
        if (AuthenticatedUser.hasRole(UserRole.COURIER)) {
            AuthenticatedUser.requireReservation(sessionService.findSessionInUse(request.bikeId()));
        }
        if ((request.latitude() == null) != (request.longitude() == null)) {
            throw new IllegalArgumentException("Send both latitude and longitude, or neither");
        }
        // US11: when the policy asks for it, a courier's return is checked against the hub's geofence
        if (request.latitude() == null && AuthenticatedUser.hasRole(UserRole.COURIER)
                && policyService != null && policyService.isCourierReturnPositionRequired()) {
            throw new BusinessRuleException("The bike's position is required to return it");
        }
        return ReservationResponse.from(request.latitude() == null
                ? sessionService.returnBike(hubId, request.bikeId(), request.batteryLevel())
                : sessionService.returnBike(hubId, request.bikeId(), request.batteryLevel(),
                        request.latitude(), request.longitude()));
    }
}

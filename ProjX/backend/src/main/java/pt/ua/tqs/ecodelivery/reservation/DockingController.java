package pt.ua.tqs.ecodelivery.reservation;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.dto.DockingRequest;
import pt.ua.tqs.ecodelivery.dto.ReservationResponse;

/** REST boundary called by a hub's dock when a bike is docked there (US 11). */
@RestController
@RequestMapping("/api/hubs")
public class DockingController {

    private final SessionService sessionService;

    public DockingController(SessionService sessionService) {
        this.sessionService = sessionService;
    }

    /** POST /api/hubs/{hubId}/docked: ends the docked bike's session (US 11, DEC-10, PROP-12) */
    @PostMapping("/{hubId}/docked")
    public ReservationResponse docked(@PathVariable Long hubId, @Valid @RequestBody DockingRequest request) {
        return ReservationResponse.from(sessionService.returnBike(hubId, request.bikeId(), request.batteryLevel()));
    }
}

package pt.ua.tqs.ecodelivery.reservation;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import pt.ua.tqs.ecodelivery.dto.DockingRequest;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.policy.PolicyService;

/** US11: with the policy on, a courier ending their own session must send the bike's position. */
@ExtendWith(MockitoExtension.class)
@DisplayName("DockingController — courier position required by policy (US 11)")
class DockingControllerCourierPositionTest {

    private static final long COURIER_ID = 10L;
    private static final long BIKE_ID = 100L;
    private static final long HUB_ID = 2L;

    @Mock
    private SessionService sessionService;

    private PolicyService policy;
    private DockingController controller;
    private Reservation session;

    @BeforeEach
    void setUp() {
        policy = StartFixtures.policy(StartFixtures.DEPOSIT);
        controller = new DockingController(sessionService, policy);
        session = new Reservation();
        session.setCourier(StartFixtures.withId(new Courier(), COURIER_ID));
        session.setStatus(ReservationStatus.IN_USE);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void signedInAs(String role) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "HS256").subject("user@example.test")
                .claim("courierId", COURIER_ID).issuedAt(Instant.now()).build();
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(role))));
    }

    @Test
    @DisplayName("Policy on: a courier's return without a position is refused and the session is not ended")
    void courierWithoutPosition_isRefused() {
        policy.setCourierReturnPositionRequired(true);
        signedInAs("ROLE_COURIER");
        when(sessionService.findSessionInUse(BIKE_ID)).thenReturn(session);

        assertThrows(BusinessRuleException.class,
                () -> controller.docked(HUB_ID, new DockingRequest(BIKE_ID, 40)));

        verify(sessionService, never()).returnBike(anyLong(), anyLong(), anyInt());
        verify(sessionService, never()).returnBike(anyLong(), anyLong(), anyInt(), anyDouble(), anyDouble());
    }

    @Test
    @DisplayName("Policy on: a courier's return with a position is checked against the geofence")
    void courierWithPosition_goesThroughTheGeofence() {
        policy.setCourierReturnPositionRequired(true);
        signedInAs("ROLE_COURIER");
        when(sessionService.findSessionInUse(BIKE_ID)).thenReturn(session);
        Reservation completed = new Reservation();
        when(sessionService.returnBike(HUB_ID, BIKE_ID, 40, 40.64, -8.65)).thenReturn(completed);

        controller.docked(HUB_ID, new DockingRequest(BIKE_ID, 40, 40.64, -8.65));

        verify(sessionService).returnBike(HUB_ID, BIKE_ID, 40, 40.64, -8.65);
    }

    @Test
    @DisplayName("Policy on: an operator (or the hub's dock) may still return a bike without a position")
    void operatorWithoutPosition_isAccepted() {
        policy.setCourierReturnPositionRequired(true);
        signedInAs("ROLE_OPERATOR");
        Reservation completed = new Reservation();
        when(sessionService.returnBike(HUB_ID, BIKE_ID, 40)).thenReturn(completed);

        controller.docked(HUB_ID, new DockingRequest(BIKE_ID, 40));

        verify(sessionService).returnBike(HUB_ID, BIKE_ID, 40);
    }

    @Test
    @DisplayName("Policy off (default): a courier may return without a position")
    void policyOff_courierWithoutPosition_isAccepted() {
        signedInAs("ROLE_COURIER");
        when(sessionService.findSessionInUse(BIKE_ID)).thenReturn(session);
        Reservation completed = new Reservation();
        when(sessionService.returnBike(HUB_ID, BIKE_ID, 40)).thenReturn(completed);

        controller.docked(HUB_ID, new DockingRequest(BIKE_ID, 40));

        verify(sessionService).returnBike(HUB_ID, BIKE_ID, 40);
        assertSame(false, policy.isCourierReturnPositionRequired());
    }
}

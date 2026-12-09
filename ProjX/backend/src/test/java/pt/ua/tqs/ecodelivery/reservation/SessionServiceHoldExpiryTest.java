package pt.ua.tqs.ecodelivery.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static pt.ua.tqs.ecodelivery.reservation.StartFixtures.DEPOSIT;
import static pt.ua.tqs.ecodelivery.reservation.StartFixtures.NOW;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.payment.BillingService;
import pt.ua.tqs.ecodelivery.port.HubPort;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

/** US09: the moment a hold expires, shown to the courier as the time left to start the session. */
@ExtendWith(MockitoExtension.class)
@DisplayName("SessionService — hold expiry time (US09)")
class SessionServiceHoldExpiryTest {

    @Mock
    private ReservationRepository reservationRepository;
    @Mock
    private CourierRepository courierRepository;
    @Mock
    private BikeRepository bikeRepository;
    @Mock
    private BillingService billingService;
    @Mock
    private HubPort hubPort;

    private SessionService service() {
        return new SessionService(reservationRepository, courierRepository, bikeRepository,
                StartFixtures.policy(DEPOSIT), billingService, hubPort, StartFixtures.clockAt(NOW));
    }

    /** The fixtures' clock runs in UTC. */
    private static Instant utc(LocalDateTime time) {
        return time.toInstant(ZoneOffset.UTC);
    }

    private static Reservation reservation(ReservationStatus status, LocalDateTime start, LocalDateTime end) {
        Reservation r = new Reservation();
        r.setStatus(status);
        r.setPlannedStart(start);
        r.setPlannedEnd(end);
        return r;
    }

    @Test
    @DisplayName("US09: a hold expires at its planned end when that comes before the start window closes")
    void holdEndsBeforeStartWindow() {
        Reservation hold = reservation(ReservationStatus.RESERVED, NOW, NOW.plusMinutes(10));

        assertThat(service().holdExpiresAt(hold)).isEqualTo(utc(NOW.plusMinutes(10)));
    }

    @Test
    @DisplayName("US09/BR4: a scheduled reservation expires when the start window closes")
    void startWindowClosesBeforeHoldEnds() {
        Reservation scheduled = reservation(ReservationStatus.RESERVED, NOW, NOW.plus(Duration.ofHours(2)));

        assertThat(service().holdExpiresAt(scheduled)).isEqualTo(utc(NOW.plus(StartFixtures.START_WINDOW)));
    }

    @Test
    @DisplayName("US09: without a planned end, the start window decides")
    void noPlannedEnd() {
        Reservation hold = reservation(ReservationStatus.RESERVED, NOW, null);

        assertThat(service().holdExpiresAt(hold)).isEqualTo(utc(NOW.plus(StartFixtures.START_WINDOW)));
    }

    @ParameterizedTest
    @EnumSource(value = ReservationStatus.class, names = "RESERVED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("US09: only a reservation still on hold has an expiry time")
    void noExpiryOutsideHold(ReservationStatus status) {
        Reservation reservation = reservation(status, NOW, NOW.plusMinutes(10));

        assertThat(service().holdExpiresAt(reservation)).isNull();
    }
}

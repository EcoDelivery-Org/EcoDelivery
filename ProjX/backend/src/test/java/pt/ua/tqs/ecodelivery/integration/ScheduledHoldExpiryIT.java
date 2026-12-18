package pt.ua.tqs.ecodelivery.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;
import pt.ua.tqs.ecodelivery.reservation.SessionService;

/**
 * US09: the scheduled expiry runs outside any request, so this test is deliberately not
 * {@code @Transactional}: a surrounding test transaction would hide a missing one in the service.
 */
@SpringBootTest(properties = "ecodelivery.policy.hold-expiration-interval=3600000")
class ScheduledHoldExpiryIT {

    @Autowired private SessionService sessions;
    @Autowired private BikeRepository bikes;
    @Autowired private ReservationRepository reservations;

    private Bike bike;
    private Reservation hold;

    @AfterEach
    void cleanUp() {
        reservations.deleteById(hold.getId());
        bikes.deleteById(bike.getId());
    }

    @Test
    @DisplayName("US09: the scheduled job expires an old hold and makes the bike available again")
    void scheduledJobReleasesTheBike() {
        bike = bikes.save(new Bike("EB-EXPIRY", "Cargo", 40, 90, BikeStatus.RESERVED, true, null));
        hold = new Reservation();
        hold.setBike(bike);
        hold.setPlannedStart(LocalDateTime.now().minusHours(2));
        hold.setPlannedEnd(LocalDateTime.now().minusHours(1));
        hold.setStatus(ReservationStatus.RESERVED);
        hold = reservations.save(hold);

        sessions.scheduledExpireHolds();

        assertThat(reservations.findById(hold.getId()).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.EXPIRED);
        assertThat(bikes.findById(bike.getId()).orElseThrow().getStatus()).isEqualTo(BikeStatus.AVAILABLE);
    }
}

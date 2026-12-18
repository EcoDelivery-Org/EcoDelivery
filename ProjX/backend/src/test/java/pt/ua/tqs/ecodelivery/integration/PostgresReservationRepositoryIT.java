package pt.ua.tqs.ecodelivery.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

/**
 * The reservation and bike queries on a real PostgreSQL 16 (Testcontainers), not H2.
 *
 * <p>Same rules as the H2 slice {@code ReservationRepositoryTest}: BR3 (overlap, boundaries
 * included), DEC-4 (active reservations of a courier), US09 (expired holds) and the hub occupancy
 * used by BR5. Each test runs in a transaction that is rolled back. Skipped when Docker is not available.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresContainerConfiguration.class)
@TestPropertySource(properties = PostgresContainerConfiguration.DIALECT)
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("ReservationRepository on PostgreSQL (Testcontainers)")
class PostgresReservationRepositoryIT {

    private static final LocalDateTime DAY = LocalDateTime.of(2026, 11, 23, 0, 0);

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private BikeRepository bikeRepository;

    private Hub hub;
    private Courier courier;
    private Bike bike;

    @BeforeEach
    void setUp() {
        hub = new Hub("Aveiro Centro", "Aveiro", 40.64, -8.65, 10, 50);
        entityManager.persist(hub);

        Company company = new Company();
        company.setName("Rapid Parcels");
        entityManager.persist(company);

        courier = new Courier();
        courier.setName("Ana");
        courier.setEmail("ana@rapidparcels.pt");
        courier.setCompany(company);
        entityManager.persist(courier);

        bike = entityManager.persist(new Bike("ECO-0001", "Cargo", 60, 80, BikeStatus.AVAILABLE, true, hub));
    }

    private Reservation persistReservation(int startHour, int endHour, ReservationStatus status) {
        Reservation reservation = new Reservation();
        reservation.setCourier(courier);
        reservation.setBike(bike);
        reservation.setStartHub(hub);
        reservation.setPlannedStart(DAY.plusHours(startHour));
        reservation.setPlannedEnd(DAY.plusHours(endHour));
        reservation.setStatus(status);
        return entityManager.persistAndFlush(reservation);
    }

    private static LocalDateTime at(String hhmm) {
        String[] parts = hhmm.split(":");
        return DAY.plusHours(Long.parseLong(parts[0])).plusMinutes(Long.parseLong(parts[1]));
    }

    @ParameterizedTest(name = "[{0}, {1}] against [12:00, 14:00] -> conflict: {2}")
    @CsvSource({
            "10:00, 11:59, false",
            "10:00, 12:00, true",   // BR3, boundary: ends exactly when the existing one starts
            "12:30, 13:30, true",
            "14:00, 16:00, true",   // BR3, boundary: starts exactly when the existing one ends
            "14:01, 16:00, false"
    })
    @DisplayName("BR3: the overlap query works on PostgreSQL, boundaries included")
    void overlapQueryOnPostgres(String start, String end, boolean expected) {
        persistReservation(12, 14, ReservationStatus.RESERVED);

        assertEquals(expected, reservationRepository.existsConflictingReservation(bike.getId(), at(start), at(end)));
    }

    @Test
    @DisplayName("BR3: only RESERVED and IN_USE reservations block a period on PostgreSQL")
    void onlyActiveReservationsConflict() {
        persistReservation(12, 14, ReservationStatus.CANCELLED);
        persistReservation(12, 14, ReservationStatus.COMPLETED);
        assertFalse(reservationRepository.existsConflictingReservation(bike.getId(), at("12:00"), at("14:00")));

        persistReservation(12, 14, ReservationStatus.IN_USE);
        assertTrue(reservationRepository.existsConflictingReservation(bike.getId(), at("12:00"), at("14:00")));
    }

    @Test
    @DisplayName("DEC-4: the courier's active reservations are counted on PostgreSQL")
    void activeReservationsOfACourier() {
        persistReservation(8, 10, ReservationStatus.COMPLETED);
        persistReservation(12, 14, ReservationStatus.RESERVED);

        assertEquals(1, reservationRepository.countByCourierIdAndStatusIn(courier.getId(),
                List.of(ReservationStatus.RESERVED, ReservationStatus.IN_USE)));
    }

    @Test
    @DisplayName("US09: expired holds are found on PostgreSQL")
    void expiredHoldsOnPostgres() {
        Reservation expired = persistReservation(9, 10, ReservationStatus.RESERVED);
        persistReservation(12, 14, ReservationStatus.RESERVED);

        List<Reservation> found = reservationRepository.findExpiredReservations(at("10:30"), at("10:15"));

        assertEquals(List.of(expired.getId()), found.stream().map(Reservation::getId).toList());
    }

    @Test
    @DisplayName("BR5: the bikes parked at a hub are counted on PostgreSQL, whatever their state")
    void bikesAtAHubOnPostgres() {
        entityManager.persist(new Bike("ECO-0002", "Cargo", 60, 10, BikeStatus.MAINTENANCE, true, hub));
        entityManager.persistAndFlush(new Bike("ECO-0003", "Cargo", 60, 80, BikeStatus.IN_USE, true, null));

        assertEquals(2, bikeRepository.countByCurrentHubId(hub.getId()));
    }
}

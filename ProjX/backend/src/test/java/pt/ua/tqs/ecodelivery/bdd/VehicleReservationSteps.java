package pt.ua.tqs.ecodelivery.bdd;

import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.test.util.ReflectionTestUtils;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.payment.BillingService;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.port.HubPort;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;
import pt.ua.tqs.ecodelivery.reservation.SessionService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Steps of vehicle_reservation.feature (US09): {@link SessionService} and {@link PolicyService} are real,
 * the repositories, billing and the hub are mocks. Time comes from a fixed {@link Clock} (AGENTS.md rule 4).
 */
class VehicleReservationSteps {

    private static final LocalDateTime DAY = LocalDateTime.of(2026, 11, 23, 0, 0);
    private static final Long COURIER_ID = 10L;
    private static final Long OTHER_COURIER_ID = 11L;
    private static final Long BIKE_ID = 100L;

    private ReservationRepository reservations;
    private CourierRepository couriers;
    private BikeRepository bikes;
    private LocalDateTime now;
    private Courier courier;
    private Bike bike;
    private Hub hub;
    private Reservation reservation;
    private Reservation heldByOther;
    private long activeReservations;
    private RuntimeException error;

    @Before("@US09")
    public void setUp() {
        reservations = mock(ReservationRepository.class);
        couriers = mock(CourierRepository.class);
        bikes = mock(BikeRepository.class);
        activeReservations = 0;
        heldByOther = null;
        error = null;
        reservation = null;
        when(reservations.save(any(Reservation.class))).thenAnswer(call -> call.getArgument(0));
        when(bikes.save(any(Bike.class))).thenAnswer(call -> call.getArgument(0));
        when(reservations.countByCourierIdAndStatusIn(anyLong(), any())).thenAnswer(call -> activeReservations);
        when(reservations.existsConflictingReservation(eq(BIKE_ID), any(), any())).thenAnswer(call -> {
            LocalDateTime start = call.getArgument(1);
            LocalDateTime end = call.getArgument(2);
            return heldByOther != null && !heldByOther.getPlannedStart().isAfter(end)
                    && !start.isAfter(heldByOther.getPlannedEnd());
        });
    }

    @Given("the platform time is {int}:{int}")
    public void platformTimeIs(int hour, int minute) {
        now = at(hour, minute);
    }

    @Given("a registered courier of the company {string}")
    public void registeredCourier(String companyName) {
        Company company = new Company();
        company.setName(companyName);
        courier = new Courier();
        courier.setName("Courier");
        courier.setCompany(company);
        ReflectionTestUtils.setField(courier, "id", COURIER_ID);
        when(couriers.findById(COURIER_ID)).thenReturn(Optional.of(courier));
    }

    @Given("the bicycle {string} is parked at {string} with {int} % battery in state {word}")
    public void bicycleIsParked(String serialNumber, String hubName, int battery, String status) {
        hub = new Hub(hubName, "Aveiro", 40.64, -8.65, 10, 50);
        hub.setId(1L);
        bike = new Bike(serialNumber, "Cargo", 60, battery, BikeStatus.valueOf(status), true, hub);
        bike.setId(BIKE_ID);
        when(bikes.findById(BIKE_ID)).thenReturn(Optional.of(bike));
    }

    @Given("the bicycle has {int} % battery")
    public void bicycleHasBattery(int battery) {
        bike.setBatteryLevel(battery);
    }

    @Given("the bicycle is in state {word}")
    public void bicycleIsInState(String status) {
        bike.setStatus(BikeStatus.valueOf(status));
    }

    @Given("the bicycle has been deactivated")
    public void bicycleDeactivated() {
        bike.setActive(false);
    }

    @Given("the bicycle is not parked at any hub")
    public void bicycleNotParked() {
        bike.setCurrentHub(null);
    }

    @Given("the courier does not belong to any company")
    public void courierWithoutCompany() {
        courier.setCompany(null);
    }

    @Given("the courier already has an active reservation")
    public void courierHasActiveReservation() {
        activeReservations = 1;
    }

    @Given("another courier holds the bicycle from {int}:{int} to {int}:{int}")
    public void anotherCourierHoldsTheBicycle(int fromHour, int fromMinute, int toHour, int toMinute) {
        Courier other = new Courier();
        ReflectionTestUtils.setField(other, "id", OTHER_COURIER_ID);
        heldByOther = new Reservation();
        heldByOther.setCourier(other);
        heldByOther.setBike(bike);
        heldByOther.setPlannedStart(at(fromHour, fromMinute));
        heldByOther.setPlannedEnd(at(toHour, toMinute));
        heldByOther.setStatus(ReservationStatus.RESERVED);
        // as in the real system: another courier's hold locks the bicycle
        bike.setStatus(BikeStatus.RESERVED);
    }

    @Given("the courier holds a reservation from {int}:{int} to {int}:{int}")
    public void courierHoldsReservation(int fromHour, int fromMinute, int toHour, int toMinute) {
        reservation = new Reservation();
        reservation.setCourier(courier);
        reservation.setBike(bike);
        reservation.setStartHub(hub);
        reservation.setPlannedStart(at(fromHour, fromMinute));
        reservation.setPlannedEnd(at(toHour, toMinute));
        reservation.setStatus(ReservationStatus.RESERVED);
        bike.setStatus(BikeStatus.RESERVED);
    }

    @When("the courier reserves the bicycle with the default hold")
    public void courierReservesWithDefaultHold() {
        reserve(null, null);
    }

    @When("the courier reserves the bicycle from {int}:{int} for {int} minutes")
    public void courierReservesFrom(int hour, int minute, int minutes) {
        LocalDateTime start = at(hour, minute);
        reserve(start, start.plusMinutes(minutes));
    }

    @When("the holds are checked at {int}:{int}")
    public void holdsAreChecked(int hour, int minute) {
        now = at(hour, minute);
        when(reservations.findExpiredReservations(any(), any())).thenAnswer(call -> {
            LocalDateTime checkedAt = call.getArgument(0);
            LocalDateTime startCutoff = call.getArgument(1);
            boolean expired = reservation.getStatus() == ReservationStatus.RESERVED
                    && (reservation.getPlannedEnd().isBefore(checkedAt)
                    || !reservation.getPlannedStart().isAfter(startCutoff));
            return expired ? List.of(reservation) : List.of();
        });
        service().expireHolds();
    }

    @Then("the reservation is {word}")
    public void theReservationIs(String outcome) {
        switch (outcome) {
            case "confirmed" -> {
                assertThat(error).as("error").isNull();
                assertThat(reservation).isNotNull();
                assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
            }
            case "refused" -> {
                assertThat(error).isInstanceOf(BusinessRuleException.class);
                assertThat(reservation).isNull();
            }
            default -> assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.valueOf(outcome));
        }
    }

    @Then("the reserved bicycle state is {word}")
    public void reservedBicycleStateIs(String status) {
        assertThat(bike.getStatus()).isEqualTo(BikeStatus.valueOf(status));
    }

    @Then("the hold lasts until {int}:{int}")
    public void holdLastsUntil(int hour, int minute) {
        assertThat(reservation.getPlannedEnd()).isEqualTo(at(hour, minute));
    }

    private void reserve(LocalDateTime start, LocalDateTime end) {
        try {
            reservation = service().reserve(COURIER_ID, BIKE_ID, start, end);
        } catch (RuntimeException e) {
            error = e;
        }
    }

    private SessionService service() {
        Clock clock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        PolicyService policy = new PolicyService(20, Duration.ofHours(6), new BigDecimal("10.00"),
                new BigDecimal("0.10"), 1, Duration.ofMinutes(15));
        return new SessionService(reservations, couriers, bikes, policy, mock(BillingService.class),
                mock(HubPort.class), clock);
    }

    private static LocalDateTime at(int hour, int minute) {
        return DAY.withHour(hour).withMinute(minute);
    }
}

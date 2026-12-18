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
import java.util.Optional;
import org.springframework.test.util.ReflectionTestUtils;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Steps of vehicle_usage_start.feature (US10): real services, mocked repositories, billing and hub. */
class VehicleUsageStartSteps {

    private static final LocalDateTime DAY = LocalDateTime.of(2026, 11, 23, 0, 0);
    private static final Long COURIER_ID = 10L;
    private static final Long OTHER_COURIER_ID = 11L;
    private static final Long BIKE_ID = 100L;
    private static final Long RESERVATION_ID = 1000L;

    private ReservationRepository reservations;
    private CourierRepository couriers;
    private BikeRepository bikes;
    private BillingService billing;
    private HubPort hubPort;
    private Courier courier;
    private Bike bike;
    private Hub hub;
    private Reservation reservation;
    private Reservation heldByOther;
    private BigDecimal deposit = new BigDecimal("10.00");
    private boolean depositRefused;
    private long activeSessions;
    private RuntimeException error;

    @Before("@US10")
    public void setUp() {
        reservations = mock(ReservationRepository.class);
        couriers = mock(CourierRepository.class);
        bikes = mock(BikeRepository.class);
        billing = mock(BillingService.class);
        hubPort = mock(HubPort.class);
        deposit = new BigDecimal("10.00");
        depositRefused = false;
        activeSessions = 0;
        heldByOther = null;
        reservation = null;
        error = null;
        when(reservations.save(any(Reservation.class))).thenAnswer(call -> call.getArgument(0));
        when(bikes.save(any(Bike.class))).thenAnswer(call -> call.getArgument(0));
        when(reservations.countByCourierIdAndStatusIn(anyLong(), any())).thenAnswer(call -> activeSessions);
        when(reservations.existsConflictingReservation(eq(BIKE_ID), any(), any())).thenAnswer(call -> {
            LocalDateTime start = call.getArgument(1);
            LocalDateTime end = call.getArgument(2);
            return heldByOther != null && !heldByOther.getPlannedStart().isAfter(end)
                    && !start.isAfter(heldByOther.getPlannedEnd());
        });
        when(billing.chargeDeposit(any(Reservation.class))).thenAnswer(call -> {
            Payment payment = new Payment();
            payment.setType(PaymentType.DEPOSIT);
            payment.setAmount(deposit);
            payment.setStatus(depositRefused ? PaymentStatus.FAILED : PaymentStatus.SUCCEEDED);
            return payment;
        });
    }

    @Given("at {int}:{int} the bicycle {string} is parked at {string} with {int} % battery")
    public void bicycleIsParked(int hour, int minute, String serialNumber, String hubName, int battery) {
        hub = new Hub(hubName, "Aveiro", 40.64, -8.65, 10, 50);
        hub.setId(1L);
        bike = new Bike(serialNumber, "Cargo", 60, battery, BikeStatus.AVAILABLE, true, hub);
        bike.setId(BIKE_ID);
        when(bikes.findById(BIKE_ID)).thenReturn(Optional.of(bike));
    }

    @Given("the courier belongs to the company {string}")
    public void courierBelongsToCompany(String companyName) {
        Company company = new Company();
        company.setName(companyName);
        courier = courier(COURIER_ID);
        courier.setCompany(company);
        when(couriers.findById(COURIER_ID)).thenReturn(Optional.of(courier));
    }

    @Given("a security deposit of {bigdecimal} is configured")
    public void depositConfigured(BigDecimal amount) {
        deposit = amount;
    }

    @Given("no security deposit is configured")
    public void noDepositConfigured() {
        deposit = BigDecimal.ZERO;
    }

    @Given("the payment gateway refuses the deposit")
    public void gatewayRefusesDeposit() {
        depositRefused = true;
    }

    @Given("the bicycle charge is {int} %")
    public void bicycleHasBattery(int battery) {
        bike.setBatteryLevel(battery);
    }

    @Given("the courier has a reservation planned for {int}:{int}")
    public void courierHasReservation(int hour, int minute) {
        reservation = new Reservation();
        ReflectionTestUtils.setField(reservation, "id", RESERVATION_ID);
        reservation.setCourier(courier);
        reservation.setBike(bike);
        reservation.setStartHub(hub);
        reservation.setPlannedStart(at(hour, minute));
        reservation.setPlannedEnd(at(hour, minute).plusHours(2));
        reservation.setStatus(ReservationStatus.RESERVED);
        bike.setStatus(BikeStatus.RESERVED);
        when(reservations.findById(RESERVATION_ID)).thenReturn(Optional.of(reservation));
    }

    @Given("the courier leaves the company")
    public void courierLeavesCompany() {
        courier.setCompany(null);
    }

    @Given("another courier has reserved the bicycle for {int}:{int}")
    public void anotherCourierHasReserved(int hour, int minute) {
        heldByOther = new Reservation();
        heldByOther.setCourier(courier(OTHER_COURIER_ID));
        heldByOther.setBike(bike);
        heldByOther.setPlannedStart(at(hour, minute));
        heldByOther.setPlannedEnd(at(hour, minute).plusHours(1));
        heldByOther.setStatus(ReservationStatus.RESERVED);
    }

    @Given("the courier already has an active session")
    public void courierHasActiveSession() {
        activeSessions = 1;
    }

    @When("the courier starts the reservation at {int}:{int}")
    public void courierStartsReservation(int hour, int minute) {
        run(() -> service(at(hour, minute)).startSession(RESERVATION_ID, COURIER_ID));
    }

    @When("another courier tries to start that reservation at {int}:{int}")
    public void anotherCourierTriesToStart(int hour, int minute) {
        run(() -> service(at(hour, minute)).startSession(RESERVATION_ID, OTHER_COURIER_ID));
    }

    @When("the courier starts using the bicycle immediately at {int}:{int}")
    public void courierStartsImmediately(int hour, int minute) {
        run(() -> service(at(hour, minute)).startImmediateUse(COURIER_ID, BIKE_ID));
    }

    @Then("the usage start is {word}")
    public void usageStartIs(String outcome) {
        if ("accepted".equals(outcome)) {
            assertThat(error).as("error").isNull();
            assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.IN_USE);
        } else {
            assertThat(error).isNotNull();
            assertThat(reservation == null || reservation.getStatus() != ReservationStatus.IN_USE).isTrue();
        }
    }

    @Then("a deposit of {bigdecimal} was charged")
    public void depositWasCharged(BigDecimal amount) {
        verify(billing).chargeDeposit(any(Reservation.class));
        assertThat(deposit).isEqualByComparingTo(amount);
    }

    @Then("no deposit was charged")
    public void noDepositWasCharged() {
        verify(billing, never()).chargeDeposit(any(Reservation.class));
    }

    @Then("the session is IN_USE since {int}:{int}")
    public void sessionIsInUseSince(int hour, int minute) {
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.IN_USE);
        assertThat(reservation.getActualStart()).isEqualTo(at(hour, minute));
        assertThat(bike.getStatus()).isEqualTo(BikeStatus.IN_USE);
    }

    @Then("the bicycle is unlocked and released by the hub")
    public void bicycleIsReleased() {
        assertThat(bike.isLocked()).isFalse();
        assertThat(bike.getCurrentHub()).isNull();
        verify(hubPort).releaseBike(hub.getId(), BIKE_ID);
    }

    @Then("the reservation remains {word}")
    public void reservationRemains(String status) {
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.valueOf(status));
    }

    @Then("the hub does not release the bicycle")
    public void hubDoesNotRelease() {
        verify(hubPort, never()).releaseBike(any(), any());
    }

    private void run(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            error = e;
        }
    }

    /** Immediate use creates its reservation inside the service; capture it from the repository. */
    private SessionService service(LocalDateTime now) {
        Clock clock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        PolicyService policy = new PolicyService(20, Duration.ofHours(6), deposit, new BigDecimal("0.10"), 1,
                Duration.ofMinutes(15));
        when(reservations.save(any(Reservation.class))).thenAnswer(call -> {
            reservation = call.getArgument(0);
            return reservation;
        });
        return new SessionService(reservations, couriers, bikes, policy, billing, hubPort, clock);
    }

    private static Courier courier(Long id) {
        Courier c = new Courier();
        c.setName("Courier " + id);
        ReflectionTestUtils.setField(c, "id", id);
        return c;
    }

    private static LocalDateTime at(int hour, int minute) {
        return DAY.withHour(hour).withMinute(minute);
    }
}

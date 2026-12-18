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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.payment.BillingService;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.port.HubPort;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.HubRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;
import pt.ua.tqs.ecodelivery.reservation.SessionService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Steps of vehicle_return.feature (US 11): the services are real, the repositories and the hub are mocks. */
class VehicleReturnSteps {

    private static final LocalDateTime DAY = LocalDateTime.of(2026, 11, 30, 0, 0);

    private final Map<String, Hub> hubs = new HashMap<>();
    private ReservationRepository reservations;
    private BikeRepository bikes;
    private HubRepository hubRepository;
    private HubPort hubPort;
    private Bike bike;
    private Reservation session;
    private RuntimeException error;

    @Before("@US11")
    public void setUp() {
        reservations = mock(ReservationRepository.class);
        bikes = mock(BikeRepository.class);
        hubRepository = mock(HubRepository.class);
        hubPort = mock(HubPort.class);
        when(reservations.save(any(Reservation.class))).thenAnswer(call -> call.getArgument(0));
        when(bikes.save(any(Bike.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Given("a courier is using bicycle {string} since {int}:{int}")
    public void courierIsUsingBicycle(String serialNumber, int hour, int minute) {
        Hub start = hub("Aveiro Centro");
        bike = new Bike(serialNumber, "Cargo", 60, 60, BikeStatus.IN_USE, true, null);
        bike.setId(100L);
        session = new Reservation();
        session.setCourier(new Courier());
        session.setBike(bike);
        session.setStartHub(start);
        session.setActualStart(DAY.withHour(hour).withMinute(minute));
        session.setStatus(ReservationStatus.IN_USE);
        when(bikes.findById(100L)).thenReturn(Optional.of(bike));
        when(reservations.findByBikeIdAndStatus(100L, ReservationStatus.IN_USE)).thenReturn(List.of(session));
    }

    @Given("the hub {string} has {int} docks")
    public void hubHasDocks(String name, int capacity) {
        hub(name).setCapacity(capacity);
    }

    @Given("the hub {string} holds {int} bicycles")
    public void hubHoldsBicycles(String name, int parked) {
        when(bikes.countByCurrentHubId(hub(name).getId())).thenReturn((long) parked);
    }

    @Given("the bicycle's session has already ended")
    public void sessionHasEnded() {
        when(reservations.findByBikeIdAndStatus(100L, ReservationStatus.IN_USE)).thenReturn(List.of());
    }

    @Given("the bicycle was sent to maintenance during its session")
    public void sentToMaintenance() {
        bike.setStatus(BikeStatus.MAINTENANCE);
    }

    @When("the dock of {string} reports the bicycle at {int}:{int} with {int} % battery")
    public void dockReportsTheBicycle(String name, int hour, int minute, int battery) {
        Clock clock = Clock.fixed(DAY.withHour(hour).withMinute(minute).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        PolicyService policy = new PolicyService(20, Duration.ofHours(4), new BigDecimal("10.00"),
                new BigDecimal("0.10"), 1, Duration.ofMinutes(15));
        SessionService service = new SessionService(reservations, mock(CourierRepository.class), bikes, hubRepository,
                policy, mock(BillingService.class), hubPort, clock);
        try {
            service.returnBike(hub(name).getId(), bike.getId(), battery);
        } catch (RuntimeException e) {
            error = e;
        }
    }

    @Then("the return is {word}")
    public void theReturnIs(String outcome) {
        if ("accepted".equals(outcome)) {
            assertThat(error).isNull();
            assertThat(session.getStatus()).isEqualTo(ReservationStatus.COMPLETED);
        } else {
            assertThat(error).isNotNull();
            assertThat(session.getStatus()).isEqualTo(ReservationStatus.IN_USE);
        }
    }

    @Then("the session is completed at {string} after {int}:{int}")
    public void sessionIsCompleted(String name, int hours, int minutes) {
        assertThat(session.getStatus()).isEqualTo(ReservationStatus.COMPLETED);
        assertThat(session.getEndHub()).isSameAs(hub(name));
        assertThat(session.getUsageDuration()).isEqualTo(Duration.ofHours(hours).plusMinutes(minutes));
    }

    @Then("the bicycle is {word} at {string} with {int} % battery")
    public void bicycleIsAt(String status, String name, int battery) {
        assertThat(bike.getStatus()).isEqualTo(BikeStatus.valueOf(status));
        assertThat(bike.getCurrentHub()).isSameAs(hub(name));
        assertThat(bike.getBatteryLevel()).isEqualTo(battery);
    }

    @Then("the hub locks the bicycle")
    public void hubLocksTheBicycle() {
        verify(hubPort).lockBike(hub("Aveiro Estação").getId(), bike.getId());
    }

    @Then("the session is still in use")
    public void sessionStillInUse() {
        assertThat(error).isNotNull();
        assertThat(session.getStatus()).isEqualTo(ReservationStatus.IN_USE);
        assertThat(session.getActualEnd()).isNull();
        assertThat(bike.getCurrentHub()).isNull();
    }

    @Then("the bicycle is not locked")
    public void bicycleIsNotLocked() {
        verify(hubPort, never()).lockBike(any(), any());
    }

    /** The hub with that name, registered in the (mocked) repository the first time it is used. */
    private Hub hub(String name) {
        return hubs.computeIfAbsent(name, n -> {
            Hub hub = new Hub(n, "Aveiro", 40.64, -8.65, 10, 50);
            hub.setId((long) hubs.size() + 1);
            when(hubRepository.findById(hub.getId())).thenReturn(Optional.of(hub));
            return hub;
        });
    }
}

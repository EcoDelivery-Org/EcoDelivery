package pt.ua.tqs.ecodelivery.bdd;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import pt.ua.tqs.ecodelivery.dto.HistoryResponse;
import pt.ua.tqs.ecodelivery.dto.PaymentResponse;
import pt.ua.tqs.ecodelivery.dto.TripResponse;
import pt.ua.tqs.ecodelivery.history.HistoryService;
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
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;
import pt.ua.tqs.ecodelivery.reservation.SessionService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Steps of usage_history.feature (US 12): the services are real, the repositories and billing are mocks. */
class UsageHistorySteps {

    private static final Long COURIER_ID = 10L;
    private static final Long TRIP_ID = 1000L;
    private static final LocalDateTime DAY = LocalDateTime.of(2026, 11, 30, 0, 0);
    private static final Clock NOON = Clock.fixed(DAY.withHour(12).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

    private ReservationRepository reservations;
    private PaymentRepository payments;
    private CourierRepository couriers;
    private BillingService billing;
    private PolicyService policy;
    private Courier courier;
    private Reservation trip;
    private HistoryResponse history;

    @Before("@US12")
    public void setUp() {
        reservations = mock(ReservationRepository.class);
        payments = mock(PaymentRepository.class);
        couriers = mock(CourierRepository.class);
        billing = mock(BillingService.class);
        // No deposit, so starting a session depends only on the rules under test
        policy = new PolicyService(20, Duration.ofHours(4), BigDecimal.ZERO, new BigDecimal("0.10"), 1,
                Duration.ofMinutes(15));
        Company company = new Company();
        company.setName("Rapid Parcels");
        courier = new Courier();
        courier.setCompany(company);
        org.springframework.test.util.ReflectionTestUtils.setField(courier, "id", COURIER_ID);
        when(couriers.findById(COURIER_ID)).thenReturn(Optional.of(courier));
        when(billing.getOwedAmount(COURIER_ID)).thenReturn(new BigDecimal("0.00"));
        when(reservations.findByCourierIdAndStatus(COURIER_ID, ReservationStatus.IN_USE)).thenReturn(List.of());
        when(payments.findByReservationIdOrderByCreatedAtAsc(TRIP_ID)).thenReturn(List.of());
    }

    @Given("a courier with a completed trip on bicycle {string} from hub {int} to hub {int}, from {int}:{int} to {int}:{int}")
    public void completedTrip(String serialNumber, int startHubId, int endHubId,
                              int startHour, int startMinute, int endHour, int endMinute) {
        trip = session(TRIP_ID, serialNumber, DAY.withHour(startHour).withMinute(startMinute), ReservationStatus.COMPLETED);
        trip.setStartHub(hub(startHubId));
        trip.setEndHub(hub(endHubId));
        trip.setActualEnd(DAY.withHour(endHour).withMinute(endMinute));
        when(reservations.findTrips(eq(COURIER_ID), any(), any())).thenReturn(List.of(trip));
    }

    @Given("the trip was charged:")
    public void tripWasCharged(DataTable charges) {
        List<Payment> list = new ArrayList<>();
        for (Map<String, String> row : charges.asMaps()) {
            Payment payment = new Payment();
            payment.setReservation(trip);
            payment.setCourier(courier);
            payment.setType(PaymentType.valueOf(row.get("type")));
            payment.setAmount(new BigDecimal(row.get("amount")));
            payment.setStatus(PaymentStatus.SUCCEEDED);
            payment.setCreatedAt(trip.getActualEnd());
            list.add(payment);
        }
        when(payments.findByReservationIdOrderByCreatedAtAsc(TRIP_ID)).thenReturn(list);
    }

    @Given("the courier is now using another bicycle")
    public void usingAnotherBicycle() {
        Reservation inUse = session(2000L, "ECO-0200", DAY.withHour(11), ReservationStatus.IN_USE);
        when(reservations.findByCourierIdAndStatus(COURIER_ID, ReservationStatus.IN_USE)).thenReturn(List.of(inUse));
    }

    @Given("the courier owes {bigdecimal} €")
    public void courierOwes(BigDecimal owed) {
        when(billing.getOwedAmount(COURIER_ID)).thenReturn(owed);
    }

    @When("the courier opens his history")
    public void opensHistory() {
        history = new HistoryService(reservations, payments, couriers, billing, policy, NOON)
                .getHistory(COURIER_ID, null, null);
    }

    @Then("he sees {int} trip on bicycle {string} from hub {int} to hub {int} lasting {word}")
    public void seesTrip(int count, String serialNumber, int startHubId, int endHubId, String duration) {
        assertThat(history.trips()).hasSize(count);
        TripResponse t = history.trips().get(0);
        assertThat(t.bikeSerialNumber()).isEqualTo(serialNumber);
        assertThat(t.startHubId()).isEqualTo(startHubId);
        assertThat(t.endHubId()).isEqualTo(endHubId);
        assertThat(t.duration()).isEqualTo(duration);
    }

    @Then("the trip shows a usage fee of {bigdecimal}, no penalty and a total of {bigdecimal}")
    public void tripShowsFees(BigDecimal usageFee, BigDecimal total) {
        TripResponse t = history.trips().get(0);
        assertThat(t.usageFee()).isEqualByComparingTo(usageFee);
        assertThat(t.penalty()).isNull();
        assertThat(t.total()).isEqualByComparingTo(total);
    }

    @Then("expanding the trip shows the charges {}")
    public void tripShowsCharges(String types) {
        assertThat(history.trips().get(0).charges().stream().map(PaymentResponse::type).map(Enum::name).toList())
                .isEqualTo(Arrays.stream(types.split(",\\s*")).toList());
    }

    @Then("he sees {int} trip and his session in use apart")
    public void seesSessionApart(int count) {
        assertThat(history.trips()).hasSize(count);
        assertThat(history.currentSession()).isNotNull();
        assertThat(history.currentSession().id()).isEqualTo(2000L);
    }

    @Then("the owed amount is {bigdecimal} and the limit is {}")
    public void owedAmountAndLimit(BigDecimal owed, String limit) {
        assertThat(history.owedAmount()).isEqualByComparingTo(owed);
        assertThat(history.owedLimitReached()).isEqualTo("reached".equals(limit));
    }

    @Then("he {word} start a new session")
    public void canStartANewSession(String can) {
        Hub hub = hub(1);
        Bike available = new Bike("ECO-0300", "Cargo", 60, 80, BikeStatus.AVAILABLE, true, hub);
        available.setId(300L);
        BikeRepository bikes = mock(BikeRepository.class);
        when(bikes.findById(300L)).thenReturn(Optional.of(available));
        when(bikes.save(any(Bike.class))).thenAnswer(call -> call.getArgument(0));
        when(reservations.countByCourierIdAndStatusIn(eq(COURIER_ID), anyCollection())).thenReturn(0L);
        when(reservations.save(any(Reservation.class))).thenAnswer(call -> call.getArgument(0));
        SessionService sessions = new SessionService(reservations, couriers, bikes, policy, billing,
                mock(HubPort.class), NOON);

        RuntimeException error = null;
        try {
            sessions.startImmediateUse(COURIER_ID, 300L);
        } catch (RuntimeException e) {
            error = e;
        }
        if ("can".equals(can)) {
            assertThat(error).isNull();
        } else {
            assertThat(error).isNotNull().hasMessageContaining("owes");
        }
    }

    private Reservation session(Long id, String serialNumber, LocalDateTime start, ReservationStatus status) {
        Bike bike = new Bike(serialNumber, "Cargo", 60, 80, BikeStatus.IN_USE, true, null);
        Reservation r = new Reservation();
        org.springframework.test.util.ReflectionTestUtils.setField(r, "id", id);
        r.setCourier(courier);
        r.setBike(bike);
        r.setPlannedStart(start);
        r.setActualStart(start);
        r.setStatus(status);
        return r;
    }

    private static Hub hub(int id) {
        Hub hub = new Hub("Hub " + id, "Aveiro", 40.64, -8.65, 10, 50);
        hub.setId((long) id);
        return hub;
    }
}

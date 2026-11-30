package pt.ua.tqs.ecodelivery.reservation;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static pt.ua.tqs.ecodelivery.reservation.StartFixtures.BIKE_ID;
import static pt.ua.tqs.ecodelivery.reservation.StartFixtures.COURIER_ID;
import static pt.ua.tqs.ecodelivery.reservation.StartFixtures.HUB_ID;
import static pt.ua.tqs.ecodelivery.reservation.StartFixtures.NOW;
import static pt.ua.tqs.ecodelivery.reservation.StartFixtures.DEPOSIT;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.payment.BillingService;
import pt.ua.tqs.ecodelivery.port.HubPort;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.HubRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

/**
 * US 11: a bike is docked at a hub and its usage session ends (DEC-10).
 *
 * <p>Same set-up as the US 10 tests: plain unit test, mocks for the repositories, billing and the
 * hub service, a fixed clock and the real {@code PolicyService}. The session started at 07:30 and
 * the bike is docked at {@link StartFixtures#NOW} (10:00), so it was used for 2 h 30. The
 * configured deposit (10 €) was charged when the session started.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("SessionService — return a bike and end its session (US 11)")
class SessionServiceReturnTest {

    private static final Long RETURN_HUB_ID = 2L;
    private static final int RETURN_HUB_CAPACITY = 10;
    private static final int REPORTED_BATTERY = 35;
    private static final LocalDateTime SESSION_START = NOW.minusHours(2).minusMinutes(30);

    @Mock
    private ReservationRepository reservationRepository;
    @Mock
    private CourierRepository courierRepository;
    @Mock
    private BikeRepository bikeRepository;
    @Mock
    private HubRepository hubRepository;
    @Mock
    private BillingService billingService;
    @Mock
    private HubPort hubPort;

    private Hub startHub;
    private Hub returnHub;
    private Bike bike;
    private Reservation session;

    @BeforeEach
    void setUp() {
        startHub = StartFixtures.hub();
        returnHub = new Hub();
        returnHub.setName("Aveiro Estação");
        returnHub.setCapacity(RETURN_HUB_CAPACITY);
        StartFixtures.withId(returnHub, RETURN_HUB_ID);

        Courier courier = StartFixtures.courier(COURIER_ID, StartFixtures.company());
        // In use: the bike left its start hub when the session started (PROP-3)
        bike = StartFixtures.bike(null, BikeStatus.IN_USE, 60, true);
        session = StartFixtures.reservation(courier, bike, SESSION_START, ReservationStatus.IN_USE);
        session.setStartHub(startHub);
        session.setActualStart(SESSION_START);

        when(hubRepository.findById(HUB_ID)).thenReturn(Optional.of(startHub));
        when(hubRepository.findById(RETURN_HUB_ID)).thenReturn(Optional.of(returnHub));
        when(bikeRepository.findById(BIKE_ID)).thenReturn(Optional.of(bike));
        when(reservationRepository.findByBikeIdAndStatus(BIKE_ID, ReservationStatus.IN_USE))
                .thenReturn(List.of(session));
        when(bikeRepository.countByCurrentHubId(any())).thenReturn(0L);
        when(reservationRepository.save(any(Reservation.class))).thenAnswer(returnsFirstArg());
        when(bikeRepository.save(any(Bike.class))).thenAnswer(returnsFirstArg());
    }

    private SessionService service() {
        return new SessionService(reservationRepository, courierRepository, bikeRepository, hubRepository,
                StartFixtures.policy(DEPOSIT), billingService, hubPort, StartFixtures.clockAt(NOW));
    }

    /** PROP-10: a rejected return changes nothing, charges nothing and does not lock the bike. */
    private void assertNothingChanged() {
        assertAll(
                () -> assertEquals(ReservationStatus.IN_USE, session.getStatus(), "session status"),
                () -> assertNull(session.getActualEnd(), "the session must not have ended"),
                () -> assertNull(session.getEndHub(), "end hub"),
                () -> assertEquals(BikeStatus.IN_USE, bike.getStatus(), "bike status"),
                () -> assertNull(bike.getCurrentHub(), "the bike must not be parked at any hub"),
                () -> assertEquals(60, bike.getBatteryLevel(), "battery level"));
        verify(reservationRepository, never()).save(any());
        verify(bikeRepository, never()).save(any());
        verify(billingService, never()).chargeUsage(any());
        verify(billingService, never()).refundDeposit(any());
        verify(hubPort, never()).lockBike(any(), any());
    }

    // ---------------------------------------------------------------- DEC-10: the dock ends the session

    @Test
    @DisplayName("DEC-10: docking a bike in use ends its session, recording the return time and hub")
    void dockingABikeInUseEndsItsSession() {
        Reservation completed = service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);

        assertAll(
                () -> assertSame(session, completed, "the bike's session in use"),
                () -> assertEquals(ReservationStatus.COMPLETED, completed.getStatus(), "session status"),
                () -> assertEquals(NOW, completed.getActualEnd(), "return time"),
                () -> assertSame(returnHub, completed.getEndHub(), "return hub"));
        verify(reservationRepository).save(session);
    }

    @Test
    @DisplayName("DEC-10: a bike without a session in use cannot be returned")
    void bikeWithoutASessionInUseIsRejected() {
        when(reservationRepository.findByBikeIdAndStatus(BIKE_ID, ReservationStatus.IN_USE)).thenReturn(List.of());
        SessionService service = service();

        assertThrows(BusinessRuleException.class, () -> service.returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY));

        assertNothingChanged();
    }

    @Test
    @DisplayName("DEC-23: an unknown bike cannot be returned")
    void unknownBikeIsRejected() {
        SessionService service = service();

        assertThrows(ResourceNotFoundException.class, () -> service.returnBike(RETURN_HUB_ID, 999L, REPORTED_BATTERY));

        assertNothingChanged();
    }

    // ---------------------------------------------------------------- DEC-11 / DEC-12: authorized hub

    @Test
    @DisplayName("DEC-11: a return at a hub that is not registered is rejected")
    void unknownHubIsRejected() {
        SessionService service = service();

        assertThrows(ResourceNotFoundException.class, () -> service.returnBike(999L, BIKE_ID, REPORTED_BATTERY));

        assertNothingChanged();
    }

    @Test
    @DisplayName("DEC-12: the bike can be returned at its start hub too")
    void bikeCanBeReturnedAtItsStartHub() {
        Reservation completed = service().returnBike(HUB_ID, BIKE_ID, REPORTED_BATTERY);

        assertAll(
                () -> assertEquals(ReservationStatus.COMPLETED, completed.getStatus(), "session status"),
                () -> assertSame(startHub, completed.getEndHub(), "return hub"),
                () -> assertSame(startHub, bike.getCurrentHub(), "the bike is parked at its start hub"));
    }

    // ---------------------------------------------------------------- BR5: capacity

    @Test
    @DisplayName("BR5: a return is accepted when the hub holds one bike less than its capacity (N = C - 1)")
    void returnAcceptedWhenTheHubHasOneFreeDock() {
        when(bikeRepository.countByCurrentHubId(RETURN_HUB_ID)).thenReturn((long) RETURN_HUB_CAPACITY - 1);

        Reservation completed = service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);

        assertEquals(ReservationStatus.COMPLETED, completed.getStatus());
    }

    @Test
    @DisplayName("BR5/DEC-14: a return is rejected when the hub is full (N = C)")
    void returnRejectedWhenTheHubIsFull() {
        when(bikeRepository.countByCurrentHubId(RETURN_HUB_ID)).thenReturn((long) RETURN_HUB_CAPACITY);
        SessionService service = service();

        assertThrows(BusinessRuleException.class, () -> service.returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY));

        assertNothingChanged();
    }

    // ---------------------------------------------------------------- DEC-15: bike after the return

    @Test
    @DisplayName("DEC-15: the bike becomes AVAILABLE at the return hub with the battery level reported by the dock")
    void bikeBecomesAvailableAtTheReturnHub() {
        service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);

        assertAll(
                () -> assertEquals(BikeStatus.AVAILABLE, bike.getStatus(), "bike status"),
                () -> assertSame(returnHub, bike.getCurrentHub(), "the bike is parked at the return hub"),
                () -> assertEquals(REPORTED_BATTERY, bike.getBatteryLevel(), "battery level"));
        verify(bikeRepository).save(bike);
    }

    @Test
    @DisplayName("DEC-15/BR1: a bike returned under 20 % battery is still AVAILABLE (no charging state)")
    void bikeReturnedWithLowBatteryIsStillAvailable() {
        service().returnBike(RETURN_HUB_ID, BIKE_ID, 5);

        assertAll(
                () -> assertEquals(BikeStatus.AVAILABLE, bike.getStatus(), "bike status"),
                () -> assertEquals(5, bike.getBatteryLevel(), "battery level"),
                () -> assertFalse(StartFixtures.policy(DEPOSIT).isBatterySufficient(bike.getBatteryLevel()),
                        "BR1 keeps it out of booking until it reaches 20 %"));
    }

    // ---------------------------------------------------------------- PROP-9 / BR2: deactivated during the session

    @Test
    @DisplayName("PROP-9/BR2: a bike deactivated during its session is returned but stays inactive")
    void deactivatedBikeIsReturnedButStaysInactive() {
        bike.setActive(false);

        Reservation completed = service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);

        assertAll(
                () -> assertEquals(ReservationStatus.COMPLETED, completed.getStatus(), "session status"),
                () -> assertEquals(BikeStatus.AVAILABLE, bike.getStatus(), "bike status"),
                () -> assertFalse(bike.isActive(), "the bike stays deactivated"));
    }

    // ---------------------------------------------------------------- DEC-27: sent to maintenance during the session

    @Test
    @DisplayName("DEC-27/BR2: a bike sent to maintenance during its session is returned but stays in MAINTENANCE")
    void bikeInMaintenanceIsReturnedButStaysInMaintenance() {
        bike.setStatus(BikeStatus.MAINTENANCE);

        Reservation completed = service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);

        assertAll(
                () -> assertEquals(ReservationStatus.COMPLETED, completed.getStatus(), "session status"),
                () -> assertEquals(BikeStatus.MAINTENANCE, bike.getStatus(), "the bike must not become bookable"),
                () -> assertSame(returnHub, bike.getCurrentHub(), "parked at the return hub, for the technician"),
                () -> assertEquals(REPORTED_BATTERY, bike.getBatteryLevel(), "battery level"));
        verify(hubPort).lockBike(RETURN_HUB_ID, BIKE_ID);
    }

    // ---------------------------------------------------------------- DEC-25: reported battery level

    @ParameterizedTest(name = "battery {0} % is rejected")
    @ValueSource(ints = {-1, 101})
    @DisplayName("DEC-25: a reported battery level outside 0–100 is rejected")
    void batteryOutsideZeroToHundredIsRejected(int batteryLevel) {
        SessionService service = service();

        assertThrows(IllegalArgumentException.class, () -> service.returnBike(RETURN_HUB_ID, BIKE_ID, batteryLevel));

        assertNothingChanged();
    }

    @ParameterizedTest(name = "battery {0} % is accepted")
    @ValueSource(ints = {0, 100})
    @DisplayName("DEC-25: a reported battery level from 0 to 100 is accepted")
    void batteryFromZeroToHundredIsAccepted(int batteryLevel) {
        service().returnBike(RETURN_HUB_ID, BIKE_ID, batteryLevel);

        assertEquals(batteryLevel, bike.getBatteryLevel());
    }

    // ---------------------------------------------------------------- DEC-17: usage duration

    @Test
    @DisplayName("DEC-17: the usage duration is calculated as return time minus start time")
    void usageDurationIsCalculated() {
        Reservation completed = service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);

        assertEquals(Duration.ofHours(2).plusMinutes(30), completed.getUsageDuration());
    }

    // ---------------------------------------------------------------- DEC-19 / DEC-21: charges

    @Test
    @DisplayName("DEC-19: the usage fee of the completed session is charged at the return")
    void usageFeeIsChargedAtTheReturn() {
        Reservation completed = service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);

        verify(billingService).chargeUsage(completed);
    }

    @Test
    @DisplayName("BR8: the deposit charged when the session started is refunded at the return")
    void depositIsRefundedAtTheReturn() {
        Reservation completed = service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);

        verify(billingService).refundDeposit(completed);
    }

    @Test
    @DisplayName("DEC-21: no overtime is charged at the return in US 11 (left for US 16)")
    void noOvertimeIsChargedAtTheReturn() {
        service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);

        verify(billingService, never()).chargeOvertime(any());
    }

    // ---------------------------------------------------------------- DEC-16 / PROP-11: lock

    @Test
    @DisplayName("DEC-16/PROP-11: once the return is accepted, the hub locks the bike as the last step")
    void hubLocksTheBikeAsTheLastStep() {
        Reservation completed = service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);

        InOrder sessionThenLock = inOrder(reservationRepository, hubPort);
        sessionThenLock.verify(reservationRepository).save(completed);
        sessionThenLock.verify(hubPort).lockBike(RETURN_HUB_ID, BIKE_ID);
        InOrder bikeThenLock = inOrder(bikeRepository, hubPort);
        bikeThenLock.verify(bikeRepository).save(bike);
        bikeThenLock.verify(hubPort).lockBike(RETURN_HUB_ID, BIKE_ID);
        InOrder feeThenLock = inOrder(billingService, hubPort);
        feeThenLock.verify(billingService).chargeUsage(completed);
        feeThenLock.verify(hubPort).lockBike(RETURN_HUB_ID, BIKE_ID);
    }

    @Test
    @DisplayName("PROP-11: inside a transaction, the hub locks the bike only after the commit, never on a rollback")
    void hubLocksTheBikeOnlyAfterTheCommit() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            service().returnBike(RETURN_HUB_ID, BIKE_ID, REPORTED_BATTERY);
            verify(hubPort, never()).lockBike(any(), any());

            List<TransactionSynchronization> pending = TransactionSynchronizationManager.getSynchronizations();
            pending.forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            verify(hubPort, never()).lockBike(any(), any());

            pending.forEach(TransactionSynchronization::afterCommit);
            verify(hubPort).lockBike(RETURN_HUB_ID, BIKE_ID);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}

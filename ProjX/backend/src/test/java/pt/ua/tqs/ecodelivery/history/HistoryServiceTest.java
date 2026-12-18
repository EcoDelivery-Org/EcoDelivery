package pt.ua.tqs.ecodelivery.history;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import pt.ua.tqs.ecodelivery.dto.HistoryResponse;
import pt.ua.tqs.ecodelivery.dto.PaymentResponse;
import pt.ua.tqs.ecodelivery.dto.TripResponse;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.payment.BillingService;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

/**
 * US 12: a courier's usage history (trips and their charges) and owed amount.
 *
 * <p>Same set-up as the US 10 / US 11 tests: plain unit test, mocks for the repositories and
 * billing, a fixed clock and the real {@code PolicyService}. "Now" is 1 Dec 2026, 10:00. The
 * trip used by most tests ran on 30 Nov 2026 from 07:30 to 10:00 (2 h 30), from hub 1 to hub 2,
 * and was charged the 10 € deposit, its refund and a 2 € usage fee.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("HistoryService — usage history and fee reporting (US 12)")
class HistoryServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 10, 0);
    private static final LocalDate TODAY = NOW.toLocalDate();
    private static final LocalDateTime TRIP_START = LocalDateTime.of(2026, 11, 30, 7, 30);
    private static final LocalDateTime TRIP_END = TRIP_START.plusHours(2).plusMinutes(30);

    private static final Long COURIER_ID = 10L;
    private static final Long TRIP_ID = 1000L;
    private static final Long START_HUB_ID = 1L;
    private static final Long END_HUB_ID = 2L;
    private static final String SERIAL_NUMBER = "ECO-0100";

    @Mock
    private ReservationRepository reservationRepository;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private CourierRepository courierRepository;
    @Mock
    private BillingService billingService;

    private Courier courier;
    private Bike bike;
    private Hub startHub;
    private Hub endHub;
    private Reservation trip;

    @BeforeEach
    void setUp() {
        courier = withId(new Courier(), COURIER_ID);
        startHub = withId(new Hub(), START_HUB_ID);
        endHub = withId(new Hub(), END_HUB_ID);
        bike = withId(new Bike(), 100L);
        bike.setSerialNumber(SERIAL_NUMBER);
        trip = session(TRIP_ID, TRIP_START, TRIP_END, ReservationStatus.COMPLETED);

        when(courierRepository.findById(COURIER_ID)).thenReturn(Optional.of(courier));
        when(reservationRepository.findTrips(any(), any(), any())).thenReturn(List.of(trip));
        when(reservationRepository.findByCourierIdAndStatus(COURIER_ID, ReservationStatus.IN_USE)).thenReturn(List.of());
        when(paymentRepository.findByReservationIdOrderByCreatedAtAsc(TRIP_ID)).thenReturn(List.of(
                payment(PaymentType.DEPOSIT, "10.00", PaymentStatus.SUCCEEDED),
                payment(PaymentType.REFUND, "10.00", PaymentStatus.SUCCEEDED),
                payment(PaymentType.USAGE, "2.00", PaymentStatus.SUCCEEDED)));
        when(billingService.getOwedAmount(COURIER_ID)).thenReturn(BigDecimal.ZERO);
    }

    private HistoryService service() {
        PolicyService policy = new PolicyService(20, Duration.ofHours(4), new BigDecimal("10.00"),
                new BigDecimal("0.10"), 1, Duration.ofMinutes(15));
        return new HistoryService(reservationRepository, paymentRepository, courierRepository, billingService,
                policy, Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    }

    private Reservation session(Long id, LocalDateTime start, LocalDateTime end, ReservationStatus status) {
        Reservation r = withId(new Reservation(), id);
        r.setCourier(courier);
        r.setBike(bike);
        r.setStartHub(startHub);
        r.setEndHub(end != null ? endHub : null);
        r.setPlannedStart(start);
        r.setPlannedEnd(start.plusHours(4));
        r.setActualStart(start);
        r.setActualEnd(end);
        r.setStatus(status);
        return r;
    }

    private Payment payment(PaymentType type, String amount, PaymentStatus status) {
        Payment p = new Payment();
        p.setReservation(trip);
        p.setCourier(courier);
        p.setType(type);
        p.setAmount(new BigDecimal(amount));
        p.setStatus(status);
        p.setCreatedAt(TRIP_END);
        return p;
    }

    private static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private TripResponse onlyTrip() {
        HistoryResponse history = service().getHistory(COURIER_ID, null, null);
        assertEquals(1, history.trips().size(), "trips");
        return history.trips().get(0);
    }

    // ---------------------------------------------------------------- US 12 AC / DEC-37: what a trip shows

    @Test
    @DisplayName("US 12/DEC-37: a trip shows its timestamps, start and end hub IDs and the vehicle's serial number")
    void tripShowsTimestampsHubsAndVehicle() {
        TripResponse t = onlyTrip();

        assertAll(
                () -> assertEquals(TRIP_ID, t.id(), "trip"),
                () -> assertEquals(TRIP_START, t.start(), "start"),
                () -> assertEquals(TRIP_END, t.end(), "end"),
                () -> assertEquals(START_HUB_ID, t.startHubId(), "start hub ID"),
                () -> assertEquals(END_HUB_ID, t.endHubId(), "end hub ID"),
                () -> assertEquals(SERIAL_NUMBER, t.bikeSerialNumber(), "vehicle serial number"));
    }

    // ---------------------------------------------------------------- DEC-28: what counts as a trip

    @Test
    @DisplayName("DEC-28: only completed sessions are trips; the session in use is shown separately")
    void sessionInUseIsShownSeparately() {
        Reservation inUse = session(2000L, NOW.minusMinutes(20), null, ReservationStatus.IN_USE);
        when(reservationRepository.findByCourierIdAndStatus(COURIER_ID, ReservationStatus.IN_USE))
                .thenReturn(List.of(inUse));

        HistoryResponse history = service().getHistory(COURIER_ID, null, null);

        assertAll(
                () -> assertEquals(List.of(TRIP_ID), history.trips().stream().map(TripResponse::id).toList(), "trips"),
                () -> assertEquals(2000L, history.currentSession().id(), "session in use"));
    }

    // ---------------------------------------------------------------- DEC-29: itemized charges and total

    @Test
    @DisplayName("DEC-29: a trip lists each of its charges and its total (charges − refunds)")
    void tripListsItsChargesAndTotal() {
        TripResponse t = onlyTrip();

        assertAll(
                () -> assertEquals(List.of(PaymentType.DEPOSIT, PaymentType.REFUND, PaymentType.USAGE),
                        t.charges().stream().map(PaymentResponse::type).toList(), "charges"),
                () -> assertEquals(0, new BigDecimal("2.00").compareTo(t.total()),
                        "total = 10 € deposit − 10 € refund + 2 € usage fee, was " + t.total()));
    }

    // ---------------------------------------------------------------- DEC-30: free trips

    @Test
    @DisplayName("DEC-30: a trip whose usage fee was 0 € (not recorded, DEC-26) shows a usage fee of 0,00 €")
    void freeTripShowsZeroUsageFee() {
        when(paymentRepository.findByReservationIdOrderByCreatedAtAsc(TRIP_ID)).thenReturn(List.of(
                payment(PaymentType.DEPOSIT, "10.00", PaymentStatus.SUCCEEDED),
                payment(PaymentType.REFUND, "10.00", PaymentStatus.SUCCEEDED)));

        TripResponse t = onlyTrip();

        assertEquals(0, BigDecimal.ZERO.compareTo(t.usageFee()), "usage fee, was " + t.usageFee());
    }

    // ---------------------------------------------------------------- DEC-31: duration

    @Test
    @DisplayName("DEC-31: the trip's duration is given as h:mm")
    void durationIsGivenAsHoursAndMinutes() {
        assertEquals("2:30", onlyTrip().duration());
    }

    // ---------------------------------------------------------------- DEC-32: penalty column

    @Test
    @DisplayName("DEC-32: the penalty is empty while the trip has no penalty (filled by US 16)")
    void penaltyIsEmptyWithoutAPenalty() {
        TripResponse t = onlyTrip();

        assertAll(
                () -> assertNull(t.penalty(), "penalty"),
                () -> assertEquals(0, new BigDecimal("2.00").compareTo(t.usageFee()), "usage fee, was " + t.usageFee()));
    }

    // ---------------------------------------------------------------- DEC-33: owed amount

    @Test
    @DisplayName("DEC-33: the history shows the owed amount and whether it has reached the 10 € limit")
    void historyShowsTheOwedAmount() {
        when(billingService.getOwedAmount(COURIER_ID)).thenReturn(new BigDecimal("10.00"));

        HistoryResponse history = service().getHistory(COURIER_ID, null, null);

        assertAll(
                () -> assertEquals(0, new BigDecimal("10.00").compareTo(history.owedAmount()), "owed amount"),
                () -> assertTrue(history.owedLimitReached(), "10 € reaches the limit"));
    }

    @Test
    @DisplayName("DEC-33: under the 10 € limit the courier is not blocked")
    void owedAmountUnderTheLimit() {
        when(billingService.getOwedAmount(COURIER_ID)).thenReturn(new BigDecimal("9.99"));

        assertFalse(service().getHistory(COURIER_ID, null, null).owedLimitReached());
    }

    // ---------------------------------------------------------------- DEC-34: date filter

    @Test
    @DisplayName("DEC-34: a date range filters trips from the start of the first day to the end of the last day")
    void dateRangeCoversWholeDays() {
        service().getHistory(COURIER_ID, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 30));

        verify(reservationRepository).findTrips(COURIER_ID,
                LocalDate.of(2026, 11, 23).atStartOfDay(), LocalDate.of(2026, 12, 1).atStartOfDay());
    }

    @Test
    @DisplayName("DEC-34: a day filter is a range of one day")
    void dayFilterIsARangeOfOneDay() {
        service().getHistory(COURIER_ID, LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 30));

        verify(reservationRepository).findTrips(COURIER_ID,
                LocalDate.of(2026, 11, 30).atStartOfDay(), LocalDate.of(2026, 12, 1).atStartOfDay());
    }

    @Test
    @DisplayName("DEC-41: a range whose start is after its end is rejected")
    void rangeStartingAfterItsEndIsRejected() {
        HistoryService service = service();
        LocalDate from = LocalDate.of(2026, 11, 30);
        LocalDate to = LocalDate.of(2026, 11, 23);

        assertThrows(IllegalArgumentException.class, () -> service.getHistory(COURIER_ID, from, to));

        verify(reservationRepository, never()).findTrips(any(), any(), any());
    }

    // ---------------------------------------------------------------- DEC-39: retention

    @Test
    @DisplayName("DEC-39: without a range, the history covers the last 6 months up to today")
    void defaultRangeIsTheLastSixMonths() {
        service().getHistory(COURIER_ID, null, null);

        verify(reservationRepository).findTrips(COURIER_ID,
                TODAY.minusMonths(6).atStartOfDay(), TODAY.plusDays(1).atStartOfDay());
    }

    @Test
    @DisplayName("DEC-39: a range starting more than 6 months ago is rejected")
    void rangeOlderThanSixMonthsIsRejected() {
        HistoryService service = service();
        LocalDate tooOld = TODAY.minusMonths(6).minusDays(1);

        assertThrows(IllegalArgumentException.class, () -> service.getHistory(COURIER_ID, tooOld, TODAY));

        verify(reservationRepository, never()).findTrips(any(), any(), any());
    }

    // ---------------------------------------------------------------- DEC-35: whose history

    @Test
    @DisplayName("DEC-35: the history of an unknown courier is not found")
    void unknownCourierIsNotFound() {
        HistoryService service = service();

        assertThrows(ResourceNotFoundException.class, () -> service.getHistory(999L, null, null));

        verify(reservationRepository, never()).findTrips(anyLong(), any(), any());
    }
}

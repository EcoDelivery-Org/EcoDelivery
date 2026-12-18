package pt.ua.tqs.ecodelivery.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.observability.ServiceMetrics;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.MaintenanceTicketRepository;
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

@ExtendWith(MockitoExtension.class)
class CompanyDashboardServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.parse("2026-12-05T12:00:00");
    private static final LocalDate DEC_1 = LocalDate.parse("2026-12-01");
    private static final LocalDate DEC_2 = LocalDate.parse("2026-12-02");

    @Mock private CompanyRepository companies;
    @Mock private BikeRepository bikes;
    @Mock private ReservationRepository reservations;
    @Mock private MaintenanceTicketRepository tickets;
    @Mock private PaymentRepository payments;
    @Mock private ServiceMetrics serviceMetrics;

    private CompanyDashboardService service;
    private final Company company = new Company();

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC);
        service = new CompanyDashboardService(companies, bikes, reservations, tickets, payments, serviceMetrics, clock);
        company.setName("EcoCargo");
    }

    private void companyExists() {
        // the id of the entity stays null without a database
        when(companies.findById(1L)).thenReturn(Optional.of(company));
    }

    private static Bike bike(BikeStatus status, boolean active, boolean fault) {
        Bike bike = new Bike("EB", "Cargo", 40, 90, status, active, null);
        bike.setFault(fault);
        return bike;
    }

    private static Reservation session(String start, String end) {
        Reservation session = new Reservation();
        session.setActualStart(LocalDateTime.parse(start));
        session.setActualEnd(end == null ? null : LocalDateTime.parse(end));
        return session;
    }

    private static MaintenanceTicket ticket(String opened, String deadline, String closed) {
        MaintenanceTicket ticket = new MaintenanceTicket();
        ticket.setOpenedAt(LocalDateTime.parse(opened));
        ticket.setSlaDeadline(LocalDateTime.parse(deadline));
        ticket.setClosedAt(closed == null ? null : LocalDateTime.parse(closed));
        return ticket;
    }

    @Test
    @DisplayName("US07: utilization clips sessions to the period; retired bikes are not part of the fleet")
    void utilizationAndAvailability() {
        companyExists();
        when(bikes.findAll()).thenReturn(List.of(
                bike(BikeStatus.AVAILABLE, true, false),
                bike(BikeStatus.IN_USE, true, false),
                bike(BikeStatus.MAINTENANCE, true, false),
                bike(BikeStatus.AVAILABLE, false, false),
                bike(BikeStatus.AVAILABLE, true, true),
                bike(BikeStatus.RETIRED, false, false)));
        when(reservations.findCompanySessions(null, DEC_1.atStartOfDay(), DEC_2.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(
                        session("2026-11-30T23:00:00", "2026-12-01T02:00:00"),   // 2 h inside
                        session("2026-12-01T10:00:00", "2026-12-01T13:00:00"),   // 3 h
                        session("2026-12-02T23:00:00", null)));                  // 1 h until the end

        CompanyDashboardResponse dashboard = service.dashboard(1L, DEC_1, DEC_2);

        assertThat(dashboard.utilization().usedHours()).isEqualTo(6.0);
        assertThat(dashboard.utilization().fleetHours()).isEqualTo(48.0 * 5);
        assertThat(dashboard.utilization().rate()).isCloseTo(6.0 / 240, within(1e-9));
        assertThat(dashboard.availability().fleetSize()).isEqualTo(5);
        assertThat(dashboard.availability().vehiclesInService()).isEqualTo(2);
        assertThat(dashboard.availability().rate()).isCloseTo(0.4, within(1e-9));
        // the session started on 30 November is used time, but not a use of this period
        assertThat(dashboard.usage().totalUses()).isEqualTo(2);
        assertThat(dashboard.usage().averagePerDay()).isEqualTo(1.0);
        assertThat(dashboard.usage().perDay()).containsExactly(
                new CompanyDashboardResponse.DailyUses(DEC_1, 1),
                new CompanyDashboardResponse.DailyUses(DEC_2, 1));
    }

    @Test
    @DisplayName("US07: average repair time and SLA compliance; a deadline met exactly counts as met")
    void maintenancePerformance() {
        companyExists();
        when(tickets.findClosedOrDueBetween(DEC_1.atStartOfDay(), NOW)).thenReturn(List.of(
                ticket("2026-12-01T08:00:00", "2026-12-01T12:00:00", "2026-12-01T12:00:00"),   // met, 4 h
                ticket("2026-12-02T08:00:00", "2026-12-02T12:00:00", "2026-12-02T16:00:00"),   // late, 8 h
                ticket("2026-12-03T08:00:00", "2026-12-03T12:00:00", null),                    // overdue
                ticket("2026-12-05T11:00:00", "2026-12-05T12:00:00", null)));                  // due right now

        CompanyDashboardResponse.Maintenance maintenance = service.dashboard(1L, DEC_1, null).maintenance();

        assertThat(maintenance.repairedTickets()).isEqualTo(2);
        assertThat(maintenance.averageRepairHours()).isEqualTo(6.0);
        assertThat(maintenance.slaMet()).isEqualTo(1);
        // the ticket due exactly now has not been missed yet
        assertThat(maintenance.slaBreached()).isEqualTo(2);
        assertThat(maintenance.slaComplianceRate()).isCloseTo(1.0 / 3, within(1e-9));
    }

    @Test
    @DisplayName("US07: by default the last 30 days; with no data the rates are empty, not zero")
    void defaultPeriodWithoutData() {
        companyExists();

        CompanyDashboardResponse dashboard = service.dashboard(1L, null, null);

        assertThat(dashboard.from()).isEqualTo(LocalDate.parse("2026-11-06"));
        assertThat(dashboard.to()).isEqualTo(NOW.toLocalDate());
        assertThat(dashboard.usage().perDay()).hasSize(30);
        assertThat(dashboard.utilization().rate()).isNull();
        assertThat(dashboard.availability().rate()).isNull();
        assertThat(dashboard.maintenance().averageRepairHours()).isNull();
        assertThat(dashboard.maintenance().slaComplianceRate()).isNull();
        // DEC-46: no charges in the period cost nothing
        assertThat(dashboard.costs().usageFees()).isEqualByComparingTo("0");
        assertThat(dashboard.costs().overtimePenalties()).isEqualByComparingTo("0");
        assertThat(dashboard.costs().total()).isEqualByComparingTo("0");
        assertThat(dashboard.costs().owed()).isEqualByComparingTo("0");
    }

    private static Payment payment(PaymentType type, String amount, PaymentStatus status) {
        Payment payment = new Payment();
        payment.setType(type);
        payment.setAmount(new BigDecimal(amount));
        payment.setStatus(status);
        return payment;
    }

    @Test
    @DisplayName("DEC-46: costs are the usage fees and penalties charged in the period; failed ones are owed; "
            + "deposits and refunds are not costs")
    void costsOfThePeriod() {
        companyExists();
        when(payments.findCompanyPayments(null, DEC_1.atStartOfDay(), DEC_2.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(
                        payment(PaymentType.USAGE, "2.00", PaymentStatus.SUCCEEDED),
                        payment(PaymentType.USAGE, "3.00", PaymentStatus.FAILED),
                        payment(PaymentType.OVERTIME, "4.50", PaymentStatus.SUCCEEDED),
                        payment(PaymentType.DEPOSIT, "10.00", PaymentStatus.SUCCEEDED),
                        payment(PaymentType.REFUND, "10.00", PaymentStatus.SUCCEEDED),
                        payment(PaymentType.DEPOSIT, "10.00", PaymentStatus.FAILED)));

        CompanyDashboardResponse.Costs costs = service.dashboard(1L, DEC_1, DEC_2).costs();

        assertThat(costs.usageFees()).isEqualByComparingTo("5.00");
        assertThat(costs.overtimePenalties()).isEqualByComparingTo("4.50");
        assertThat(costs.total()).isEqualByComparingTo("9.50");
        assertThat(costs.owed()).isEqualByComparingTo("3.00");
    }

    @ParameterizedTest(name = "from {0} to {1} is refused")
    @CsvSource({
            "2026-12-02, 2026-12-01",
            "2026-12-01, 2026-12-06",
            "2025-12-04, 2026-12-05"
    })
    void invalidPeriods(LocalDate from, LocalDate to) {
        companyExists();
        assertThatThrownBy(() -> service.dashboard(1L, from, to)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unknownCompany() {
        when(companies.findById(9L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.dashboard(9L, null, null)).isInstanceOf(ResourceNotFoundException.class);
    }
}

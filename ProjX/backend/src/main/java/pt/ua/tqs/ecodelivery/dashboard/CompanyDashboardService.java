package pt.ua.tqs.ecodelivery.dashboard;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse.Availability;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse.Costs;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse.DailyUses;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse.Maintenance;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse.Usage;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse.Utilization;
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

/**
 * US07: fleet utilization, availability, uses per day and maintenance performance for an
 * institutional client. The fleet is shared between clients, so utilization and uses count only the
 * company's sessions, while availability and maintenance describe the whole fleet.
 */
@Service
public class CompanyDashboardService {

    static final int DEFAULT_PERIOD_DAYS = 30;
    static final int MAX_PERIOD_DAYS = 366;

    private final CompanyRepository companies;
    private final BikeRepository bikes;
    private final ReservationRepository reservations;
    private final MaintenanceTicketRepository tickets;
    private final PaymentRepository payments;
    private final ServiceMetrics serviceMetrics;
    private final Clock clock;

    public CompanyDashboardService(CompanyRepository companies, BikeRepository bikes,
                                   ReservationRepository reservations, MaintenanceTicketRepository tickets,
                                   PaymentRepository payments, ServiceMetrics serviceMetrics, Clock clock) {
        this.companies = companies;
        this.bikes = bikes;
        this.reservations = reservations;
        this.tickets = tickets;
        this.payments = payments;
        this.serviceMetrics = serviceMetrics;
        this.clock = clock;
    }

    /**
     * The dashboard for the days {@code from} to {@code to}, both included. Without {@code to} the
     * period ends today; without {@code from} it covers the 30 days up to {@code to}.
     */
    @Transactional(readOnly = true)
    public CompanyDashboardResponse dashboard(Long companyId, LocalDate from, LocalDate to) {
        Company company = companies.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company " + companyId + " not found"));
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        LocalDate last = to != null ? to : today;
        LocalDate first = from != null ? from : last.minusDays(DEFAULT_PERIOD_DAYS - 1L);
        if (first.isAfter(last)) {
            throw new IllegalArgumentException("'from' must not be after 'to'");
        }
        if (last.isAfter(today)) {
            throw new IllegalArgumentException("'to' must not be in the future");
        }
        long days = ChronoUnit.DAYS.between(first, last) + 1;
        if (days > MAX_PERIOD_DAYS) {
            throw new IllegalArgumentException("The period must not exceed " + MAX_PERIOD_DAYS + " days");
        }

        LocalDateTime start = first.atStartOfDay();
        // Today is still running: only the time already gone by can have been used
        LocalDateTime end = last.equals(today) ? now : last.plusDays(1).atStartOfDay();

        List<Reservation> sessions = reservations.findCompanySessions(company.getId(), start, end);
        List<Bike> fleet = bikes.findAll().stream().filter(b -> b.getStatus() != BikeStatus.RETIRED).toList();

        return new CompanyDashboardResponse(company.getId(), company.getName(), first, last,
                utilization(sessions, fleet.size(), start, end),
                availability(fleet),
                usage(sessions, first, days),
                maintenance(tickets.findClosedOrDueBetween(start, end), start, end, now),
                costs(payments.findCompanyPayments(company.getId(), start, end)),
                serviceMetrics.snapshot());
    }

    /** Sessions are clipped to the period; one still in use counts up to its end. */
    private Utilization utilization(List<Reservation> sessions, int fleetSize,
                                           LocalDateTime start, LocalDateTime end) {
        Duration used = Duration.ZERO;
        for (Reservation session : sessions) {
            LocalDateTime begin = session.getActualStart().isBefore(start) ? start : session.getActualStart();
            LocalDateTime finish = session.getActualEnd() == null || session.getActualEnd().isAfter(end)
                    ? end : session.getActualEnd();
            used = used.plus(between(begin, finish));
        }
        double usedHours = hours(used);
        double fleetHours = hours(between(start, end)) * fleetSize;
        return new Utilization(ratio(usedHours, fleetHours), usedHours, fleetHours);
    }

    private static Availability availability(List<Bike> fleet) {
        long inService = fleet.stream()
                .filter(b -> b.isActive() && !b.isFault() && b.getStatus() != BikeStatus.MAINTENANCE)
                .count();
        return new Availability(ratio(inService, fleet.size()), inService, fleet.size());
    }

    private static Usage usage(List<Reservation> sessions, LocalDate first, long days) {
        Map<LocalDate, Long> byDay = sessions.stream()
                .map(s -> s.getActualStart().toLocalDate())
                .filter(day -> !day.isBefore(first))
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        List<DailyUses> perDay = first.datesUntil(first.plusDays(days))
                .map(day -> new DailyUses(day, byDay.getOrDefault(day, 0L)))
                .toList();
        long total = perDay.stream().mapToLong(DailyUses::uses).sum();
        return new Usage(total, (double) total / days, perDay);
    }

    /**
     * Repair time runs from opening to closing, over the tickets closed in the period. For the SLA, a
     * ticket is met if it was closed in the period by its deadline, and breached if its deadline fell
     * in the period and passed without it being closed in time. Tickets still within their deadline
     * are not counted.
     */
    private Maintenance maintenance(List<MaintenanceTicket> found, LocalDateTime start,
                                           LocalDateTime end, LocalDateTime now) {
        List<MaintenanceTicket> repaired = found.stream()
                .filter(t -> within(t.getClosedAt(), start, end))
                .toList();
        Double averageRepairHours = repaired.isEmpty() ? null : repaired.stream()
                .mapToDouble(t -> hours(between(t.getOpenedAt(), t.getClosedAt())))
                .average()
                .orElseThrow();
        long met = repaired.stream().filter(t -> !t.getClosedAt().isAfter(t.getSlaDeadline())).count();
        long breached = found.stream()
                .filter(t -> within(t.getSlaDeadline(), start, end) && t.getSlaDeadline().isBefore(now))
                .filter(t -> t.getClosedAt() == null || t.getClosedAt().isAfter(t.getSlaDeadline()))
                .count();
        return new Maintenance(repaired.size(), averageRepairHours, met, breached, ratio(met, (double) met + breached));
    }

    /** DEC-46: usage fees and penalties, whether paid or failed; the failed ones are still owed. */
    private static Costs costs(List<Payment> found) {
        BigDecimal usageFees = sum(found, p -> p.getType() == PaymentType.USAGE);
        BigDecimal penalties = sum(found, p -> p.getType() == PaymentType.OVERTIME);
        BigDecimal owed = sum(found, p -> (p.getType() == PaymentType.USAGE || p.getType() == PaymentType.OVERTIME)
                && p.getStatus() == PaymentStatus.FAILED);
        return new Costs(usageFees, penalties, usageFees.add(penalties), owed);
    }

    private static BigDecimal sum(List<Payment> found, Predicate<Payment> filter) {
        return found.stream().filter(filter).map(Payment::getAmount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    /** Whether {@code time} falls in the period; the end counts, as it may be this very instant. */
    private static boolean within(LocalDateTime time, LocalDateTime start, LocalDateTime end) {
        return time != null && !time.isBefore(start) && !time.isAfter(end);
    }

    /** Time elapsed between two local times of the platform's zone, which also counts a change of clock. */
    private Duration between(LocalDateTime from, LocalDateTime to) {
        return Duration.between(from.atZone(clock.getZone()), to.atZone(clock.getZone()));
    }

    private static double hours(Duration duration) {
        return duration.toSeconds() / 3600.0;
    }

    private static Double ratio(double part, double whole) {
        return whole == 0 ? null : part / whole;
    }
}

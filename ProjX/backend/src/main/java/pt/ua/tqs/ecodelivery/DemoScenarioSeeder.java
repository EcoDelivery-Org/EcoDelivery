package pt.ua.tqs.ecodelivery;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeEvent;
import pt.ua.tqs.ecodelivery.model.BikeEventType;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.CompanyPolicy;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.DefectCategory;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.model.InventoryAction;
import pt.ua.tqs.ecodelivery.model.InventoryAssetType;
import pt.ua.tqs.ecodelivery.model.InventoryLog;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.model.TicketPriority;
import pt.ua.tqs.ecodelivery.model.TicketStatus;
import pt.ua.tqs.ecodelivery.repository.BikeEventRepository;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CompanyPolicyRepository;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.HubRepository;
import pt.ua.tqs.ecodelivery.repository.InventoryLogRepository;
import pt.ua.tqs.ecodelivery.repository.MaintenanceTicketRepository;
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

/**
 * Builds a lived-in demo scenario on top of the base data of {@link DataSeeder}: more companies,
 * couriers, hubs and bikes, a month of completed trips with their payments, a session in use, a
 * courier blocked by a debt, telemetry alerts, maintenance tickets in every state and the inventory
 * audit trail. Every date is relative to the {@link Clock}, so the dashboards always look current.
 *
 * <p>Runs only once: it does nothing when the base data is missing or reservations already exist.
 * The demo courier {@code ana.silva@ecocargo.pt} is kept free (no active session, no debt) so a
 * reservation can be made live during the demo.
 */
@Component
@ConditionalOnProperty(name = "ecodelivery.seed.demo-scenario", havingValue = "true")
@Order(5)
public class DemoScenarioSeeder implements CommandLineRunner {

    static final String TECHNICIAN = "tecnico@ecodelivery.pt";
    static final String OTHER_TECHNICIAN = "oficina@ecodelivery.pt";
    private static final int HISTORY_DAYS = 28;
    private static final BigDecimal USAGE_RATE_PER_HOUR = new BigDecimal("1.00");

    private static final Logger log = LoggerFactory.getLogger(DemoScenarioSeeder.class);

    private final CompanyRepository companies;
    private final CompanyPolicyRepository policies;
    private final CourierRepository couriers;
    private final HubRepository hubs;
    private final BikeRepository bikes;
    private final ReservationRepository reservations;
    private final PaymentRepository payments;
    private final MaintenanceTicketRepository tickets;
    private final InventoryLogRepository inventoryLogs;
    private final BikeEventRepository bikeEvents;
    private final Clock clock;

    private int referenceCounter;

    @SuppressWarnings("java:S107") // one repository per aggregate the scenario fills
    public DemoScenarioSeeder(CompanyRepository companies, CompanyPolicyRepository policies,
                              CourierRepository couriers, HubRepository hubs, BikeRepository bikes,
                              ReservationRepository reservations, PaymentRepository payments,
                              MaintenanceTicketRepository tickets, InventoryLogRepository inventoryLogs,
                              BikeEventRepository bikeEvents, Clock clock) {
        this.companies = companies;
        this.policies = policies;
        this.couriers = couriers;
        this.hubs = hubs;
        this.bikes = bikes;
        this.reservations = reservations;
        this.payments = payments;
        this.tickets = tickets;
        this.inventoryLogs = inventoryLogs;
        this.bikeEvents = bikeEvents;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (reservations.count() > 0 || tickets.count() > 0) {
            return;
        }
        Optional<Company> ecoCargo = companies.findFirstByNameIgnoreCase("EcoCargo Lda");
        Optional<Hub> aveiro = hubs.findByName("Hub Aveiro Centro");
        Optional<Hub> univ = hubs.findByName("Hub Universidade");
        if (ecoCargo.isEmpty() || aveiro.isEmpty() || univ.isEmpty()) {
            log.info("Demo scenario skipped: base demo data not found");
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime provisionedAt = now.minusDays(HISTORY_DAYS + 5L).withHour(9).withMinute(0).withSecond(0).withNano(0);

        // --- Companies and couriers -------------------------------------------------------------
        Company verde = company("VerdeExpress Unipessoal");
        Company bairro = company("Bairro Logística SA");
        policy(ecoCargo.get(), 240, "10.00", "0.10", now);
        CompanyPolicy verdePolicy = policy(verde, 180, "15.00", "0.15", now);
        verdePolicy.setUsageWindow(LocalTime.of(7, 0), LocalTime.of(21, 0));
        policies.save(verdePolicy);

        Courier ana = couriers.findFirstByEmailIgnoreCase("ana.silva@ecocargo.pt").orElseThrow();
        Courier rui = couriers.findFirstByEmailIgnoreCase("rui.costa@ecocargo.pt").orElseThrow();
        Courier marta = courier("Marta Ferreira", "marta.ferreira@ecocargo.pt", "910000004", ecoCargo.get());
        Courier joao = courier("João Pereira", "joao.pereira@ecocargo.pt", "910000005", ecoCargo.get());
        Courier carla = courier("Carla Sousa", "carla.sousa@verdeexpress.pt", "920000001", verde);
        Courier pedro = courier("Pedro Santos", "pedro.santos@verdeexpress.pt", "920000002", verde);
        Courier ines = courier("Inês Rocha", "ines.rocha@bairrologistica.pt", "930000001", bairro);

        // --- Hubs ---------------------------------------------------------------------------------
        Hub estacao = hub("Hub Estação CP", "Largo da Estação, Aveiro", 40.6437, -8.6400, 12, 60.0, provisionedAt);
        Hub forum = hub("Hub Fórum Aveiro", "Rua Batalhão Caçadores 10, Aveiro", 40.6413, -8.6510, 6, 40.0, provisionedAt);
        Hub gloria = hub("Hub Glória", "Rua de Ílhavo, Aveiro", 40.6372, -8.6455, 8, 50.0, provisionedAt);
        Hub ilhavo = hub("Hub Ílhavo", "Avenida 25 de Abril, Ílhavo", 40.6030, -8.6680, 6, 50.0, provisionedAt);
        for (Hub base : List.of(aveiro.get(), univ.get())) {
            log(provisionedAt, InventoryAssetType.HUB, base.getId(), base.getName(), InventoryAction.PROVISIONED,
                    "Hub provisioned at " + base.getAddress() + " (capacity " + base.getCapacity() + ")");
        }

        // --- Bikes --------------------------------------------------------------------------------
        Instant telemetryAt = now.minusMinutes(3).atZone(clock.getZone()).toInstant();
        List<Bike> baseBikes = new ArrayList<>();
        for (String serial : List.of("EB-0001", "EB-0002", "EB-0003", "EB-0004")) {
            bikes.findBySerialNumber(serial).ifPresent(baseBikes::add);
        }
        for (Bike bike : baseBikes) {
            bike.setLastTelemetryTimestamp(telemetryAt);    // EB-0003 (15 %) shows as a low battery alert
            provisioned(bike, provisionedAt);
        }
        Bike eb05 = bike("EB-0005", "Cargo Pro 200", 120, 88, BikeStatus.AVAILABLE, estacao, telemetryAt, provisionedAt);
        Bike eb06 = bike("EB-0006", "Cargo Pro 200", 120, 71, BikeStatus.IN_USE, null, telemetryAt, provisionedAt);
        Bike eb07 = bike("EB-0007", "Cargo Max 300", 180, 92, BikeStatus.AVAILABLE, estacao, telemetryAt, provisionedAt);
        Bike eb08 = bike("EB-0008", "Cargo Max 300", 180, 54, BikeStatus.AVAILABLE, forum, telemetryAt, provisionedAt);
        Bike eb09 = bike("EB-0009", "Cargo Lite 100", 80, 77, BikeStatus.MAINTENANCE, gloria, telemetryAt, provisionedAt);
        Bike eb10 = bike("EB-0010", "Cargo Lite 100", 80, 100, BikeStatus.MAINTENANCE, estacao, telemetryAt, provisionedAt);
        Bike eb11 = bike("EB-0011", "Cargo Pro 200", 120, 12, BikeStatus.AVAILABLE, gloria, telemetryAt, provisionedAt);
        Bike eb12 = bike("EB-0012", "Cargo Pro 200", 120, 83, BikeStatus.AVAILABLE, ilhavo, telemetryAt, provisionedAt);
        Bike eb13 = bike("EB-0013", "Cargo Lite 100", 80, 66, BikeStatus.AVAILABLE, forum, telemetryAt, provisionedAt);
        Bike eb14 = bike("EB-0014", "Cargo Lite 100", 80, 0, BikeStatus.RETIRED, null, null, provisionedAt);
        eb06.setLocked(false);
        eb09.setFault(true);                                // hardware fault alert
        eb14.setActive(false);
        bikes.saveAll(List.of(eb06, eb09, eb14));
        statusChange(eb14, provisionedAt.plusDays(10), BikeStatus.AVAILABLE, BikeStatus.RETIRED,
                "Frame cracked beyond repair");
        log(provisionedAt.plusDays(10), InventoryAssetType.E_BIKE, eb14.getId(), eb14.getSerialNumber(),
                InventoryAction.DEACTIVATED, "Bike retired from the fleet");
        moved(eb12, provisionedAt.plusDays(3), estacao, ilhavo);

        // --- A month of completed trips -----------------------------------------------------------
        List<Courier> regulars = List.of(ana, rui, marta, joao, carla, pedro, ines);
        List<Bike> fleet = new ArrayList<>(baseBikes.stream()
                .filter(b -> b.getStatus() == BikeStatus.AVAILABLE && b.getBatteryLevel() >= 20).toList());
        fleet.addAll(List.of(eb05, eb06, eb07, eb08, eb12, eb13));
        List<Hub> stations = List.of(aveiro.get(), univ.get(), estacao, forum, gloria, ilhavo);
        int trips = 0;
        for (int daysAgo = HISTORY_DAYS; daysAgo >= 1; daysAgo--) {
            LocalDate day = now.toLocalDate().minusDays(daysAgo);
            int perDay = 2 + (daysAgo % 4);                 // 2 to 5 trips a day
            for (int slot = 0; slot < perDay; slot++) {
                int seed = daysAgo * 7 + slot;
                Courier courier = regulars.get(seed % regulars.size());
                Bike bike = fleet.get((daysAgo * 3 + slot) % fleet.size());
                LocalDateTime start = day.atTime(7 + slot * 3, (seed * 11) % 50);
                Duration planned = Duration.ofMinutes(60 + 30L * (seed % 5));       // 1h to 3h
                Duration used = planned.minusMinutes(5L + seed % 25);
                if (seed % 9 == 0) {
                    used = planned.plusMinutes(8L + seed % 20);   // returned late: overtime penalty
                }
                completedTrip(courier, bike, stations.get(seed % stations.size()),
                        stations.get((seed + 1) % stations.size()), start, planned, used);
                trips++;
            }
            if (daysAgo % 6 == 0) {
                cancelledOrExpired(regulars.get(daysAgo % regulars.size()), fleet.get(daysAgo % fleet.size()),
                        stations.get(daysAgo % stations.size()), day.atTime(20, 0), daysAgo % 12 == 0 ? ReservationStatus.CANCELLED : ReservationStatus.EXPIRED);
            }
        }

        // --- João owes an overtime penalty that the gateway declined: he is blocked (DEC-33) ----
        LocalDateTime lateStart = now.minusDays(2).withHour(20).withMinute(30).withSecond(0).withNano(0);
        Reservation late = completedTrip(joao, eb08, forum, forum, lateStart, Duration.ofHours(1),
                Duration.ofMinutes(60 + 125), false);
        payment(late, PaymentType.OVERTIME, new BigDecimal("12.50"), PaymentStatus.FAILED, late.getActualEnd(),
                "Card declined by issuer");

        // --- Rui is out on a delivery right now --------------------------------------------------
        Reservation current = new Reservation();
        current.setCourier(rui);
        current.setBike(eb06);
        current.setStartHub(aveiro.get());
        current.setPlannedStart(now.minusMinutes(45).withSecond(0).withNano(0));
        current.setPlannedEnd(current.getPlannedStart().plusHours(3));
        current.setActualStart(current.getPlannedStart().plusMinutes(3));
        current.setStatus(ReservationStatus.IN_USE);
        reservations.save(current);
        payment(current, PaymentType.DEPOSIT, new BigDecimal("10.00"), PaymentStatus.SUCCEEDED,
                current.getActualStart(), null);
        statusChange(eb06, current.getActualStart(), BikeStatus.AVAILABLE, BikeStatus.IN_USE,
                "Session started by " + rui.getName());

        // --- Maintenance tickets in every state --------------------------------------------------
        Bike eb04 = baseBikes.stream().filter(b -> "EB-0004".equals(b.getSerialNumber())).findFirst().orElse(null);
        if (eb04 != null) {
            MaintenanceTicket brakes = ticket(eb04, "Rear brake disc worn, squeaks under load", DefectCategory.BRAKES,
                    TicketPriority.HIGH, now.minusHours(2), TECHNICIAN);
            brakes.setStatus(TicketStatus.IN_PROGRESS);
            brakes.setStartedAt(now.minusHours(1));
            tickets.save(brakes);
            statusChange(eb04, now.minusHours(2), BikeStatus.AVAILABLE, BikeStatus.MAINTENANCE, "Sent to maintenance");
        }
        ticket(eb09, "Telemetry reports a motor controller fault (error E07)", DefectCategory.ELECTRONICS,
                TicketPriority.MEDIUM, now.minusMinutes(30), null);
        statusChange(eb09, now.minusMinutes(30), BikeStatus.AVAILABLE, BikeStatus.MAINTENANCE,
                "Hardware fault reported by telemetry");
        ticket(eb10, "Front tyre loses pressure overnight", DefectCategory.TIRES, TicketPriority.LOW,
                now.minusHours(20), TECHNICIAN);
        statusChange(eb10, now.minusHours(20), BikeStatus.AVAILABLE, BikeStatus.MAINTENANCE, "Sent to maintenance");
        closedTicket(eb05, "Battery not charging past 80 %", DefectCategory.BATTERY, TicketPriority.HIGH,
                now.minusDays(20), Duration.ofHours(3), "Battery management board replaced", "BMS board");
        closedTicket(eb07, "Chain slipping on hills", DefectCategory.OTHER, TicketPriority.MEDIUM,
                now.minusDays(15), Duration.ofHours(18), "Chain and rear sprocket replaced", "Chain, sprocket");
        closedTicket(eb13, "GPS position frozen", DefectCategory.SENSOR, TicketPriority.MEDIUM,
                now.minusDays(9), Duration.ofHours(30), "GPS module reseated and firmware updated", null);
        closedTicket(eb12, "Cargo box hinge loose", DefectCategory.FRAME, TicketPriority.LOW,
                now.minusDays(5), Duration.ofHours(26), "Hinge bolts tightened", "Hinge bolts");
        closedTicket(eb08, "Brake lever bent after a fall", DefectCategory.BRAKES, TicketPriority.HIGH,
                now.minusDays(3), Duration.ofHours(6), "Brake lever replaced", "Brake lever");

        log.info("Demo scenario loaded: {} past trips, 1 session in use, 8 maintenance tickets", trips + 1);
    }

    // ---------------------------------------------------------------------------------------------

    private Company company(String name) {
        Company company = new Company();
        company.setName(name);
        return companies.save(company);
    }

    private CompanyPolicy policy(Company company, int maxMinutes, String deposit, String overtimeRate,
                                 LocalDateTime now) {
        CompanyPolicy policy = new CompanyPolicy(company);
        policy.setMaxUsageDurationMinutes(maxMinutes);
        policy.setDepositAmount(new BigDecimal(deposit));
        policy.setOvertimeRatePerMinute(new BigDecimal(overtimeRate));
        policy.setMaxActiveReservationsPerCourier(1);
        policy.setUpdatedAt(now.minusDays(HISTORY_DAYS + 2L));
        return policies.save(policy);
    }

    private Courier courier(String name, String email, String phone, Company company) {
        Courier courier = new Courier();
        courier.setName(name);
        courier.setEmail(email);
        courier.setPhone(phone);
        courier.setCompany(company);
        return couriers.save(courier);
    }

    private Hub hub(String name, String address, double lat, double lon, int capacity, double radius,
                    LocalDateTime at) {
        Hub hub = hubs.save(new Hub(name, address, lat, lon, capacity, radius));
        log(at, InventoryAssetType.HUB, hub.getId(), name, InventoryAction.PROVISIONED,
                "Hub provisioned at " + address + " (capacity " + capacity + ")");
        return hub;
    }

    private Bike bike(String serial, String model, double capacity, int battery, BikeStatus status, Hub hub,
                      Instant telemetryAt, LocalDateTime provisionedAt) {
        Bike bike = new Bike(serial, model, capacity, battery, status, true, hub);
        bike.setLastTelemetryTimestamp(telemetryAt);
        bike = bikes.save(bike);
        provisioned(bike, provisionedAt);
        return bike;
    }

    private void provisioned(Bike bike, LocalDateTime at) {
        log(at, InventoryAssetType.E_BIKE, bike.getId(), bike.getSerialNumber(), InventoryAction.PROVISIONED,
                "Bike " + bike.getModel() + " provisioned (" + (int) bike.getCargoCapacityKg() + " kg)");
        event(bike, BikeEventType.PROVISIONED, at, "Provisioned in the fleet");
    }

    private void moved(Bike bike, LocalDateTime at, Hub from, Hub to) {
        log(at, InventoryAssetType.E_BIKE, bike.getId(), bike.getSerialNumber(), InventoryAction.MOVED,
                "Moved from " + from.getName() + " to " + to.getName());
        event(bike, BikeEventType.MOVED, at, from.getName() + " -> " + to.getName());
    }

    private void statusChange(Bike bike, LocalDateTime at, BikeStatus from, BikeStatus to, String reason) {
        log(at, InventoryAssetType.E_BIKE, bike.getId(), bike.getSerialNumber(), InventoryAction.STATUS_CHANGED,
                "Status " + from + " -> " + to + ": " + reason);
        event(bike, BikeEventType.STATUS_CHANGED, at, from + " -> " + to + " (" + reason + ")");
    }

    private void log(LocalDateTime at, InventoryAssetType type, Long id, String identifier, InventoryAction action,
                     String details) {
        inventoryLogs.save(new InventoryLog(at, type, id, identifier, action, details));
    }

    private void event(Bike bike, BikeEventType type, LocalDateTime at, String details) {
        BikeEvent event = new BikeEvent();
        event.setBike(bike);
        event.setType(type);
        event.setTimestamp(at);
        event.setDetails(details);
        bikeEvents.save(event);
    }

    private Reservation completedTrip(Courier courier, Bike bike, Hub from, Hub to, LocalDateTime start,
                                      Duration planned, Duration used) {
        return completedTrip(courier, bike, from, to, start, planned, used, true);
    }

    /** A finished session with what the billing would have recorded: deposit, usage fee, overtime, refund. */
    private Reservation completedTrip(Courier courier, Bike bike, Hub from, Hub to, LocalDateTime start,
                                      Duration planned, Duration used, boolean overtimePaid) {
        Reservation trip = new Reservation();
        trip.setCourier(courier);
        trip.setBike(bike);
        trip.setStartHub(from);
        trip.setEndHub(to);
        trip.setPlannedStart(start);
        trip.setPlannedEnd(start.plus(planned));
        trip.setActualStart(start.plusMinutes(2));
        trip.setActualEnd(trip.getActualStart().plus(used));
        trip.setStatus(ReservationStatus.COMPLETED);
        reservations.save(trip);

        payment(trip, PaymentType.DEPOSIT, new BigDecimal("10.00"), PaymentStatus.SUCCEEDED, trip.getActualStart(), null);
        BigDecimal usageFee = usageFee(used);
        if (usageFee.signum() > 0) {
            payment(trip, PaymentType.USAGE, usageFee, PaymentStatus.SUCCEEDED, trip.getActualEnd(), null);
        }
        Duration overtime = Duration.between(trip.getPlannedEnd().atZone(clock.getZone()),
                trip.getActualEnd().atZone(clock.getZone()));
        if (overtimePaid && overtime.isPositive()) {
            BigDecimal penalty = new BigDecimal("0.10").multiply(BigDecimal.valueOf(overtime.toMinutes()))
                    .setScale(2, RoundingMode.HALF_UP);
            payment(trip, PaymentType.OVERTIME, penalty, PaymentStatus.SUCCEEDED, trip.getActualEnd(), null);
        }
        payment(trip, PaymentType.REFUND, new BigDecimal("10.00"), PaymentStatus.SUCCEEDED, trip.getActualEnd(), null);
        return trip;
    }

    private void cancelledOrExpired(Courier courier, Bike bike, Hub hub, LocalDateTime start,
                                    ReservationStatus status) {
        Reservation reservation = new Reservation();
        reservation.setCourier(courier);
        reservation.setBike(bike);
        reservation.setStartHub(hub);
        reservation.setPlannedStart(start);
        reservation.setPlannedEnd(start.plusHours(1));
        reservation.setStatus(status);
        reservations.save(reservation);
    }

    /** DEC-19: each started hour after the first costs the usage rate. */
    private static BigDecimal usageFee(Duration used) {
        long startedHours = used.minusNanos(1).toHours() + 1;
        return USAGE_RATE_PER_HOUR.multiply(BigDecimal.valueOf(Math.max(0, startedHours - 1)))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private void payment(Reservation reservation, PaymentType type, BigDecimal amount, PaymentStatus status,
                         LocalDateTime at, String failureReason) {
        Payment payment = new Payment();
        payment.setReservation(reservation);
        payment.setCourier(reservation.getCourier());
        payment.setType(type);
        payment.setAmount(amount);
        payment.setStatus(status);
        payment.setGatewayReference(status == PaymentStatus.SUCCEEDED ? String.format("SBX-DEMO-%05d", ++referenceCounter) : null);
        payment.setFailureReason(failureReason);
        payment.setCreatedAt(at);
        payments.save(payment);
    }

    private MaintenanceTicket ticket(Bike bike, String description, DefectCategory category, TicketPriority priority,
                                     LocalDateTime openedAt, String technician) {
        MaintenanceTicket ticket = new MaintenanceTicket();
        ticket.setBike(bike);
        ticket.setDescription(description);
        ticket.setDefectCategory(category);
        ticket.setPriority(priority);
        ticket.setOpenedAt(openedAt);
        ticket.setSlaDeadline(openedAt.plus(sla(priority)));
        ticket.setTechnician(technician);
        ticket.setStatus(technician == null ? TicketStatus.OPEN : TicketStatus.ASSIGNED);
        return tickets.save(ticket);
    }

    /** A ticket that was worked on and closed; one of them (30 h for a 24 h SLA) misses its deadline. */
    private void closedTicket(Bike bike, String description, DefectCategory category, TicketPriority priority,
                              LocalDateTime openedAt, Duration took, String resolution, String parts) {
        MaintenanceTicket ticket = ticket(bike, description, category, priority, openedAt,
                priority == TicketPriority.LOW ? OTHER_TECHNICIAN : TECHNICIAN);
        ticket.setStartedAt(openedAt.plusMinutes(40));
        ticket.setClosedAt(openedAt.plus(took));
        ticket.setResolution(resolution);
        ticket.setPartsReplaced(parts);
        ticket.setStatus(TicketStatus.CLOSED);
        tickets.save(ticket);
        statusChange(bike, openedAt, BikeStatus.AVAILABLE, BikeStatus.MAINTENANCE, description);
        statusChange(bike, ticket.getClosedAt(), BikeStatus.MAINTENANCE, BikeStatus.AVAILABLE, resolution);
    }

    /** Same SLA as ecodelivery.maintenance.sla-hours (high 4 h, medium 24 h, low 72 h). */
    private static Duration sla(TicketPriority priority) {
        return switch (priority) {
            case HIGH -> Duration.ofHours(4);
            case MEDIUM -> Duration.ofHours(24);
            case LOW -> Duration.ofHours(72);
        };
    }
}

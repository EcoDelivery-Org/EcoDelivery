package pt.ua.tqs.ecodelivery.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pt.ua.tqs.ecodelivery.DemoScenarioSeeder;
import pt.ua.tqs.ecodelivery.dashboard.CompanyDashboardService;
import pt.ua.tqs.ecodelivery.dto.CompanyDashboardResponse;
import pt.ua.tqs.ecodelivery.dto.HistoryResponse;
import pt.ua.tqs.ecodelivery.dto.TelemetryAlertResponse;
import pt.ua.tqs.ecodelivery.history.HistoryService;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.model.TicketStatus;
import pt.ua.tqs.ecodelivery.port.GeocodingPort;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.HubRepository;
import pt.ua.tqs.ecodelivery.repository.MaintenanceTicketRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;
import pt.ua.tqs.ecodelivery.service.TelemetryAlertService;

/** The demo scenario loads into an empty database and every demo view has data to show. */
@SpringBootTest(properties = {
        // own database: the seeded rows are committed and must not leak into other tests
        "spring.datasource.url=jdbc:h2:mem:demo-scenario;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;MODE=PostgreSQL",
        "ecodelivery.seed.enabled=true",
        "ecodelivery.seed.demo-scenario=true"
})
@DisplayName("Demo scenario seeder: a month of activity for the demo")
class DemoScenarioSeederIT {

    @MockitoBean
    private GeocodingPort geocoding;

    @Autowired
    private DemoScenarioSeeder seeder;
    @Autowired
    private CompanyRepository companies;
    @Autowired
    private CourierRepository couriers;
    @Autowired
    private HubRepository hubs;
    @Autowired
    private ReservationRepository reservations;
    @Autowired
    private MaintenanceTicketRepository tickets;
    @Autowired
    private TelemetryAlertService alerts;
    @Autowired
    private HistoryService history;
    @Autowired
    private CompanyDashboardService dashboard;

    @Test
    @DisplayName("Seeds companies, hubs, trips, one session in use and tickets in every state")
    void seedsTheScenario() {
        assertThat(companies.count()).isEqualTo(3);
        assertThat(hubs.count()).isEqualTo(6);
        assertThat(reservations.count()).isGreaterThan(60);
        assertThat(reservations.findAll()).filteredOn(r -> r.getStatus() == ReservationStatus.IN_USE).hasSize(1);
        assertThat(tickets.findAll()).extracting(t -> t.getStatus())
                .contains(TicketStatus.OPEN, TicketStatus.ASSIGNED, TicketStatus.IN_PROGRESS, TicketStatus.CLOSED);
    }

    @Test
    @DisplayName("Running it again adds nothing")
    void isIdempotent() {
        long before = reservations.count();

        seeder.run();

        assertThat(reservations.count()).isEqualTo(before);
        assertThat(companies.count()).isEqualTo(3);
    }

    @Test
    @DisplayName("Operators see low battery and hardware fault alerts")
    void raisesTelemetryAlerts() {
        assertThat(alerts.activeAlerts()).extracting(TelemetryAlertResponse::serialNumber, TelemetryAlertResponse::type)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("EB-0003", TelemetryAlertResponse.Type.LOW_BATTERY),
                        org.assertj.core.groups.Tuple.tuple("EB-0011", TelemetryAlertResponse.Type.LOW_BATTERY),
                        org.assertj.core.groups.Tuple.tuple("EB-0009", TelemetryAlertResponse.Type.HARDWARE_FAULT));
    }

    @Test
    @DisplayName("The demo courier is free to reserve, one courier is out and one is blocked by a debt")
    void courierStates() {
        HistoryResponse ana = history.getHistory(courier("ana.silva@ecocargo.pt").getId(), null, null);
        HistoryResponse rui = history.getHistory(courier("rui.costa@ecocargo.pt").getId(), null, null);
        HistoryResponse joao = history.getHistory(courier("joao.pereira@ecocargo.pt").getId(), null, null);

        assertThat(ana.trips()).isNotEmpty();
        assertThat(ana.currentSession()).isNull();
        assertThat(ana.owedLimitReached()).isFalse();
        assertThat(rui.currentSession()).isNotNull();
        assertThat(joao.owedAmount()).isEqualByComparingTo(new BigDecimal("12.50"));
        assertThat(joao.owedLimitReached()).isTrue();
    }

    @Test
    @DisplayName("The company dashboard has usage, costs and maintenance KPIs")
    void companyDashboardHasData() {
        Long ecoCargo = companies.findFirstByNameIgnoreCase("EcoCargo Lda").orElseThrow().getId();

        CompanyDashboardResponse kpis = dashboard.dashboard(ecoCargo, null, null);

        assertThat(kpis.usage().totalUses()).isPositive();
        assertThat(kpis.utilization().usedHours()).isPositive();
        assertThat(kpis.costs().usageFees()).isPositive();
        assertThat(kpis.costs().owed()).isEqualByComparingTo(new BigDecimal("12.50"));
        assertThat(kpis.maintenance().repairedTickets()).isPositive();
        assertThat(kpis.maintenance().slaBreached()).isPositive();
    }

    private Courier courier(String email) {
        return couriers.findFirstByEmailIgnoreCase(email).orElseThrow();
    }
}

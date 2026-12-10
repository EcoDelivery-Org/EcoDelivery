package pt.ua.tqs.ecodelivery.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.assertions.LocatorAssertions;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.SelectOption;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** ECO-51: scenario B, the fleet operator (Sofia) manages the inventory and watches the fleet. */
@DisplayName("Fleet operator web app (ECO-51)")
class OperatorJourneyE2E extends WebUiE2EBase {

    /** The alerts table is refreshed every 10 s. */
    private static final LocatorAssertions.ContainsTextOptions NEXT_REFRESH =
            new LocatorAssertions.ContainsTextOptions().setTimeout(15_000);

    private String operator;

    @BeforeEach
    void operatorAccount() {
        operator = "sofia-" + suffix + "@e2e.test";
        createAccount(operator, "OPERATOR", null, null);
    }

    @Test
    @DisplayName("US01: register a hub and an e-bike, and see both in the lists and in the audit log")
    void registerHubAndBike() {
        String hub = "Hub Rossio " + suffix;
        String serial = "EB-OP-" + suffix;
        login(operator, PASSWORD);

        openMenu("hubs");
        page.locator("#view-hubs").getByRole(AriaRole.BUTTON,
                new Locator.GetByRoleOptions().setName("Novo hub")).click();
        page.locator("#hubName").fill(hub);
        page.locator("#hubAddress").fill("Praça do Rossio, Aveiro");
        page.locator("#hubLat").fill(String.valueOf(LATITUDE));
        page.locator("#hubLon").fill(String.valueOf(LONGITUDE));
        page.locator("#hubCapacity").fill("8");
        page.locator("#createHubForm button[type=submit]").click();
        Locator hubRow = page.locator("#hubsTableBody tr", new Page.LocatorOptions().setHasText(hub));
        assertThat(hubRow).containsText("0 / 8");

        openMenu("bikes");
        page.locator("#view-bikes").getByRole(AriaRole.BUTTON,
                new Locator.GetByRoleOptions().setName("Nova e-bike")).click();
        page.locator("#bikeSerial").fill(serial);
        page.locator("#bikeModel").fill("CargoMax 500");
        page.locator("#bikeBattery").fill("75");
        page.locator("#bikeHub").selectOption(new SelectOption().setLabel(hub + " (0/8)"));
        page.locator("#createBikeForm button[type=submit]").click();
        Locator bikeRow = page.locator("#bikesTableBody tr", new Page.LocatorOptions().setHasText(serial));
        assertThat(bikeRow).containsText("Disponível");
        assertThat(bikeRow).containsText("75%");
        assertThat(bikeRow).containsText(hub);

        openMenu("hubs");
        assertThat(hubRow).containsText("1 / 8");

        // every change to the inventory is audited
        openMenu("logs");
        Locator logs = page.locator("#logsTableBody tr");
        assertThat(logs.filter(new Locator.FilterOptions().setHasText("Hub")).filter(
                new Locator.FilterOptions().setHasText(hub)).filter(
                new Locator.FilterOptions().setHasNotText(serial))).containsText("PROVISIONED");
        assertThat(logs.filter(new Locator.FilterOptions().setHasText(serial))).containsText("PROVISIONED");
    }

    @Test
    @DisplayName("US02: a bike sent to maintenance or deactivated is no longer offered to couriers")
    void statusOverride() {
        String hub = "Hub Estação " + suffix;
        long hubId = createHub(hub);
        String serial = "EB-ST-" + suffix;
        createBike(serial, hubId, 90);
        long company = createCompany("Rapid Parcels " + suffix);
        String courier = "alex-" + suffix + "@e2e.test";
        createAccount(courier, "COURIER", createCourier("Alex Ramos", courier, company), null);

        login(operator, PASSWORD);
        openMenu("bikes");
        Locator bikeRow = page.locator("#bikesTableBody tr", new Page.LocatorOptions().setHasText(serial));
        bikeRow.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Manutenção")).click();
        assertThat(bikeRow.locator(".badge").first()).hasText("Manutenção");
        logout();

        login(courier, PASSWORD);
        assertThat(hubBikesFor(hub)).containsText("Sem e-bikes disponíveis neste hub.");
        logout();

        // back in service, but deactivated: still not offered
        login(operator, PASSWORD);
        openMenu("bikes");
        bikeRow.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Disponibilizar")).click();
        assertThat(bikeRow.locator(".badge").first()).hasText("Disponível");
        bikeRow.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Desativar")).click();
        assertThat(bikeRow).containsText("Inativa");
        openMenu("logs");
        assertThat(page.locator("#logsTableBody tr", new Page.LocatorOptions().setHasText(serial)).first())
                .containsText("DEACTIVATED");
        logout();

        login(courier, PASSWORD);
        assertThat(hubBikesFor(hub)).containsText("Sem e-bikes disponíveis neste hub.");
        logout();

        // reactivated: offered again
        login(operator, PASSWORD);
        openMenu("bikes");
        bikeRow.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Ativar")).click();
        assertThat(bikeRow).not().containsText("Inativa");
        logout();

        login(courier, PASSWORD);
        assertThat(hubBikesFor(hub)).containsText(serial);
    }

    @Test
    @DisplayName("US05: a hardware fault reported by telemetry raises an alert on the operator's dashboard")
    void telemetryFaultAlert() {
        long hubId = createHub("Hub Sensores " + suffix);
        String serial = "EB-TL-" + suffix;
        long bikeId = createBike(serial, hubId, 90);

        login(operator, PASSWORD);
        assertThat(page.locator("#view-overview")).isVisible();
        sendTelemetry(bikeId, hubId, 85, true);

        Locator alert = page.locator("#telemetryAlertsBody tr", new Page.LocatorOptions().setHasText(serial));
        assertThat(alert).containsText("Falha de hardware", NEXT_REFRESH);
        assertThat(alert).containsText("Hub Sensores " + suffix);

        // the alert leads straight to a work order for that bike
        alert.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Abrir ticket")).click();
        assertThat(page.locator("#view-maintenance")).isVisible();
        assertThat(page.locator("#ticketBike")).hasValue(String.valueOf(bikeId));
    }

    @Test
    @DisplayName("US05: a low battery reading raises a battery alert")
    void lowBatteryAlert() {
        long hubId = createHub("Hub Bateria " + suffix);
        String serial = "EB-LB-" + suffix;
        long bikeId = createBike(serial, hubId, 90);

        login(operator, PASSWORD);
        sendTelemetry(bikeId, hubId, 5, false);

        assertThat(page.locator("#telemetryAlertsBody tr", new Page.LocatorOptions().setHasText(serial)))
                .containsText("Bateria baixa", NEXT_REFRESH);
    }

    @Test
    @DisplayName("US06: the dashboard counts follow the fleet and the maintenance queue")
    void fleetDashboard() {
        long hubId = createHub("Hub Painel " + suffix);
        String serial = "EB-DB-" + suffix;
        createBike(serial, hubId, 90);

        login(operator, PASSWORD);
        assertThat(page.locator("#statMaintenanceBikes")).hasText(java.util.regex.Pattern.compile("^\\d+$"));
        int maintenance = number("#statMaintenanceBikes");
        int openTickets = number("#statOpenTickets");

        // a ticket for the bike: one more open ticket in the queue
        openMenu("bikes");
        page.locator("#bikesTableBody tr", new Page.LocatorOptions().setHasText(serial))
                .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Ticket")).click();
        page.locator("#ticketDescription").fill("Corrente solta");
        page.locator("#createTicketForm button[type=submit]").click();
        assertThat(page.locator("#ticketsTableBody tr", new Page.LocatorOptions().setHasText(serial)))
                .containsText("Aberto");

        openMenu("overview");
        assertThat(page.locator("#statOpenTickets")).hasText(String.valueOf(openTickets + 1));
        assertThat(page.locator("#statMaintenanceBikes")).hasText(String.valueOf(maintenance + 1));
        assertThat(page.locator("#dashboardFleetStatus")).hasText("");
    }

    private Locator hubBikesFor(String hub) {
        openMenu("finder");
        page.locator("#searchAddress").fill("Universidade de Aveiro");
        page.locator("#hubSearchForm button[type=submit]").click();
        page.locator("#nearbyHubsTableBody tr", new Page.LocatorOptions().setHasText(hub))
                .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Ver")).click();
        return page.locator("#hubBikesTableBody");
    }

    private int number(String selector) {
        String text = page.locator(selector).textContent().trim();
        assertThat(text).matches("\\d+");
        return Integer.parseInt(text);
    }
}

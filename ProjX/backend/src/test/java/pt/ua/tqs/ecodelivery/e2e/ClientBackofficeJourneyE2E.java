package pt.ua.tqs.ecodelivery.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static io.restassured.RestAssured.given;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import io.restassured.http.ContentType;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * ECO-50: the institutional client's back office, scenario C. The manager (Carlos) sees the costs of
 * the period, his company's couriers with what they owe, their history, and sets the usage
 * restrictions (US13: schedule window and eligible couriers per vehicle type).
 */
@DisplayName("Institutional client back office (ECO-50)")
class ClientBackofficeJourneyE2E extends WebUiE2EBase {

    private static final String MODEL = "CargoMax 500";

    @LocalServerPort
    private int port;

    private String manager;
    private String ana;
    private String bruno;
    private long anaId;
    private long brunoId;
    private String hub;
    private long hubId;
    private String serial;
    private long bikeId;

    @BeforeEach
    void companyWithTwoCouriersAndABike() {
        long company = createCompany("Rapid Parcels " + suffix);
        manager = "carlos-" + suffix + "@e2e.test";
        createAccount(manager, "COMPANY_MANAGER", null, company);
        ana = "ana-" + suffix + "@e2e.test";
        anaId = createCourier("Ana Silva " + suffix, ana, company);
        createAccount(ana, "COURIER", anaId, null);
        bruno = "bruno-" + suffix + "@e2e.test";
        brunoId = createCourier("Bruno Costa " + suffix, bruno, company);
        createAccount(bruno, "COURIER", brunoId, null);

        // another client's courier, who must never appear in this back office
        long other = createCompany("Outra Empresa " + suffix);
        createCourier("Zé Externo " + suffix, "ze-" + suffix + "@e2e.test", other);

        hub = "Hub Cliente " + suffix;
        hubId = createHub(hub);
        serial = "EB-C-" + suffix;
        bikeId = createBike(serial, hubId, 90);
    }

    @Test
    @DisplayName("DEC-44 + DEC-46: the dashboard shows the period's costs and only the company's couriers")
    void costsAndCouriers() {
        login(manager, PASSWORD);
        assertThat(page.locator("#view-client")).isVisible();

        // DEC-46: usage fees, overtime penalties, their total and what is owed
        assertThat(page.locator("#kpiUsageFees")).hasText("0.00 €");
        assertThat(page.locator("#kpiOvertime")).hasText("0.00 €");
        assertThat(page.locator("#kpiCostTotal")).hasText("0.00 €");
        assertThat(page.locator("#kpiOwed")).hasText("0.00 €");

        // DEC-44: the company's couriers, sorted by name, with their contact and owed amount
        Locator rows = page.locator("#clientCouriersBody tr");
        assertThat(rows).hasCount(2);
        assertThat(rows.nth(0)).containsText("Ana Silva " + suffix);
        assertThat(rows.nth(0)).containsText(ana);
        assertThat(rows.nth(0)).containsText("0.00 €");
        assertThat(rows.nth(1)).containsText("Bruno Costa " + suffix);
        assertThat(page.locator("#clientCouriersBody")).not().containsText("Zé Externo");

        // DEC-45: read-only, the manager cannot add or remove couriers here
        assertThat(page.locator("#view-client").getByRole(AriaRole.BUTTON,
                new Locator.GetByRoleOptions().setName("Apagar"))).hasCount(0);
    }

    @Test
    @DisplayName("DEC-43: the manager opens a courier's history and can only pick the company's couriers")
    void courierHistory() {
        completeTrip(anaId);

        login(manager, PASSWORD);
        rowOf("Ana Silva " + suffix).getByRole(AriaRole.BUTTON,
                new Locator.GetByRoleOptions().setName("Histórico")).click();

        assertThat(page.locator("#view-payments")).isVisible();
        assertThat(page.locator("#paymentCourierId")).isVisible();
        assertThat(page.locator("#paymentCourierId")).hasValue(String.valueOf(anaId));
        assertThat(page.locator("#paymentCourierId option")).hasCount(2);
        assertThat(page.locator("#paymentCourierId")).not().containsText("Zé Externo");
        assertThat(page.locator("#historySummary")).containsText("Em dívida: 0.00 €");
        Locator trip = page.locator("#paymentsTableBody tr.trip-row",
                new Page.LocatorOptions().setHasText(serial));
        assertThat(trip).isVisible();
        trip.click();
        assertThat(page.locator("#paymentsTableBody .trip-details").first()).containsText("Caução");

        // another of his couriers, from the same screen
        page.locator("#paymentCourierId").selectOption(String.valueOf(brunoId));
        assertThat(page.locator("#paymentsTableBody")).containsText("Sem viagens neste período.");
    }

    @Test
    @DisplayName("US13 / DEC-48: the manager restricts a vehicle type to one courier and sets a schedule")
    void restrictions() {
        login(manager, PASSWORD);
        page.locator("#kpiRestrictionsBtn").click();
        assertThat(page.locator("#restrictionsDialog")).isVisible();

        page.locator("#resWindowStart").fill("00:00");
        page.locator("#resWindowEnd").fill("23:59");
        Locator type = page.locator(".restriction-type", new Page.LocatorOptions().setHasText(MODEL));
        assertThat(type).isVisible();
        type.getByLabel("Ana Silva " + suffix).check();
        assertThat(type.getByLabel("Bruno Costa " + suffix)).not().isChecked();
        page.locator("#restrictionsForm button[type=submit]").click();
        assertThat(page.locator("#restrictionsDialog")).isHidden();

        // the rules in force are summarised on the panel and kept when the dialog is reopened
        Locator summary = page.locator("#clientRestrictions");
        assertThat(summary).containsText("00:00");
        assertThat(summary).containsText("23:59");
        assertThat(summary).containsText(MODEL);
        assertThat(summary).containsText("Ana Silva " + suffix);
        page.locator("#kpiRestrictionsBtn").click();
        assertThat(type.getByLabel("Ana Silva " + suffix)).isChecked();
        assertThat(page.locator("#resWindowStart")).hasValue("00:00");
        page.locator("#restrictionsDialog").getByRole(AriaRole.BUTTON,
                new Locator.GetByRoleOptions().setName("Cancelar")).click();
        logout();

        // Bruno is not eligible for this type, so the search no longer offers him the bike
        login(bruno, PASSWORD);
        openMenu("finder");
        page.locator("#searchAddress").fill("Universidade de Aveiro");
        page.locator("#hubSearchForm button[type=submit]").click();
        page.locator("#nearbyHubsTableBody tr", new Page.LocatorOptions().setHasText(hub))
                .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Ver")).click();
        assertThat(page.locator("#hubBikesTableBody")).containsText("Sem e-bikes disponíveis neste hub.");
        logout();

        // Ana still is
        login(ana, PASSWORD);
        openMenu("finder");
        page.locator("#searchAddress").fill("Universidade de Aveiro");
        page.locator("#hubSearchForm button[type=submit]").click();
        page.locator("#nearbyHubsTableBody tr", new Page.LocatorOptions().setHasText(hub))
                .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Ver")).click();
        assertThat(page.locator("#hubBikesTableBody")).containsText(serial);
    }

    @Test
    @DisplayName("US13 / DEC-48: removing every rule lets any courier use any vehicle again")
    void clearRestrictions() {
        login(manager, PASSWORD);
        page.locator("#kpiRestrictionsBtn").click();
        page.locator(".restriction-type", new Page.LocatorOptions().setHasText(MODEL))
                .getByLabel("Bruno Costa " + suffix).check();
        page.locator("#restrictionsForm button[type=submit]").click();
        assertThat(page.locator("#clientRestrictions")).containsText("Bruno Costa " + suffix);

        page.locator("#kpiRestrictionsBtn").click();
        page.locator("#restrictionsClear").click();
        assertThat(page.locator("#resWindowStart")).hasValue("");
        page.locator("#restrictionsForm button[type=submit]").click();
        assertThat(page.locator("#clientRestrictions")).containsText("Sem restrições");
    }

    // a finished trip of the courier (immediate use, then docked at the same hub), made through the API
    private void completeTrip(long courierId) {
        given().port(port).header("Authorization", adminToken()).contentType(ContentType.JSON)
                .body(Map.of("courierId", courierId, "bikeId", bikeId))
                .post("/api/reservations/immediate").then().statusCode(201);
        given().port(port).header("Authorization", adminToken()).contentType(ContentType.JSON)
                .body(Map.of("bikeId", bikeId, "batteryLevel", 80))
                .post("/api/hubs/" + hubId + "/docked").then().statusCode(200);
    }

    private Locator rowOf(String text) {
        return page.locator("#clientCouriersBody tr", new Page.LocatorOptions().setHasText(text));
    }
}

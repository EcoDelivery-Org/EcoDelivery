package pt.ua.tqs.ecodelivery.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.options.AriaRole;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** ECO-48: the courier's web app, scenario A (Alex), from login to the charge history. */
@DisplayName("Courier web app (ECO-48)")
class CourierJourneyE2E extends WebUiE2EBase {

    private String email;
    private String serial;
    private String hub;
    private long hubId;

    @BeforeEach
    void courierWithABikeNearby() {
        long company = createCompany("Rapid Parcels " + suffix);
        long courier = createCourier("Alex Ramos", "alex-" + suffix + "@e2e.test", company);
        email = "alex-" + suffix + "@e2e.test";
        createAccount(email, "COURIER", courier, null);
        hub = "Hub Campus " + suffix;
        hubId = createHub(hub);
        serial = "EB-" + suffix;
        createBike(serial, hubId, 90);
    }

    @Test
    @DisplayName("US08-US12, US15: find a bike, reserve it, start, return it and see the deposit in the history")
    void reserveUseAndReturn() {
        login(email, PASSWORD);

        // the courier lands on their own app and sees only their menus
        assertThat(page.getByRole(AriaRole.HEADING, new com.microsoft.playwright.Page.GetByRoleOptions()
                .setName("A minha e-bike"))).isVisible();
        assertThat(page.locator(".nav-item[data-view=hubs]")).isHidden();
        assertThat(page.locator(".nav-item[data-view=users]")).isHidden();
        assertThat(page.locator("#courierRules")).containsText("20%");

        // US08: nearby hubs and the bikes that can be booked there
        openMenu("finder");
        page.locator("#searchAddress").fill("Universidade de Aveiro");
        page.locator("#hubSearchForm button[type=submit]").click();
        page.locator("#nearbyHubsTableBody tr", new com.microsoft.playwright.Page.LocatorOptions().setHasText(hub))
                .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Ver")).click();
        Locator bikeRow = page.locator("#hubBikesTableBody tr",
                new com.microsoft.playwright.Page.LocatorOptions().setHasText(serial));
        assertThat(bikeRow).containsText("90%");

        // US09: the hold, with the time left to start
        bikeRow.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Reservar")).click();
        Locator now = page.locator("#courierCurrent");
        assertThat(now).containsText("Reservada");
        assertThat(now).containsText(serial);
        assertThat(page.locator("#holdCountdown")).hasText(Pattern.compile("^1?\\d:\\d\\d$"));
        assertThat(now).containsText("caução de 10.00 €");

        // US10 + US15: start at the hub, after the deposit warning
        now.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Iniciar utilização")).click();
        assertThat(page.locator("#confirmMessage")).containsText("caução");
        page.locator("#confirmOk").click();
        assertThat(now).containsText("Em utilização");

        // US11: return at an authorised hub
        now.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Devolver num hub")).click();
        page.locator("#returnHub").selectOption(String.valueOf(hubId));
        page.locator("#returnForm button[type=submit]").click();
        assertThat(now).containsText("Não tem nenhuma reserva");

        // US12 + US15: the trip and its charges, including the deposit
        openMenu("payments");
        Locator trip = page.locator("#paymentsTableBody tr.trip-row",
                new com.microsoft.playwright.Page.LocatorOptions().setHasText(serial));
        assertThat(trip).isVisible();
        trip.click();
        assertThat(page.locator("#paymentsTableBody .trip-details").first()).containsText("Caução");
    }

    @Test
    @DisplayName("US14: a courier cannot open another role's screen by typing its address")
    void otherRolesScreensFallBackToTheCourierHome() {
        login(email, PASSWORD);
        assertThat(page.locator("#view-courier")).isVisible();

        page.navigate(baseUrl() + "#users");
        assertThat(page.locator("#view-courier")).isVisible();
        assertThat(page.locator("#view-users")).isHidden();
    }
}

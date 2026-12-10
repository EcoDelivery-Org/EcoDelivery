package pt.ua.tqs.ecodelivery.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.Download;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.nio.file.Files;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** ECO-51: scenario A (Alex) beyond the happy path of ECO-48: cancelling, returning and the history. */
@DisplayName("Courier reservations, returns and history (ECO-51)")
class CourierHistoryJourneyE2E extends WebUiE2EBase {

    private String email;
    private long courierId;
    private String hub;
    private long hubId;
    private String serial;
    private long bikeId;

    @BeforeEach
    void courierWithABike() {
        long company = createCompany("Rapid Parcels " + suffix);
        email = "alex-" + suffix + "@e2e.test";
        courierId = createCourier("Alex Ramos", email, company);
        createAccount(email, "COURIER", courierId, null);
        hub = "Hub Avenida " + suffix;
        hubId = createHub(hub);
        serial = "EB-H-" + suffix;
        bikeId = createBike(serial, hubId, 90);
    }

    @Test
    @DisplayName("US09: cancelling a reservation frees the bike for other couriers")
    void cancelReservation() {
        login(email, PASSWORD);
        hubBikes().locator("tr", new Locator.LocatorOptions().setHasText(serial))
                .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Reservar")).click();
        Locator now = page.locator("#courierCurrent");
        assertThat(now).containsText("Reservada");

        now.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Cancelar reserva")).click();
        page.locator("#confirmOk").click();
        assertThat(now).containsText("Não tem nenhuma reserva");
        assertThat(page.locator("#courierReservationsBody tr").first()).containsText("Cancelada");

        // the bike is offered again
        assertThat(hubBikes()).containsText(serial);
    }

    @Test
    @DisplayName("US11: after the return the session is closed and the bike is back at the hub")
    void returnClosesTheSession() {
        login(email, PASSWORD);
        hubBikes().locator("tr", new Locator.LocatorOptions().setHasText(serial))
                .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Reservar")).click();
        Locator now = page.locator("#courierCurrent");
        now.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Iniciar utilização")).click();
        page.locator("#confirmOk").click();
        assertThat(now).containsText("Em utilização");
        assertThat(hubBikes()).not().containsText(serial);

        openMenu("courier");
        now.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Devolver num hub")).click();
        page.locator("#returnHub").selectOption(String.valueOf(hubId));
        page.locator("#returnForm button[type=submit]").click();
        assertThat(now).containsText("Não tem nenhuma reserva");
        assertThat(page.locator("#courierReservationsBody tr").first()).containsText("Concluída");
        assertThat(hubBikes()).containsText(serial);
    }

    @Test
    @DisplayName("US12: filter the history by date, open a trip's charges and export it")
    void historyFilterAndExport() throws Exception {
        completeTrip(courierId, bikeId, hubId);

        login(email, PASSWORD);
        openMenu("payments");
        assertThat(page.locator("#paymentCourierId")).isHidden();
        assertThat(page.locator("#historySummary")).containsText("Em dívida: 0.00 €");
        assertThat(page.locator("#historySummary")).containsText("1 viagem(ns)");
        Locator trip = page.locator("#paymentsTableBody tr.trip-row", new Page.LocatorOptions().setHasText(serial));
        trip.click();
        Locator charges = page.locator("#paymentsTableBody .trip-details").first();
        assertThat(charges).isVisible();
        assertThat(charges).containsText("Caução");

        // only today
        page.locator("#historyToday").click();
        String today = LocalDate.now().toString();
        assertThat(page.locator("#historySummary")).containsText("Período: " + today + " a " + today);
        assertThat(trip).isVisible();

        // a past period has no trips
        page.locator("#historyFrom").fill("2026-01-01");
        page.locator("#historyTo").fill("2026-01-31");
        page.locator("#historyFilterForm button[type=submit]").click();
        assertThat(page.locator("#paymentsTableBody")).containsText("Sem viagens neste período.");

        // back to the default range, then export it
        page.locator("#historyClear").click();
        assertThat(trip).isVisible();
        Download csv = page.waitForDownload(() -> page.locator("[data-export=csv]").click());
        assertThat(csv.suggestedFilename()).startsWith("history-" + courierId).endsWith(".csv");
        assertThat(Files.readString(csv.path())).contains(serial);
        Download pdf = page.waitForDownload(() -> page.locator("[data-export=pdf]").click());
        assertThat(pdf.suggestedFilename()).endsWith(".pdf");
        assertThat(Files.readAllBytes(pdf.path())).startsWith("%PDF".getBytes());
    }

    private Locator hubBikes() {
        openMenu("finder");
        page.locator("#searchAddress").fill("Universidade de Aveiro");
        page.locator("#hubSearchForm button[type=submit]").click();
        page.locator("#nearbyHubsTableBody tr", new Page.LocatorOptions().setHasText(hub))
                .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Ver")).click();
        return page.locator("#hubBikesTableBody");
    }
}

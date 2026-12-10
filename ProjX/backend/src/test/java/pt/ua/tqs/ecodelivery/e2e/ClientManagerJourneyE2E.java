package pt.ua.tqs.ecodelivery.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** ECO-51: scenario C, the institutional client's manager (Carlos) follows the service he pays for. */
@DisplayName("Institutional client web app (ECO-51)")
class ClientManagerJourneyE2E extends WebUiE2EBase {

    private String manager;
    private String courier;
    private long courierId;
    private long bikeId;
    private long hubId;

    @BeforeEach
    void companyWithACourierAndABike() {
        long company = createCompany("Logística Norte " + suffix);
        manager = "carlos-" + suffix + "@e2e.test";
        createAccount(manager, "COMPANY_MANAGER", null, company);
        courier = "rita-" + suffix + "@e2e.test";
        courierId = createCourier("Rita Neves", courier, company);
        createAccount(courier, "COURIER", courierId, null);
        hubId = createHub("Hub Norte " + suffix);
        bikeId = createBike("EB-KPI-" + suffix, hubId, 95);
    }

    @Test
    @DisplayName("US07: the manager sees his company's usage of the fleet for the chosen period")
    void kpisForThePeriod() {
        completeTrip(courierId, bikeId, hubId);
        String today = LocalDate.now().toString();

        login(manager, PASSWORD);
        assertThat(page.locator("#view-client")).isVisible();
        assertThat(page.locator("#kpiStatus")).containsText("Período:");
        assertThat(page.locator("#kpiUses")).hasText("1");
        assertThat(page.locator("#kpiAvailability")).hasText(java.util.regex.Pattern.compile("%$"));
        assertThat(page.locator("#kpiSla")).not().isEmpty();
        assertThat(page.locator("#kpiPerDayBody tr").first()).containsText(today);

        // a period without trips
        page.locator("#kpiFrom").fill("2026-01-01");
        page.locator("#kpiTo").fill("2026-01-07");
        page.locator("#kpiFilterForm button[type=submit]").click();
        assertThat(page.locator("#kpiStatus")).hasText("Período: 2026-01-01 a 2026-01-07");
        assertThat(page.locator("#kpiUses")).hasText("0");
    }

    @Test
    @DisplayName("US14: the manager cannot open the operator's or the administrator's screens")
    void roleIsolation() {
        login(manager, PASSWORD);
        assertThat(page.locator(".nav-item[data-view=hubs]")).isHidden();
        assertThat(page.locator(".nav-item[data-view=users]")).isHidden();
        assertThat(page.locator("#kpiCompany")).isHidden();

        for (String view : new String[] {"hubs", "bikes", "users", "maintenance", "logs", "overview"}) {
            page.navigate(baseUrl() + "#" + view);
            assertThat(page.locator("#view-client")).isVisible();
            assertThat(page.locator("#view-" + view)).isHidden();
        }
    }

    @Test
    @DisplayName("US13: the manager shortens the maximum use and his courier sees the new limit")
    void usagePolicy() {
        login(manager, PASSWORD);
        page.locator("#kpiPolicyBtn").click();
        assertThat(page.locator("#companyPolicyDialog")).isVisible();
        assertThat(page.locator("#cpDurationCurrent")).containsText("padrão da plataforma");
        page.locator("#cpDuration").fill("45");
        page.locator("#companyPolicyForm button[type=submit]").click();
        assertThat(page.locator("#companyPolicyDialog")).isHidden();

        page.locator("#kpiPolicyBtn").click();
        assertThat(page.locator("#cpDurationCurrent")).hasText("Em vigor: 45 min (valor da empresa)");
        page.locator("#companyPolicyDialog [data-close=companyPolicyDialog]").click();
        logout();

        login(courier, PASSWORD);
        assertThat(page.locator("#courierRules")).containsText("45 min");
    }
}

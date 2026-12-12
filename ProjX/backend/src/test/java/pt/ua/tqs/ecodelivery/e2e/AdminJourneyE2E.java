package pt.ua.tqs.ecodelivery.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** ECO-49: the administration console (US14, scenario E) and the login itself. */
@DisplayName("Administration console and login (ECO-49)")
class AdminJourneyE2E extends WebUiE2EBase {

    @Test
    @DisplayName("US14: wrong credentials are refused on the login screen")
    void wrongPasswordIsRefused() {
        login(ADMIN_EMAIL, "not-the-password");
        assertThat(page.locator("#loginError")).hasText("Email ou palavra-passe incorretos.");
        assertThat(page.locator("#appView")).isHidden();
    }

    @Test
    @DisplayName("US14 / scenario E: onboard a company manager, then disable the account")
    void onboardAndDisableAccount() {
        long company = createCompany("Logística Norte " + suffix);
        String manager = "carlos-" + suffix + "@e2e.test";

        login(ADMIN_EMAIL, ADMIN_PASSWORD);
        assertThat(page.locator("#userRole")).hasText("Administrador");
        openMenu("users");
        page.locator("#newUserBtn").click();
        page.locator("#userEmailInput").fill(manager);
        page.locator("#userPassword").fill(PASSWORD);
        page.locator("#userRoleInput").selectOption("COMPANY_MANAGER");
        assertThat(page.locator("#userCourierField")).isHidden();
        page.locator("#userCompany").selectOption(String.valueOf(company));
        page.locator("#createUserForm button[type=submit]").click();

        Locator account = page.locator("#usersTableBody tr", new Page.LocatorOptions().setHasText(manager));
        assertThat(account).containsText("Gestor de empresa");
        assertThat(account).containsText("Logística Norte " + suffix);
        assertThat(account).containsText("Ativa");
        logout();

        // the new manager sees only their company's back office
        login(manager, PASSWORD);
        assertThat(page.locator("#view-client")).isVisible();
        assertThat(page.locator("#kpiCompany")).isHidden();
        assertThat(page.locator(".nav-item:not(.hidden)")).hasCount(2);   // client panel and history (DEC-43)
        logout();

        login(ADMIN_EMAIL, ADMIN_PASSWORD);
        openMenu("users");
        account.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Desativar")).click();
        page.locator("#confirmOk").click();
        assertThat(account).containsText("Desativada");
        logout();

        login(manager, PASSWORD);
        assertThat(page.locator("#loginError")).isVisible();
    }
}

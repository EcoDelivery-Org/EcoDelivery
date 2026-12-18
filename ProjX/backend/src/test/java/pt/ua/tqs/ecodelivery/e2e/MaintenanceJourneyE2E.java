package pt.ua.tqs.ecodelivery.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** ECO-49: scenarios B and D, the operator opens and assigns a work order, the technician resolves it. */
@DisplayName("Operator and technician web app (ECO-49)")
class MaintenanceJourneyE2E extends WebUiE2EBase {

    private String operator;
    private String technician;
    private String serial;
    private long bikeId;

    @BeforeEach
    void operatorTechnicianAndABike() {
        operator = "sofia-" + suffix + "@e2e.test";
        technician = "daniel-" + suffix + "@e2e.test";
        createAccount(operator, "OPERATOR", null, null);
        createAccount(technician, "TECHNICIAN", null, null);
        long hub = createHub("Hub Oficina " + suffix);
        serial = "EB-M-" + suffix;
        bikeId = createBike(serial, hub, 80);
    }

    @Test
    @DisplayName("US03 + US04: the operator assigns a ticket and the technician completes it")
    void operatorAssignsTechnicianCompletes() {
        login(operator, PASSWORD);
        assertThat(page.locator("#view-overview")).isVisible();
        assertThat(page.locator(".nav-item[data-view=users]")).isHidden();
        assertThat(page.locator(".nav-item[data-view=courier]")).isHidden();

        // US03: work order with defect, SLA and technician (suggested from the technician accounts)
        openMenu("maintenance");
        page.locator("#view-maintenance").getByRole(AriaRole.BUTTON,
                new Locator.GetByRoleOptions().setName("Novo ticket")).click();
        page.locator("#ticketBike").selectOption(String.valueOf(bikeId));
        page.locator("#ticketCategory").selectOption("BRAKES");
        page.locator("#ticketPriority").selectOption("HIGH");
        page.locator("#ticketDescription").fill("Travão traseiro sem força");
        assertThat(page.locator("#technicianOptions option[value='" + technician + "']")).hasCount(1);
        page.locator("#ticketTechnician").fill(technician);
        page.locator("#createTicketForm button[type=submit]").click();
        Locator ticket = page.locator("#ticketsTableBody tr", new Page.LocatorOptions().setHasText(serial));
        assertThat(ticket).containsText("Atribuído");
        logout();

        // US04: the technician sees only their queue, starts and completes the work
        login(technician, PASSWORD);
        assertThat(page.locator("#view-technician")).isVisible();
        assertThat(page.locator("#technicianNameField")).isHidden();
        assertThat(page.locator(".nav-item[data-view=maintenance]")).isHidden();
        Locator task = page.locator("#technicianTableBody tr", new Page.LocatorOptions().setHasText(serial));
        assertThat(task).containsText("Travões");
        task.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Iniciar")).click();
        assertThat(task).containsText("Em curso");
        task.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Concluir")).click();
        page.locator("#completeResolution").fill("Pastilhas substituídas");
        page.locator("#completeForm button[value=ok]").click();
        assertThat(page.locator("#toast")).containsText("voltou a estar disponível");
        assertThat(page.locator("#technicianTableBody")).containsText("Sem tarefas atribuídas");
    }

    @Test
    @DisplayName("US03: the operator closes a ticket with a resolution")
    void operatorClosesTicket() {
        login(operator, PASSWORD);
        openMenu("maintenance");
        page.locator("#view-maintenance").getByRole(AriaRole.BUTTON,
                new Locator.GetByRoleOptions().setName("Novo ticket")).click();
        page.locator("#ticketBike").selectOption(String.valueOf(bikeId));
        page.locator("#ticketDescription").fill("Sensor com leituras erradas");
        page.locator("#createTicketForm button[type=submit]").click();
        Locator ticket = page.locator("#ticketsTableBody tr", new Page.LocatorOptions().setHasText(serial));
        assertThat(ticket).containsText("Aberto");

        ticket.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Fechar")).click();
        page.locator("#promptInput").fill("Falso alarme, sensor reiniciado");
        page.locator("#promptDialog button[value=ok]").click();
        assertThat(ticket).containsText("Fechado");
    }
}

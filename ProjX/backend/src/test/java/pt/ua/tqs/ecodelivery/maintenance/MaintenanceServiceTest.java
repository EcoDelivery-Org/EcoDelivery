package pt.ua.tqs.ecodelivery.maintenance;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pt.ua.tqs.ecodelivery.dto.TicketRequest;
import pt.ua.tqs.ecodelivery.exception.BusinessRuleException;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.DefectCategory;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;
import pt.ua.tqs.ecodelivery.model.TicketPriority;
import pt.ua.tqs.ecodelivery.model.TicketStatus;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.repository.MaintenanceTicketRepository;
import pt.ua.tqs.ecodelivery.dto.TicketCompletionRequest;
import pt.ua.tqs.ecodelivery.service.BikeService;

import pt.ua.tqs.ecodelivery.dto.BikeUpdateRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MaintenanceServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 20, 10, 0);

    @Mock
    private MaintenanceTicketRepository ticketRepository;

    @Mock
    private BikeService bikeService;

    private MaintenanceService service;
    private Bike bike;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-20T10:00:00Z"), ZoneId.of("UTC"));
        PolicyService policy = new PolicyService(20, Duration.ofHours(4), BigDecimal.TEN, new BigDecimal("0.10"), 1, Duration.ofMinutes(15));
        service = new MaintenanceService(ticketRepository, bikeService, policy, clock);
        bike = new Bike("EB-1", "Cargo", 60, 80, BikeStatus.AVAILABLE, true, null);
        bike.setId(1L);
    }

    private void stubSave() {
        when(ticketRepository.save(any(MaintenanceTicket.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("US03: opening a ticket records category, SLA deadline and sends the bike to maintenance")
    void openTicketRecordsDefectAndSendsBikeToMaintenance() {
        when(bikeService.getBike(1L)).thenReturn(bike);
        stubSave();

        MaintenanceTicket ticket = service.openTicket(
                new TicketRequest(1L, " Battery swollen ", TicketPriority.HIGH, DefectCategory.BATTERY, null, null));

        assertThat(ticket.getBike()).isSameAs(bike);
        assertThat(ticket.getDescription()).isEqualTo("Battery swollen");
        assertThat(ticket.getDefectCategory()).isEqualTo(DefectCategory.BATTERY);
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.OPEN);
        assertThat(ticket.getOpenedAt()).isEqualTo(NOW);
        assertThat(ticket.getSlaDeadline()).isEqualTo(NOW.plusHours(4));
        assertThat(ticket.getTechnician()).isNull();
        verify(bikeService).changeStatus(1L, BikeStatus.MAINTENANCE);
    }

    @Test
    void defaultSlaDependsOnPriority() {
        when(bikeService.getBike(1L)).thenReturn(bike);
        stubSave();

        assertThat(service.openTicket(new TicketRequest(1L, "x", TicketPriority.MEDIUM, null, null, null))
                .getSlaDeadline()).isEqualTo(NOW.plusHours(24));
        assertThat(service.openTicket(new TicketRequest(1L, "x", TicketPriority.LOW, null, null, null))
                .getSlaDeadline()).isEqualTo(NOW.plusHours(72));
    }

    @Test
    void explicitTargetResolutionOverridesPriorityDefault() {
        when(bikeService.getBike(1L)).thenReturn(bike);
        stubSave();

        MaintenanceTicket ticket = service.openTicket(
                new TicketRequest(1L, "x", TicketPriority.LOW, DefectCategory.TIRES, 6, null));

        assertThat(ticket.getSlaDeadline()).isEqualTo(NOW.plusHours(6));
    }

    @Test
    void missingCategoryDefaultsToOther() {
        when(bikeService.getBike(1L)).thenReturn(bike);
        stubSave();

        assertThat(service.openTicket(new TicketRequest(1L, "x", TicketPriority.LOW, null, null, null))
                .getDefectCategory()).isEqualTo(DefectCategory.OTHER);
    }

    @Test
    @DisplayName("US03: a technician given at creation assigns the ticket immediately")
    void openTicketWithTechnicianIsAssigned() {
        when(bikeService.getBike(1L)).thenReturn(bike);
        stubSave();

        MaintenanceTicket ticket = service.openTicket(
                new TicketRequest(1L, "x", TicketPriority.HIGH, DefectCategory.SENSOR, null, " daniel "));

        assertThat(ticket.getTechnician()).isEqualTo("daniel");
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.ASSIGNED);
    }

    @Test
    void openTicketRejectsInvalidInput() {
        assertThatThrownBy(() -> service.openTicket(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.openTicket(new TicketRequest(null, "x", TicketPriority.LOW, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.openTicket(new TicketRequest(1L, " ", TicketPriority.LOW, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.openTicket(new TicketRequest(1L, "x", null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.openTicket(new TicketRequest(1L, "x", TicketPriority.LOW, null, 0, null)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(ticketRepository, never()).save(any());
    }

    @Test
    void openTicketForUnknownBikeFails() {
        when(bikeService.getBike(9L)).thenThrow(new ResourceNotFoundException("Bike not found with id: 9"));

        assertThatThrownBy(() -> service.openTicket(new TicketRequest(9L, "x", TicketPriority.LOW, null, null, null)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(ticketRepository, never()).save(any());
    }

    @Test
    void openTicketForRetiredBikeFails() {
        bike.setStatus(BikeStatus.RETIRED);
        when(bikeService.getBike(1L)).thenReturn(bike);

        assertThatThrownBy(() -> service.openTicket(new TicketRequest(1L, "x", TicketPriority.LOW, null, null, null)))
                .isInstanceOf(BusinessRuleException.class);
        verify(bikeService, never()).changeStatus(any(), any());
        verify(ticketRepository, never()).save(any());
    }

    @Test
    @DisplayName("US03: assigning a technician moves the ticket to ASSIGNED")
    void assignTechnicianSetsTechnicianAndStatus() {
        MaintenanceTicket ticket = new MaintenanceTicket();
        ticket.setStatus(TicketStatus.OPEN);
        when(ticketRepository.findById(5L)).thenReturn(Optional.of(ticket));
        stubSave();

        MaintenanceTicket result = service.assignTechnician(5L, " daniel ");

        assertThat(result.getTechnician()).isEqualTo("daniel");
        assertThat(result.getStatus()).isEqualTo(TicketStatus.ASSIGNED);
    }

    @Test
    void assignTechnicianCanReassign() {
        MaintenanceTicket ticket = new MaintenanceTicket();
        ticket.setStatus(TicketStatus.ASSIGNED);
        ticket.setTechnician("ana");
        when(ticketRepository.findById(5L)).thenReturn(Optional.of(ticket));
        stubSave();

        assertThat(service.assignTechnician(5L, "daniel").getTechnician()).isEqualTo("daniel");
    }

    @Test
    void assignTechnicianRejectsClosedBlankAndUnknown() {
        MaintenanceTicket closed = new MaintenanceTicket();
        closed.setStatus(TicketStatus.CLOSED);
        when(ticketRepository.findById(5L)).thenReturn(Optional.of(closed));
        when(ticketRepository.findById(6L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.assignTechnician(5L, "daniel")).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.assignTechnician(5L, " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.assignTechnician(6L, "daniel")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void findTicketsPicksTheRightQuery() {
        List<MaintenanceTicket> list = List.of(new MaintenanceTicket());
        when(ticketRepository.findByTechnicianAndStatusOrderBySlaDeadlineAsc("d", TicketStatus.ASSIGNED)).thenReturn(list);
        when(ticketRepository.findByTechnicianOrderBySlaDeadlineAsc("d")).thenReturn(list);
        when(ticketRepository.findByStatusOrderByOpenedAtDesc(TicketStatus.OPEN)).thenReturn(list);
        when(ticketRepository.findAllByOrderByOpenedAtDesc()).thenReturn(list);

        assertThat(service.findTickets(TicketStatus.ASSIGNED, "d")).isSameAs(list);
        assertThat(service.findTickets(null, "d")).isSameAs(list);
        assertThat(service.findTickets(TicketStatus.OPEN, null)).isSameAs(list);
        assertThat(service.findTickets(null, " ")).isSameAs(list);
    }

    @Test
    void slaBreachesAreOpenTicketsPastDeadline() {
        MaintenanceTicket late = new MaintenanceTicket();
        late.setSlaDeadline(NOW.minusHours(1));
        MaintenanceTicket onTime = new MaintenanceTicket();
        onTime.setSlaDeadline(NOW.plusHours(1));
        MaintenanceTicket withoutDeadline = new MaintenanceTicket();
        when(ticketRepository.findByStatusNotOrderBySlaDeadlineAsc(TicketStatus.CLOSED))
                .thenReturn(List.of(late, onTime, withoutDeadline));

        assertThat(service.findSlaBreaches()).containsExactly(late);
        assertThat(service.findOpenTickets()).hasSize(3);
    }

    // ---------------- US04: ticket execution ----------------

    private MaintenanceTicket assignedTicket(String technician) {
        MaintenanceTicket t = new MaintenanceTicket();
        t.setBike(bike);
        t.setStatus(TicketStatus.ASSIGNED);
        t.setTechnician(technician);
        when(ticketRepository.findById(9L)).thenReturn(Optional.of(t));
        return t;
    }

    private void stubBikeInMaintenance() {
        bike.setStatus(BikeStatus.MAINTENANCE);
        when(bikeService.getBike(1L)).thenReturn(bike);
        when(ticketRepository.save(any(MaintenanceTicket.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("US04: technician starts work -> IN_PROGRESS with start timestamp")
    void startWorkMovesTicketInProgress() {
        MaintenanceTicket t = assignedTicket("Daniel");
        when(ticketRepository.save(any(MaintenanceTicket.class))).thenAnswer(inv -> inv.getArgument(0));

        MaintenanceTicket started = service.startWork(9L, " daniel ");

        assertThat(started.getStatus()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(started.getStartedAt()).isEqualTo(NOW);
        assertThat(started).isSameAs(t);
    }

    @Test
    void startWorkRejectsWrongTechnicianClosedInProgressAndBlank() {
        assignedTicket("Daniel");
        MaintenanceTicket closed = new MaintenanceTicket();
        closed.setStatus(TicketStatus.CLOSED);
        when(ticketRepository.findById(10L)).thenReturn(Optional.of(closed));
        MaintenanceTicket running = new MaintenanceTicket();
        running.setStatus(TicketStatus.IN_PROGRESS);
        when(ticketRepository.findById(11L)).thenReturn(Optional.of(running));

        assertThatThrownBy(() -> service.startWork(9L, "Rui")).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.startWork(10L, "Daniel")).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.startWork(11L, "Daniel")).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.startWork(9L, " ")).isInstanceOf(IllegalArgumentException.class);
        verify(ticketRepository, never()).save(any());
    }

    @Test
    @DisplayName("US04/BR6: completing a ticket with no blockers returns the bike to AVAILABLE")
    void completeReturnsBikeToService() {
        MaintenanceTicket t = assignedTicket("Daniel");
        stubBikeInMaintenance();
        when(ticketRepository.existsByBikeIdAndStatusNot(1L, TicketStatus.CLOSED)).thenReturn(false);
        when(bikeService.changeStatus(1L, BikeStatus.AVAILABLE)).thenAnswer(inv -> {
            bike.setStatus(BikeStatus.AVAILABLE);
            return bike;
        });

        TicketCompletion result = service.completeTicket(9L,
                new TicketCompletionRequest("daniel", " Replaced battery ", " battery pack ", null, null));

        assertThat(result.returnedToService()).isTrue();
        assertThat(result.blockers()).isEmpty();
        assertThat(result.bike().getStatus()).isEqualTo(BikeStatus.AVAILABLE);
        assertThat(t.getStatus()).isEqualTo(TicketStatus.CLOSED);
        assertThat(t.getResolution()).isEqualTo("Replaced battery");
        assertThat(t.getPartsReplaced()).isEqualTo("battery pack");
        assertThat(t.getClosedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("US04: measured battery and cleared fault are recorded on the bike")
    void completeRecordsBatteryAndClearsFault() {
        assignedTicket("Daniel");
        stubBikeInMaintenance();
        bike.setBatteryLevel(5);
        bike.setFault(true);
        when(bikeService.updateBike(eq(1L), any(BikeUpdateRequest.class))).thenAnswer(inv -> {
            bike.setBatteryLevel(95);
            return bike;
        });
        when(bikeService.clearFault(1L)).thenAnswer(inv -> {
            bike.setFault(false);
            return bike;
        });
        when(bikeService.changeStatus(1L, BikeStatus.AVAILABLE)).thenReturn(bike);

        TicketCompletion result = service.completeTicket(9L,
                new TicketCompletionRequest("Daniel", "Swapped battery", null, 95, true));

        assertThat(result.returnedToService()).isTrue();
        verify(bikeService).updateBike(1L, new BikeUpdateRequest(null, null, 95));
        verify(bikeService).clearFault(1L);
    }

    @Test
    @DisplayName("BR6 boundary: battery 19% blocks return to service, 20% allows it")
    void batteryBoundaryDecidesReturnToService() {
        assignedTicket("Daniel");
        stubBikeInMaintenance();
        bike.setBatteryLevel(19);

        TicketCompletion blocked = service.completeTicket(9L,
                new TicketCompletionRequest("Daniel", "Checked", null, null, null));
        assertThat(blocked.returnedToService()).isFalse();
        assertThat(blocked.blockers()).singleElement().asString().contains("19%");
        verify(bikeService, never()).changeStatus(1L, BikeStatus.AVAILABLE);

        bike.setBatteryLevel(20);
        assertThat(service.returnToServiceBlockers(bike)).isEmpty();
    }

    @Test
    @DisplayName("BR6: fault, deactivation and other open tickets keep the bike in MAINTENANCE")
    void otherBlockersKeepBikeInMaintenance() {
        assignedTicket("Daniel");
        stubBikeInMaintenance();
        bike.setFault(true);
        bike.setActive(false);
        when(ticketRepository.existsByBikeIdAndStatusNot(1L, TicketStatus.CLOSED)).thenReturn(true);

        TicketCompletion result = service.completeTicket(9L,
                new TicketCompletionRequest("Daniel", "Partial fix", null, null, false));

        assertThat(result.returnedToService()).isFalse();
        assertThat(result.blockers()).hasSize(3);
        assertThat(result.bike().getStatus()).isEqualTo(BikeStatus.MAINTENANCE);
        assertThat(result.ticket().getStatus()).isEqualTo(TicketStatus.CLOSED);
        verify(bikeService, never()).changeStatus(1L, BikeStatus.AVAILABLE);
    }

    @Test
    void completeRejectsInvalidRequests() {
        assignedTicket("Daniel");
        MaintenanceTicket closed = new MaintenanceTicket();
        closed.setStatus(TicketStatus.CLOSED);
        when(ticketRepository.findById(10L)).thenReturn(Optional.of(closed));
        when(ticketRepository.findById(11L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.completeTicket(9L, new TicketCompletionRequest("Rui", "x", null, null, null)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.completeTicket(10L, new TicketCompletionRequest("Daniel", "x", null, null, null)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.completeTicket(11L, new TicketCompletionRequest("Daniel", "x", null, null, null)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.completeTicket(9L, new TicketCompletionRequest("Daniel", " ", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.completeTicket(9L, new TicketCompletionRequest("Daniel", "x", null, 101, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.completeTicket(9L, new TicketCompletionRequest(" ", "x", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.completeTicket(9L, null)).isInstanceOf(IllegalArgumentException.class);
        verify(ticketRepository, never()).save(any());
    }

    @Test
    void unassignedTicketIsClaimedByCompletingTechnician() {
        MaintenanceTicket t = assignedTicket(null);
        t.setStatus(TicketStatus.OPEN);
        stubBikeInMaintenance();
        when(bikeService.changeStatus(1L, BikeStatus.AVAILABLE)).thenReturn(bike);

        service.completeTicket(9L, new TicketCompletionRequest(" Rui ", "Fixed", null, null, null));

        assertThat(t.getTechnician()).isEqualTo("Rui");
    }

    @Test
    void closeTicketShortcutStillAppliesBr6() {
        MaintenanceTicket t = assignedTicket("Daniel");
        stubBikeInMaintenance();
        bike.setBatteryLevel(10);

        assertThat(service.closeTicket(9L, "Closed by operator")).isSameAs(t);
        assertThat(t.getStatus()).isEqualTo(TicketStatus.CLOSED);
        verify(bikeService, never()).changeStatus(1L, BikeStatus.AVAILABLE);
    }
}

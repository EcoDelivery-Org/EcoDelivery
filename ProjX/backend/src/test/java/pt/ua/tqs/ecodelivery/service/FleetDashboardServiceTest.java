package pt.ua.tqs.ecodelivery.service;

import java.util.EnumMap;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pt.ua.tqs.ecodelivery.maintenance.MaintenanceService;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;
import pt.ua.tqs.ecodelivery.model.TicketStatus;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.ReservationRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FleetDashboardServiceTest {
    @Mock BikeService bikes;
    @Mock BikeRepository bikeRepository;
    @Mock ReservationRepository reservations;
    @Mock MaintenanceService maintenance;
    @InjectMocks FleetDashboardService dashboard;

    private EnumMap<BikeStatus, Long> counts;

    @BeforeEach
    void setUp() {
        counts = new EnumMap<>(BikeStatus.class);
        for (BikeStatus status : BikeStatus.values()) counts.put(status, 0L);
    }

    @Test
    void emptyDatabaseReturnsZeroMetrics() {
        when(bikes.countByStatus()).thenReturn(counts);
        when(bikes.findBikes(null, BikeStatus.AVAILABLE)).thenReturn(List.of());
        when(maintenance.findOpenTickets()).thenReturn(List.of());

        var result = dashboard.currentStatus();

        assertThat(result.totalVehicles()).isZero();
        assertThat(result.bikesByStatus().values()).containsOnly(0L);
        assertThat(result.inactiveVehicles()).isZero();
        assertThat(result.activeRentals()).isZero();
        assertThat(result.openTickets()).isZero();
        assertThat(result.ticketsByStatus()).containsEntry(TicketStatus.OPEN, 0L)
                .containsEntry(TicketStatus.ASSIGNED, 0L).containsEntry(TicketStatus.IN_PROGRESS, 0L);
        verify(reservations).countByStatus(ReservationStatus.IN_USE);
    }

    @Test
    void lifecycleCountsStaySeparateFromInactiveBookableAndRentalCounts() {
        counts.put(BikeStatus.AVAILABLE, 3L);
        counts.put(BikeStatus.RESERVED, 2L);
        counts.put(BikeStatus.IN_USE, 4L);
        counts.put(BikeStatus.MAINTENANCE, 1L);
        counts.put(BikeStatus.RETIRED, 1L);
        when(bikes.countByStatus()).thenReturn(counts);
        when(bikes.findBikes(null, BikeStatus.AVAILABLE)).thenReturn(List.of(new Bike(), new Bike()));
        when(bikeRepository.countByActiveFalse()).thenReturn(2L);
        when(reservations.countByStatus(ReservationStatus.IN_USE)).thenReturn(3L);
        when(maintenance.findOpenTickets()).thenReturn(List.of(ticket(TicketStatus.OPEN),
                ticket(TicketStatus.ASSIGNED), ticket(TicketStatus.IN_PROGRESS)));

        var result = dashboard.currentStatus();

        assertThat(result.totalVehicles()).isEqualTo(11L);
        assertThat(result.totalVehicles()).isEqualTo(result.bikesByStatus().values().stream().mapToLong(Long::longValue).sum());
        assertThat(result.inactiveVehicles()).isEqualTo(2L);
        assertThat(result.bookableVehicles()).isEqualTo(2L);
        assertThat(result.activeRentals()).isEqualTo(3L);
        assertThat(result.openTickets()).isEqualTo(3L);
        assertThat(result.ticketsByStatus()).containsEntry(TicketStatus.OPEN, 1L)
                .containsEntry(TicketStatus.ASSIGNED, 1L).containsEntry(TicketStatus.IN_PROGRESS, 1L)
                .doesNotContainKey(TicketStatus.CLOSED);
    }

    private MaintenanceTicket ticket(TicketStatus status) {
        MaintenanceTicket ticket = new MaintenanceTicket();
        ticket.setStatus(status);
        return ticket;
    }
}

package pt.ua.tqs.ecodelivery.service;

import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.port.TelemetryIngestionPort.Reading;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.HubRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import pt.ua.tqs.ecodelivery.observability.ServiceMetrics;

@ExtendWith(MockitoExtension.class)
class TelemetryProcessingServiceTest {
    private static final Instant TIME = Instant.parse("2026-11-26T14:00:00Z");
    @Mock BikeRepository bikes;
    @Mock HubRepository hubs;
    private TelemetryProcessingService service;
    private Bike bike;

    @BeforeEach
    void setup() {
        service = new TelemetryProcessingService(bikes, hubs);
        bike = new Bike("EB-1", "Cargo", 40, 50, BikeStatus.RETIRED, false, null);
        bike.setId(1L);
    }

    private Reading reading(int battery, Long hub, boolean locked, boolean fault, Instant time) {
        return new Reading(1L, battery, hub, locked, fault, time);
    }

    @Test
    void updatesAllReportedFieldsWithoutChangingLifecycle() {
        Hub hub = new Hub();
        hub.setId(2L);
        hub.setCapacity(10);
        when(bikes.findByIdForTelemetryUpdate(1L)).thenReturn(Optional.of(bike));
        when(hubs.findById(2L)).thenReturn(Optional.of(hub));
        service.ingest(reading(75, 2L, false, true, TIME));
        assertThat(bike.getBatteryLevel()).isEqualTo(75);
        assertThat(bike.getCurrentHub()).isSameAs(hub);
        assertThat(bike.isLocked()).isFalse();
        assertThat(bike.isFault()).isTrue();
        assertThat(bike.getLastTelemetryTimestamp()).isEqualTo(TIME);
        assertThat(bike.getStatus()).isEqualTo(BikeStatus.RETIRED);
        assertThat(bike.isActive()).isFalse();
        verify(bikes).save(bike);
    }

    @Test
    void BR5_readingThatPlacesTheBikeAtAFullHubKeepsItsPositionButUpdatesTheRest() {
        Hub current = new Hub();
        current.setId(1L);
        bike.setCurrentHub(current);
        Hub full = new Hub();
        full.setId(2L);
        full.setCapacity(3);
        when(bikes.findByIdForTelemetryUpdate(1L)).thenReturn(Optional.of(bike));
        when(hubs.findById(2L)).thenReturn(Optional.of(full));
        when(bikes.countByCurrentHubId(2L)).thenReturn(3L);

        service.ingest(reading(65, 2L, true, false, TIME));

        assertThat(bike.getCurrentHub()).isSameAs(current);
        assertThat(bike.getBatteryLevel()).isEqualTo(65);
        assertThat(bike.getLastTelemetryTimestamp()).isEqualTo(TIME);
        verify(hubs).lockById(2L);
        verify(bikes).save(bike);
    }

    @Test
    void BR5_aBikeAlreadyAtAFullHubStaysThere() {
        Hub full = new Hub();
        full.setId(2L);
        full.setCapacity(3);
        bike.setCurrentHub(full);
        when(bikes.findByIdForTelemetryUpdate(1L)).thenReturn(Optional.of(bike));
        when(hubs.findById(2L)).thenReturn(Optional.of(full));

        service.ingest(reading(65, 2L, true, false, TIME));

        assertThat(bike.getCurrentHub()).isSameAs(full);
        verify(bikes, never()).countByCurrentHubId(2L);
    }

    @Test
    void acceptsBatteryBoundariesAndNullHub() {
        when(bikes.findByIdForTelemetryUpdate(1L)).thenReturn(Optional.of(bike));
        service.ingest(reading(0, null, true, false, TIME));
        assertThat(bike.getBatteryLevel()).isZero();
        service.ingest(reading(100, null, true, false, TIME.plusSeconds(1)));
        assertThat(bike.getBatteryLevel()).isEqualTo(100);
        assertThat(bike.getCurrentHub()).isNull();
    }

    @Test
    void rejectsInvalidBatteryAndRequiredValues() {
        for (Integer battery : new Integer[]{-1, 101, null}) {
            assertThatThrownBy(() -> service.ingest(new Reading(1L, battery, null, true, false, TIME)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> service.ingest(new Reading(1L, 50, null, null, false, TIME)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(bikes, never()).save(bike);
    }

    @Test
    void rejectsUnknownBikeAndHub() {
        when(bikes.findByIdForTelemetryUpdate(1L)).thenReturn(Optional.empty(), Optional.of(bike));
        assertThatThrownBy(() -> service.ingest(reading(60, null, true, false, TIME)))
                .isInstanceOf(ResourceNotFoundException.class);
        when(hubs.findById(2L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.ingest(reading(60, 2L, true, false, TIME)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(bikes, never()).save(bike);
    }

    @Test
    void ignoresOlderAndDuplicateTimestamps() {
        bike.setLastTelemetryTimestamp(TIME);
        when(bikes.findByIdForTelemetryUpdate(1L)).thenReturn(Optional.of(bike));
        service.ingest(reading(10, null, false, true, TIME.minusSeconds(1)));
        service.ingest(reading(10, null, false, true, TIME));
        assertThat(bike.getBatteryLevel()).isEqualTo(50);
        assertThat(bike.isLocked()).isTrue();
        assertThat(bike.isFault()).isFalse();
        verify(bikes, never()).save(bike);
    }

    @ParameterizedTest
    @EnumSource(value = BikeStatus.class, names = {"MAINTENANCE", "RETIRED"})
    void clearingFaultDoesNotReactivateRestrictedBike(BikeStatus status) {
        bike.setStatus(status);
        bike.setActive(false);
        bike.setFault(true);
        bike.setLastTelemetryTimestamp(TIME);
        when(bikes.findByIdForTelemetryUpdate(1L)).thenReturn(Optional.of(bike));
        service.ingest(reading(80, null, true, false, TIME.plusSeconds(1)));
        assertThat(bike.isFault()).isFalse();
        assertThat(bike.getStatus()).isEqualTo(status);
        assertThat(bike.isActive()).isFalse();
    }

    @Test
    void recordsProcessingDurationForSuccessAndErrorsWithoutChangingBehavior() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ServiceMetrics metrics = new ServiceMetrics(registry);
        TelemetryProcessingService instrumented =
                new TelemetryProcessingService(bikes, hubs, metrics, Clock.fixed(TIME.plusSeconds(2), java.time.ZoneOffset.UTC));

        when(bikes.findByIdForTelemetryUpdate(1L)).thenReturn(Optional.of(bike));
        instrumented.ingest(reading(70, null, true, false, TIME));
        instrumented.ingest(reading(70, null, true, false, TIME)); // duplicate timestamp

        when(bikes.findByIdForTelemetryUpdate(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> instrumented.ingest(new Reading(99L, 50, null, true, false, TIME)))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThat(registry.find("ecodelivery.telemetry.processing").tag("outcome", "success").timer().count())
                .isEqualTo(2);
        assertThat(registry.find("ecodelivery.telemetry.processing").tag("outcome", "error").timer().count())
                .isEqualTo(1);
        assertThat(metrics.snapshot().telemetryReadings()).isEqualTo(1);
    }
}

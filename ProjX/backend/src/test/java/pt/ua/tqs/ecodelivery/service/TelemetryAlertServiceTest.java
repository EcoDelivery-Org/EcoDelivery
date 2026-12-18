package pt.ua.tqs.ecodelivery.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pt.ua.tqs.ecodelivery.dto.TelemetryAlertResponse.Type;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TelemetryAlertServiceTest {
    @Mock BikeRepository bikes;
    private TelemetryAlertService service;
    private Bike bike;

    @BeforeEach
    void setup() {
        PolicyService policy = new PolicyService(20, Duration.ofHours(4), BigDecimal.TEN,
                BigDecimal.ONE, 1, Duration.ofMinutes(15));
        service = new TelemetryAlertService(bikes, policy);
        Hub hub = new Hub();
        hub.setId(2L);
        hub.setName("Central");
        bike = new Bike("EB-1", "Cargo", 40, 75, BikeStatus.AVAILABLE, true, hub);
        bike.setId(1L);
        bike.setLastTelemetryTimestamp(Instant.parse("2026-11-26T14:00:00Z"));
    }

    @ParameterizedTest
    @CsvSource({"0, true", "19, true", "20, false", "100, false"})
    void configuredBatteryBoundary(int level, boolean low) {
        bike.setBatteryLevel(level);
        when(bikes.findAll()).thenReturn(List.of(bike));
        var alerts = service.activeAlerts();
        assertThat(alerts.stream().anyMatch(a -> a.type() == Type.LOW_BATTERY)).isEqualTo(low);
        if (low) {
            assertThat(alerts.getFirst().batteryLevel()).isEqualTo(level);
            assertThat(alerts.getFirst().hubName()).isEqualTo("Central");
            assertThat(alerts.getFirst().timestamp()).isEqualTo(bike.getLastTelemetryTimestamp());
        }
    }

    @Test
    void conditionsAreIndependentAndClearOnLatestState() {
        bike.setBatteryLevel(19);
        bike.setFault(true);
        when(bikes.findAll()).thenReturn(List.of(bike));
        assertThat(service.activeAlerts()).extracting(a -> a.type())
                .containsExactly(Type.LOW_BATTERY, Type.HARDWARE_FAULT);
        bike.setBatteryLevel(80);
        assertThat(service.activeAlerts()).extracting(a -> a.type())
                .containsExactly(Type.HARDWARE_FAULT);
        bike.setFault(false);
        assertThat(service.activeAlerts()).isEmpty();
    }

    @Test
    void unreportedBikesDoNotProduceTelemetryAlerts() {
        bike.setBatteryLevel(0);
        bike.setFault(true);
        bike.setLastTelemetryTimestamp(null);
        when(bikes.findAll()).thenReturn(List.of(bike));
        assertThat(service.activeAlerts()).isEmpty();
    }
}

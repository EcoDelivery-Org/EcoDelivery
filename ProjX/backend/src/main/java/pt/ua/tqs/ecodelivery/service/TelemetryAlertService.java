package pt.ua.tqs.ecodelivery.service;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.dto.TelemetryAlertResponse;
import pt.ua.tqs.ecodelivery.dto.TelemetryAlertResponse.Type;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.Hub;
import pt.ua.tqs.ecodelivery.policy.PolicyService;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;

/** Builds the current operator alert view from persisted telemetry state. */
@Service
public class TelemetryAlertService {
    private final BikeRepository bikes;
    private final PolicyService policy;

    public TelemetryAlertService(BikeRepository bikes, PolicyService policy) {
        this.bikes = bikes;
        this.policy = policy;
    }

    @Transactional(readOnly = true)
    public List<TelemetryAlertResponse> activeAlerts() {
        List<TelemetryAlertResponse> alerts = new ArrayList<>();
        for (Bike bike : bikes.findAll()) {
            if (bike.getLastTelemetryTimestamp() == null) {
                continue;
            }
            if (!policy.isBatterySufficient(bike.getBatteryLevel())) {
                alerts.add(toAlert(bike, Type.LOW_BATTERY,
                        "Battery below the configured minimum (" + policy.getMinBatteryLevel() + "%)"));
            }
            if (bike.isFault()) {
                alerts.add(toAlert(bike, Type.HARDWARE_FAULT, "Hardware fault reported by telemetry"));
            }
        }
        return alerts;
    }

    private TelemetryAlertResponse toAlert(Bike bike, Type type, String message) {
        Hub hub = bike.getCurrentHub();
        return new TelemetryAlertResponse(bike.getId(), bike.getSerialNumber(), type,
                bike.getBatteryLevel(), hub == null ? null : hub.getId(),
                hub == null ? null : hub.getName(), bike.getLastTelemetryTimestamp(), message);
    }
}

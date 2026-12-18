package pt.ua.tqs.ecodelivery.model;

import java.time.Instant;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** An electric cargo bike of the fleet. */
@Entity
@Table(name = "e_bikes", indexes = {
        @Index(name = "idx_bike_status", columnList = "status"),
        @Index(name = "idx_bike_hub", columnList = "currentHub_id")
})
public class Bike {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String serialNumber;

    private String model;

    private double cargoCapacityKg;

    private int batteryLevel;

    private boolean locked = true;

    private boolean fault;

    private Instant lastTelemetryTimestamp;

    @Enumerated(EnumType.STRING)
    private BikeStatus status;

    private boolean active;

    /** Optimistic lock: prevents two concurrent reservations from both taking the same bike. */
    @Version
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY)
    private Hub currentHub;

    public Bike() {
        // required by JPA
    }

    public Bike(String serialNumber, String model, double cargoCapacityKg, int batteryLevel,
                BikeStatus status, boolean active, Hub currentHub) {
        this.serialNumber = serialNumber;
        this.model = model;
        this.cargoCapacityKg = cargoCapacityKg;
        this.batteryLevel = batteryLevel;
        this.status = status;
        this.active = active;
        this.currentHub = currentHub;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getSerialNumber() {
        return serialNumber;
    }

    public void setSerialNumber(String serialNumber) {
        this.serialNumber = serialNumber;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public double getCargoCapacityKg() {
        return cargoCapacityKg;
    }

    public void setCargoCapacityKg(double cargoCapacityKg) {
        this.cargoCapacityKg = cargoCapacityKg;
    }

    public int getBatteryLevel() {
        return batteryLevel;
    }

    public void setBatteryLevel(int batteryLevel) {
        this.batteryLevel = batteryLevel;
    }

    public boolean isLocked() {
        return locked;
    }

    public void setLocked(boolean locked) {
        this.locked = locked;
    }

    public boolean isFault() {
        return fault;
    }

    public void setFault(boolean fault) {
        this.fault = fault;
    }

    public Instant getLastTelemetryTimestamp() {
        return lastTelemetryTimestamp;
    }

    public void setLastTelemetryTimestamp(Instant lastTelemetryTimestamp) {
        this.lastTelemetryTimestamp = lastTelemetryTimestamp;
    }

    public BikeStatus getStatus() {
        return status;
    }

    public void setStatus(BikeStatus status) {
        this.status = status;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Hub getCurrentHub() {
        return currentHub;
    }

    public void setCurrentHub(Hub currentHub) {
        this.currentHub = currentHub;
    }
}

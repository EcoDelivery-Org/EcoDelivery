package pt.ua.tqs.ecodelivery.model;

import java.util.Set;
import java.util.HashSet;
import java.time.LocalTime;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * Usage policy set by an institutional client for its couriers (US13). Each value is optional:
 * {@code null} means the platform default (ecodelivery.policy.*) applies.
 */
@Entity
@Table(name = "company_policies")
public class CompanyPolicy {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, unique = true)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Company company;

    private Integer maxUsageDurationMinutes;

    private BigDecimal depositAmount;

    private BigDecimal overtimeRatePerMinute;

    private Integer maxActiveReservationsPerCourier;

    private LocalDateTime updatedAt;

    /** US13: authorized daily schedule; both {@code null} means any time. */
    private LocalTime usageWindowStart;

    private LocalTime usageWindowEnd;

    /** US13: who may use each vehicle type; a type without entries is open to every courier. */
    @ElementCollection
    @CollectionTable(name = "company_vehicle_eligibility", joinColumns = @JoinColumn(name = "policy_id"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Set<VehicleEligibility> vehicleEligibility = new HashSet<>();

    protected CompanyPolicy() {
        // required by JPA
    }

    public CompanyPolicy(Company company) {
        this.company = company;
    }

    public Long getId() {
        return id;
    }

    public Company getCompany() {
        return company;
    }

    public Integer getMaxUsageDurationMinutes() {
        return maxUsageDurationMinutes;
    }

    public void setMaxUsageDurationMinutes(Integer maxUsageDurationMinutes) {
        this.maxUsageDurationMinutes = maxUsageDurationMinutes;
    }

    public BigDecimal getDepositAmount() {
        return depositAmount;
    }

    public void setDepositAmount(BigDecimal depositAmount) {
        this.depositAmount = depositAmount;
    }

    public BigDecimal getOvertimeRatePerMinute() {
        return overtimeRatePerMinute;
    }

    public void setOvertimeRatePerMinute(BigDecimal overtimeRatePerMinute) {
        this.overtimeRatePerMinute = overtimeRatePerMinute;
    }

    public Integer getMaxActiveReservationsPerCourier() {
        return maxActiveReservationsPerCourier;
    }

    public void setMaxActiveReservationsPerCourier(Integer maxActiveReservationsPerCourier) {
        this.maxActiveReservationsPerCourier = maxActiveReservationsPerCourier;
    }

    public LocalTime getUsageWindowStart() {
        return usageWindowStart;
    }

    public LocalTime getUsageWindowEnd() {
        return usageWindowEnd;
    }

    public void setUsageWindow(LocalTime start, LocalTime end) {
        this.usageWindowStart = start;
        this.usageWindowEnd = end;
    }

    public Set<VehicleEligibility> getVehicleEligibility() {
        return vehicleEligibility;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}

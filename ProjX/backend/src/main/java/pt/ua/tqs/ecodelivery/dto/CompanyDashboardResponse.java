package pt.ua.tqs.ecodelivery.dto;

import java.time.LocalDate;
import java.util.List;
import pt.ua.tqs.ecodelivery.observability.ServiceMetrics;

/**
 * US07: KPI and SLA figures for an institutional client. Rates are fractions from 0 to 1;
 * a value is {@code null} when there is nothing to measure it from.
 */
public record CompanyDashboardResponse(
        Long companyId,
        String companyName,
        LocalDate from,
        LocalDate to,
        Utilization utilization,
        Availability availability,
        Usage usage,
        Maintenance maintenance,
        ServiceMetrics.Snapshot serviceMetrics) {

    /** Hours the company's couriers used bikes, out of the hours the fleet offered in the period. */
    public record Utilization(Double rate, double usedHours, double fleetHours) {
    }

    /** Bikes of the shared fleet that are in service right now. */
    public record Availability(Double rate, long vehiclesInService, long fleetSize) {
    }

    /** Sessions the company's couriers started in the period. */
    public record Usage(long totalUses, double averagePerDay, List<DailyUses> perDay) {
    }

    public record DailyUses(LocalDate date, long uses) {
    }

    /** Maintenance of the shared fleet in the period. */
    public record Maintenance(long repairedTickets, Double averageRepairHours, long slaMet, long slaBreached,
                              Double slaComplianceRate) {
    }
}

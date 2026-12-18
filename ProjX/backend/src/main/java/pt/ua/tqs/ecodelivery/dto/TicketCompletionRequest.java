package pt.ua.tqs.ecodelivery.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * Body of a technician's report of a finished intervention (US04).
 *
 * @param technician    technician completing the ticket; must be the assigned one
 * @param resolution    description of the work performed
 * @param partsReplaced optional list of replaced parts
 * @param batteryLevel  optional battery level (%) measured after the intervention
 * @param faultResolved whether the reported fault was cleared on the bike
 */
public record TicketCompletionRequest(
        @NotBlank(message = "Technician is required")
        String technician,

        @NotBlank(message = "Resolution is required")
        String resolution,
        String partsReplaced,

        @Min(value = 0, message = "Battery level must be between 0 and 100")
        @Max(value = 100, message = "Battery level must be between 0 and 100")
        Integer batteryLevel,
        Boolean faultResolved) {
}

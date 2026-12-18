package pt.ua.tqs.ecodelivery.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import pt.ua.tqs.ecodelivery.dto.TripResponse;

/** US 12, DEC-38: the history is exported as CSV or PDF for the chosen date range. */
@DisplayName("HistoryExporter — CSV and PDF export (US 12)")
class HistoryExporterTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 23);
    private static final LocalDate TO = LocalDate.of(2026, 11, 30);

    private final HistoryExporter exporter = new HistoryExporter();

    private static TripResponse trip(BigDecimal penalty) {
        return new TripResponse(1000L, LocalDateTime.of(2026, 11, 30, 7, 30), LocalDateTime.of(2026, 11, 30, 10, 0),
                "2:30", 1L, 2L, "ECO-0100", new BigDecimal("2.00"), penalty, new BigDecimal("2.00"), List.of());
    }

    @Test
    @DisplayName("DEC-38: the CSV has a header and one line per trip, with an empty penalty when there is none")
    void csvHasAHeaderAndOneLinePerTrip() {
        String csv = new String(exporter.toCsv(List.of(trip(null))), StandardCharsets.UTF_8);

        assertEquals(List.of(
                        "trip,start,end,duration,start_hub_id,end_hub_id,vehicle_serial_number,usage_fee,penalty,total",
                        "1000,2026-11-30T07:30,2026-11-30T10:00,2:30,1,2,ECO-0100,2.00,,2.00"),
                csv.lines().toList());
    }

    @Test
    @DisplayName("DEC-38: the PDF export is a PDF document")
    void pdfIsAPdfDocument() {
        byte[] pdf = exporter.toPdf(10L, FROM, TO, List.of(trip(null)));

        assertTrue(new String(pdf, 0, 5, StandardCharsets.US_ASCII).startsWith("%PDF-"), "PDF signature");
    }
}

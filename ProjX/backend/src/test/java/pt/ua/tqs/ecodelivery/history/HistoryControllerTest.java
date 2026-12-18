package pt.ua.tqs.ecodelivery.history;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.tqs.ecodelivery.dto.HistoryResponse;
import pt.ua.tqs.ecodelivery.dto.TripResponse;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HistoryController.class)
@DisplayName("HistoryController — courier usage history and export (US 12)")
class HistoryControllerTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 23);
    private static final LocalDate TO = LocalDate.of(2026, 11, 30);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HistoryService historyService;

    @MockitoBean
    private HistoryExporter historyExporter;

    private static HistoryResponse history() {
        TripResponse trip = new TripResponse(1000L, LocalDateTime.of(2026, 11, 30, 7, 30),
                LocalDateTime.of(2026, 11, 30, 10, 0), "2:30", 1L, 2L, "ECO-0100",
                new BigDecimal("2.00"), null, new BigDecimal("2.00"), List.of());
        return new HistoryResponse(10L, FROM, TO, new BigDecimal("0.00"), false, null, List.of(trip));
    }

    @Test
    @DisplayName("DEC-40: GET /api/couriers/{id}/history?from=&to= returns the trips and the owed amount")
    void history_returnsTrips() throws Exception {
        when(historyService.getHistory(10L, FROM, TO)).thenReturn(history());

        mockMvc.perform(get("/api/couriers/10/history").param("from", "2026-11-23").param("to", "2026-11-30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courierId", is(10)))
                .andExpect(jsonPath("$.owedAmount", is(0.0)))
                .andExpect(jsonPath("$.owedLimitReached", is(false)))
                .andExpect(jsonPath("$.currentSession", nullValue()))
                .andExpect(jsonPath("$.trips", hasSize(1)))
                .andExpect(jsonPath("$.trips[0].duration", is("2:30")))
                .andExpect(jsonPath("$.trips[0].bikeSerialNumber", is("ECO-0100")))
                .andExpect(jsonPath("$.trips[0].startHubId", is(1)))
                .andExpect(jsonPath("$.trips[0].endHubId", is(2)))
                .andExpect(jsonPath("$.trips[0].penalty", nullValue()));
    }

    @Test
    @DisplayName("DEC-41: an invalid range (start after end, or older than 6 months) returns 400 Bad Request")
    void history_invalidRange_returns400() throws Exception {
        when(historyService.getHistory(10L, TO, FROM)).thenThrow(new IllegalArgumentException("from is after to"));

        mockMvc.perform(get("/api/couriers/10/history").param("from", "2026-11-30").param("to", "2026-11-23"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("DEC-35: the history of an unknown courier returns 404 Not Found")
    void history_unknownCourier_returns404() throws Exception {
        when(historyService.getHistory(eq(999L), any(), any()))
                .thenThrow(new ResourceNotFoundException("Courier 999 not found"));

        mockMvc.perform(get("/api/couriers/999/history"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DEC-38: the history is exported as a CSV file for the chosen range")
    void export_csv() throws Exception {
        when(historyService.getHistory(10L, FROM, TO)).thenReturn(history());
        when(historyExporter.toCsv(anyList())).thenReturn("trip,start\n1000,x\n".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(get("/api/couriers/10/history/export")
                        .param("format", "csv").param("from", "2026-11-23").param("to", "2026-11-30"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Content-Disposition", containsString(".csv")))
                .andExpect(content().string("trip,start\n1000,x\n"));
    }

    @Test
    @DisplayName("DEC-38: the history is exported as a PDF file for the chosen range")
    void export_pdf() throws Exception {
        when(historyService.getHistory(10L, FROM, TO)).thenReturn(history());
        when(historyExporter.toPdf(eq(10L), eq(FROM), eq(TO), anyList())).thenReturn("%PDF-1.4".getBytes(StandardCharsets.US_ASCII));

        mockMvc.perform(get("/api/couriers/10/history/export")
                        .param("format", "pdf").param("from", "2026-11-23").param("to", "2026-11-30"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", containsString(".pdf")));
    }

    @Test
    @DisplayName("DEC-38: an export format other than CSV or PDF returns 400 Bad Request")
    void export_unknownFormat_returns400() throws Exception {
        mockMvc.perform(get("/api/couriers/10/history/export")
                        .param("format", "xlsx").param("from", "2026-11-23").param("to", "2026-11-30"))
                .andExpect(status().isBadRequest());
    }
}

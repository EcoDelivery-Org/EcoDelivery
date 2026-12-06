package pt.ua.tqs.ecodelivery.history;

import pt.ua.tqs.ecodelivery.security.AuthenticatedUser;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.dto.HistoryResponse;

/** REST boundary for a courier's usage history and its export (US 12, DEC-40). */
@RestController
@RequestMapping("/api/couriers/{courierId}/history")
public class HistoryController {

    private static final MediaType TEXT_CSV = new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8);

    private final HistoryService historyService;
    private final HistoryExporter historyExporter;

    public HistoryController(HistoryService historyService, HistoryExporter historyExporter) {
        this.historyService = historyService;
        this.historyExporter = historyExporter;
    }

    /** GET /api/couriers/{courierId}/history?from=&to= (dates, both optional) */
    @GetMapping
    public HistoryResponse getHistory(@PathVariable Long courierId,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        AuthenticatedUser.requireCourierId(courierId);
        return historyService.getHistory(courierId, from, to);
    }

    /** GET /api/couriers/{courierId}/history/export?format=csv|pdf&from=&to= (DEC-38) */
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@PathVariable Long courierId,
                                         @RequestParam String format,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        boolean csv = "csv".equalsIgnoreCase(format);
        if (!csv && !"pdf".equalsIgnoreCase(format)) {
            throw new IllegalArgumentException("Export format must be csv or pdf, was " + format);
        }
        AuthenticatedUser.requireCourierId(courierId);
        HistoryResponse history = historyService.getHistory(courierId, from, to);
        byte[] file = csv ? historyExporter.toCsv(history.trips())
                : historyExporter.toPdf(courierId, history.from(), history.to(), history.trips());
        String name = "history-" + courierId + "-" + history.from() + "-" + history.to() + (csv ? ".csv" : ".pdf");
        return ResponseEntity.ok()
                .contentType(csv ? TEXT_CSV : MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(file);
    }
}

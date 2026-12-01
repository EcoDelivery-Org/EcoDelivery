package pt.ua.tqs.ecodelivery.history;

import com.lowagie.text.Document;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;
import pt.ua.tqs.ecodelivery.dto.TripResponse;

/** US 12, DEC-38: writes a courier's trips as a CSV or PDF file. */
@Component
public class HistoryExporter {

    static final List<String> COLUMNS = List.of("trip", "start", "end", "duration", "start_hub_id", "end_hub_id",
            "vehicle_serial_number", "usage_fee", "penalty", "total");

    /** One header line, then one line per trip; an empty field when there is no value (e.g. no penalty). */
    public byte[] toCsv(List<TripResponse> trips) {
        StringBuilder csv = new StringBuilder(String.join(",", COLUMNS)).append('\n');
        for (TripResponse trip : trips) {
            csv.append(String.join(",", values(trip).stream().map(HistoryExporter::csvField).toList())).append('\n');
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** A one-page-per-table PDF with a title, the range and the trips. */
    public byte[] toPdf(Long courierId, LocalDate from, LocalDate to, List<TripResponse> trips) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4.rotate());
        PdfWriter.getInstance(document, out);
        document.open();
        document.add(new Paragraph("EcoDelivery - usage history of courier " + courierId,
                FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14)));
        document.add(new Paragraph("From " + from + " to " + to + " - " + trips.size() + " trip(s)"));
        document.add(new Paragraph(" "));

        Font font = FontFactory.getFont(FontFactory.HELVETICA, 8);
        PdfPTable table = new PdfPTable(COLUMNS.size());
        table.setWidthPercentage(100);
        COLUMNS.forEach(column -> table.addCell(new Paragraph(column, font)));
        for (TripResponse trip : trips) {
            values(trip).forEach(value -> table.addCell(new Paragraph(value, font)));
        }
        document.add(table);
        document.close();
        return out.toByteArray();
    }

    private static List<String> values(TripResponse trip) {
        return List.of(
                text(trip.id()),
                text(trip.start()),
                text(trip.end()),
                text(trip.duration()),
                text(trip.startHubId()),
                text(trip.endHubId()),
                text(trip.bikeSerialNumber()),
                money(trip.usageFee()),
                money(trip.penalty()),
                money(trip.total()));
    }

    private static String text(Object value) {
        return Objects.toString(value, "");
    }

    private static String money(BigDecimal amount) {
        return amount == null ? "" : amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /** Quotes a field that contains a comma, a quote or a line break. */
    private static String csvField(String value) {
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}

package ph.maybidetba.service;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.util.DateTimeUtil;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

public class PdfGuideService {

    public void exportRestroomGuidePdf(List<Restroom> restrooms, String filterSummary, Path outputPath)
            throws IOException, DocumentException {
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        List<Restroom> safeRestrooms = restrooms != null ? restrooms : List.of();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4.rotate(), 32, 32, 32, 32);
        try {
            PdfWriter writer = PdfWriter.getInstance(doc, baos);
            writer.setCloseStream(false);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18, new Color(15, 118, 110));
            Font subtitleFont = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.DARK_GRAY);
            Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
            Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, Color.BLACK);

            Paragraph title = new Paragraph("May Bidet Ba? : Check Before You Sit — Regional & Highway Field Guide", titleFont);
            title.setSpacingAfter(4);
            doc.add(title);

            Paragraph meta = new Paragraph(
                    "Generated: " + DateTimeUtil.formatDisplay(LocalDateTime.now())
                            + "  |  Filter: " + (filterSummary != null ? filterSummary : "All Restrooms")
                            + "  |  Total Entries: " + safeRestrooms.size(),
                    subtitleFont);
            meta.setSpacingAfter(12);
            doc.add(meta);

            PdfPTable table = new PdfPTable(new float[]{2.2f, 1.5f, 2.2f, 1.4f, 0.9f, 1.2f, 1.4f, 1.2f});
            table.setWidthPercentage(100);
            table.setHeaderRows(1);

            String[] headers = {"Venue", "City / Region", "Wing / Floor / Landmark", "Bidet", "Fee", "Amenities", "Score / Badge", "Status"};
            for (String h : headers) {
                PdfPCell cell = new PdfPCell(new Phrase(h, headerFont));
                cell.setBackgroundColor(new Color(15, 118, 110));
                cell.setPadding(6);
                cell.setHorizontalAlignment(Element.ALIGN_LEFT);
                table.addCell(cell);
            }

            if (safeRestrooms.isEmpty()) {
                PdfPCell emptyCell = new PdfPCell(new Phrase("No restrooms matched the selected filters.", cellFont));
                emptyCell.setColspan(headers.length);
                emptyCell.setHorizontalAlignment(Element.ALIGN_CENTER);
                emptyCell.setPadding(12);
                table.addCell(emptyCell);
            } else {
                boolean alt = false;
                for (Restroom r : safeRestrooms) {
                    Color bg = alt ? new Color(244, 248, 248) : Color.WHITE;
                    alt = !alt;

                    addCell(table, safe(r.venueName()), cellFont, bg);
                    addCell(table, safe(r.venueCity()) + ", " + safe(r.venueProvince()), cellFont, bg);
                    String wing = (r.buildingWing() != null && !r.buildingWing().isBlank()) ? r.buildingWing() + " • " : "";
                    addCell(table, wing + safe(r.floorLevel()) + " (" + safe(r.landmarkHint()) + ")", cellFont, bg);
                    addCell(table, r.bidetStatus() != null ? r.bidetStatus().getLabel() : "-", cellFont, bg);
                    addCell(table, r.isFree() ? "Free" : String.format("PHP %.0f", r.accessFeePhp()), cellFont, bg);

                    String amenities = (r.pwdAccessible() ? "PWD " : "")
                            + (r.hasTissue() ? "Tissue " : "")
                            + (r.hasSoap() ? "Soap " : "")
                            + (r.hasAircon() ? "AC" : "");
                    addCell(table, amenities.trim().isEmpty() ? "—" : amenities.trim(), cellFont, bg);

                    String scoreStr = String.format("%.2f (%s)", r.weightedScore(), safe(r.badge()));
                    addCell(table, scoreStr, cellFont, bg);
                    addCell(table, r.verificationStatus() != null ? r.verificationStatus().getLabel() : "-", cellFont, bg);
                }
            }

            doc.add(table);
        } finally {
            if (doc.isOpen()) {
                doc.close();
            }
        }
        Files.write(outputPath, baos.toByteArray());
    }

    private void addCell(PdfPTable table, String text, Font font, Color bg) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(bg);
        cell.setPadding(5);
        table.addCell(cell);
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }
}

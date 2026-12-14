package ph.maybidetba;

import com.lowagie.text.pdf.PdfReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.VerificationStatus;
import ph.maybidetba.service.PdfGuideService;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PdfGuideServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void exportRestroomGuidePdfProducesValidOpenablePdf() throws Exception {
        Restroom r1 = new Restroom(
                1L, 1L, "Mega Fashion Hall", "3F", "Beside Uniqlo & VIP Lounge",
                GenderAccess.BOTH_SEPARATE, BidetStatus.WORKING, BidetType.STAINLESS_SPRAY,
                0.0, true, true, true, true, true, null,
                VerificationStatus.VERIFIED, LocalDateTime.now(), 1L, LocalDateTime.now(), LocalDateTime.now(),
                "SM Megamall", "MALL", "Mandaluyong", "Metro Manila", "EDSA",
                5.0, 4.5, 5.0, 4.85, 12, "Elite Throne", 0
        );
        Restroom r2 = new Restroom(
                2L, 2L, "", "GF", "Near Entrance",
                GenderAccess.ALL_GENDER, null, BidetType.NONE,
                10.0, false, false, true, false, false, null,
                null, null, 1L, LocalDateTime.now(), LocalDateTime.now(),
                "NLEX Petron Lakeshore", "GAS_STATION", "Mexico", "Pampanga", "NLEX Northbound",
                3.5, 3.0, 3.5, 3.35, 4, "Decent Stop", 0
        );

        Path pdfPath = tempDir.resolve("exports").resolve("maybidetba_guide.pdf");
        new PdfGuideService().exportRestroomGuidePdf(List.of(r1, r2), "Working Bidet, Free, PWD", pdfPath);

        assertTrue(Files.exists(pdfPath), "PDF file should exist");
        byte[] bytes = Files.readAllBytes(pdfPath);
        assertTrue(bytes.length > 500, "PDF should contain full document bytes, not be empty/truncated");

        String header = new String(bytes, 0, Math.min(8, bytes.length), StandardCharsets.US_ASCII);
        String tail = new String(bytes, Math.max(0, bytes.length - 32), Math.min(32, bytes.length), StandardCharsets.US_ASCII);
        assertTrue(header.startsWith("%PDF-"), "PDF must start with %PDF- header");
        assertTrue(tail.contains("%%EOF"), "PDF must end with %%EOF trailer");

        try (PdfReader reader = new PdfReader(bytes)) {
            assertTrue(reader.getNumberOfPages() >= 1, "PDF must have at least 1 readable page");
        }
    }

    @Test
    void exportRestroomGuidePdfHandlesEmptyListGracefully() throws Exception {
        Path pdfPath = tempDir.resolve("empty_guide.pdf");
        new PdfGuideService().exportRestroomGuidePdf(List.of(), null, pdfPath);

        assertTrue(Files.exists(pdfPath));
        byte[] bytes = Files.readAllBytes(pdfPath);
        assertTrue(bytes.length > 500);

        try (PdfReader reader = new PdfReader(bytes)) {
            assertEquals(1, reader.getNumberOfPages());
        }
    }
}

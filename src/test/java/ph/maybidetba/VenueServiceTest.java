package ph.maybidetba;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.Venue;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VenueServiceTest {

    @TempDir
    Path tempDir;

    private AppContext context;

    @BeforeEach
    void setUp() throws SQLException {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("test_venues.db"));
        db.initialize();
        context = new AppContext(db);
        context.getRestroomService().createVenue("SM Megamall", "MALL", "Mandaluyong", "Metro Manila", "EDSA Ortigas");
    }

    @Test
    void detectsExactNormalizedDuplicateRegardlessOfCaseAndPunctuation() throws SQLException {
        List<Venue> dupes = context.getRestroomService().findPotentialDuplicateVenues("  sm-megamall! ", "MANDALUYONG");
        assertEquals(1, dupes.size());
        assertEquals("SM Megamall", dupes.get(0).name());
    }

    @Test
    void detectsNearDuplicateInSameCity() throws SQLException {
        List<Venue> dupes = context.getRestroomService().findPotentialDuplicateVenues("SM Megamal", "Mandaluyong");
        assertEquals(1, dupes.size());
    }

    @Test
    void doesNotFlagDifferentCityAsDuplicate() throws SQLException {
        List<Venue> dupes = context.getRestroomService().findPotentialDuplicateVenues("SM Megamall", "Cebu City");
        assertTrue(dupes.isEmpty());
    }
}

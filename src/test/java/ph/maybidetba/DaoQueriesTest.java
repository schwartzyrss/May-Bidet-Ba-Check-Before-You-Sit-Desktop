package ph.maybidetba;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.User;
import ph.maybidetba.model.Venue;
import ph.maybidetba.model.VerificationStatus;
import ph.maybidetba.util.PasswordUtil;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DaoQueriesTest {

    @TempDir
    Path tempDir;

    private DatabaseManager db;
    private AppContext context;

    @BeforeEach
    void setUp() throws SQLException {
        db = new DatabaseManager(tempDir.resolve("test_dao.db"));
        db.initialize();
        context = new AppContext(db);
        context.getUserDao().ensureDefaultUsers();
    }

    @Test
    void migrationCreatesAllRequiredTablesAndWalMode() throws SQLException {
        Set<String> tables = new HashSet<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT name FROM sqlite_master WHERE type='table'");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                tables.add(rs.getString("name"));
            }
        }
        assertTrue(tables.containsAll(Set.of("users", "venues", "restrooms", "reviews", "status_reports", "audit_logs")));

        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement("PRAGMA journal_mode");
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next());
            assertEquals("wal", rs.getString(1).toLowerCase());
        }
    }

    @Test
    void emergencyFinderFiltersByBidetFreePwdTissueAndCity() throws SQLException {
        User mod = context.getUserDao().findByUsername("moderator").orElseThrow();
        Venue makati = context.getRestroomService().createVenue("Glorietta 4", "MALL", "Makati", "Metro Manila", "Ayala Center");
        Venue taguig = context.getRestroomService().createVenue("BGC High Street", "MALL", "Taguig", "Metro Manila", "7th Ave");

        context.getRestroomService().submitRestroom(
                makati.id(), "Food Choices", "3F", "Beside Coco Milk Tea", GenderAccess.BOTH_SEPARATE,
                BidetStatus.WORKING, BidetType.STAINLESS_SPRAY, 0.0,
                true, true, true, true, true, null, mod);

        context.getRestroomService().submitRestroom(
                taguig.id(), "Main Wing", "B1", "Near Parking", GenderAccess.BOTH_SEPARATE,
                BidetStatus.NONE, BidetType.NONE, 20.0,
                false, true, true, true, false, null, mod);

        List<Restroom> filtered = context.getRestroomService().findEmergency(true, true, true, true, "Makati");
        assertEquals(1, filtered.size());
        assertEquals("Beside Coco Milk Tea", filtered.get(0).landmarkHint());
    }

    @Test
    void moderationQueueIsRoleGated() throws SQLException {
        User contrib = context.getUserDao().findByUsername("contributor").orElseThrow();
        User viewer = context.getUserDao().findByUsername("viewer").orElseThrow();
        User mod = context.getUserDao().findByUsername("moderator").orElseThrow();
        Venue v = context.getRestroomService().createVenue("TriNoma", "MALL", "Quezon City", "Metro Manila", "North Ave");

        assertThrows(SecurityException.class, () -> context.getRestroomService().submitRestroom(
                v.id(), "Cinema Wing", "4F", "Near Box Office", GenderAccess.BOTH_SEPARATE,
                BidetStatus.WORKING, BidetType.STAINLESS_SPRAY, 0.0,
                false, true, true, true, false, null, viewer));

        Restroom pending = context.getRestroomService().submitRestroom(
                v.id(), "Cinema Wing", "4F", "Near Box Office", GenderAccess.BOTH_SEPARATE,
                BidetStatus.WORKING, BidetType.STAINLESS_SPRAY, 0.0,
                false, true, true, true, false, null, contrib);
        assertEquals(VerificationStatus.PENDING, pending.verificationStatus());

        assertThrows(SecurityException.class,
                () -> context.getModerationService().approveRestroom(pending.id(), contrib));

        context.getModerationService().approveRestroom(pending.id(), mod);
        assertEquals(VerificationStatus.VERIFIED,
                context.getRestroomService().findById(pending.id()).orElseThrow().verificationStatus());
    }

    @Test
    void passwordHashingVerifiesCorrectAndRejectsWrongPassword() {
        String hash = PasswordUtil.hash("secret123");
        assertTrue(PasswordUtil.verify("secret123", hash));
        assertFalse(PasswordUtil.verify("wrongpass", hash));
    }
}

package ph.maybidetba;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.FlagIssueType;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.User;
import ph.maybidetba.model.Venue;
import ph.maybidetba.model.VerificationStatus;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FreshnessAndEscalationTest {

    @TempDir
    Path tempDir;

    private AppContext context;
    private User mod;
    private User contrib;
    private Venue venue;

    @BeforeEach
    void setUp() throws SQLException {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("test_freshness.db"));
        db.initialize();
        context = new AppContext(db);
        context.getUserDao().ensureDefaultUsers();
        mod = context.getUserDao().findByUsername("moderator").orElseThrow();
        contrib = context.getUserDao().findByUsername("contributor").orElseThrow();
        venue = context.getRestroomService().createVenue("NLEX Petron", "EXPRESSWAY", "Mexico", "Pampanga", "Km 71");
    }

    @Test
    void freshnessSweepMarksVerifiedOlderThan180DaysAsNeedsRecheck() throws SQLException {
        Restroom oldRestroom = createRestroom("Northbound Wing");
        Restroom freshRestroom = createRestroom("Southbound Wing");

        LocalDateTime now = LocalDateTime.now();
        context.getRestroomDao().updateVerificationStatus(oldRestroom.id(), VerificationStatus.VERIFIED, now.minusDays(181));
        context.getRestroomDao().updateVerificationStatus(freshRestroom.id(), VerificationStatus.VERIFIED, now.minusDays(30));

        int swept = context.getRestroomService().runFreshnessSweep(now);
        assertEquals(1, swept);

        assertEquals(VerificationStatus.NEEDS_RECHECK,
                context.getRestroomService().findById(oldRestroom.id()).orElseThrow().verificationStatus());
        assertEquals(VerificationStatus.VERIFIED,
                context.getRestroomService().findById(freshRestroom.id()).orElseThrow().verificationStatus());
    }

    @Test
    void twoCriticalFlagsWithin14DaysAutoEscalateRestroom() throws SQLException {
        Restroom restroom = createRestroom("Fuel Lounge");
        LocalDateTime now = LocalDateTime.now();

        context.getModerationService().flagIssue(restroom.id(), contrib,
                FlagIssueType.BIDET_BROKEN, "Hose leaking", now.minusDays(3));
        assertEquals(VerificationStatus.VERIFIED,
                context.getRestroomService().findById(restroom.id()).orElseThrow().verificationStatus());

        context.getModerationService().flagIssue(restroom.id(), contrib,
                FlagIssueType.NO_WATER, "No water supply", now);
        assertEquals(VerificationStatus.NEEDS_RECHECK,
                context.getRestroomService().findById(restroom.id()).orElseThrow().verificationStatus());
    }

    @Test
    void nonCriticalOrOldFlagsDoNotAutoEscalate() throws SQLException {
        Restroom restroom = createRestroom("Side Wing");
        LocalDateTime now = LocalDateTime.now();

        context.getModerationService().flagIssue(restroom.id(), contrib,
                FlagIssueType.BIDET_BROKEN, "Old issue", now.minusDays(20));
        context.getModerationService().flagIssue(restroom.id(), contrib,
                FlagIssueType.FEE_CHANGED, "Now charges PHP 10", now);
        context.getModerationService().flagIssue(restroom.id(), contrib,
                FlagIssueType.NO_WATER, "Low pressure", now);

        assertEquals(VerificationStatus.VERIFIED,
                context.getRestroomService().findById(restroom.id()).orElseThrow().verificationStatus());
    }

    private Restroom createRestroom(String wing) throws SQLException {
        return context.getRestroomService().submitRestroom(
                venue.id(), wing, "GF", "Beside Gas Bay", GenderAccess.BOTH_SEPARATE,
                BidetStatus.WORKING, BidetType.STAINLESS_SPRAY, 0.0,
                true, true, true, true, false, null, mod);
    }
}

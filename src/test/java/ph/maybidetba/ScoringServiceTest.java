package ph.maybidetba;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.CrowdLevel;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.ScoreBadge;
import ph.maybidetba.model.User;
import ph.maybidetba.model.Venue;

import java.nio.file.Path;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScoringServiceTest {

    @TempDir
    Path tempDir;

    private AppContext context;

    @BeforeEach
    void setUp() throws SQLException {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("test_scoring.db"));
        db.initialize();
        context = new AppContext(db);
        context.getUserDao().ensureDefaultUsers();
    }

    @Test
    void weightedScoreUsesExactFormula() {
        double score = context.getRestroomService().computeWeightedScore(5, 4, 3);
        assertEquals(4.10, score, 0.001);
    }

    @Test
    void badgeIsCappedAtEmergencyOnlyWhenBidetNoneOrBroken() {
        assertEquals(ScoreBadge.EMERGENCY_ONLY,
                context.getRestroomService().determineBadge(5.0, 10, BidetStatus.NONE));
        assertEquals(ScoreBadge.EMERGENCY_ONLY,
                context.getRestroomService().determineBadge(4.9, 5, BidetStatus.BROKEN));
        assertEquals(ScoreBadge.ELITE_THRONE,
                context.getRestroomService().determineBadge(4.8, 5, BidetStatus.WORKING));
        assertEquals(ScoreBadge.BIDET_APPROVED,
                context.getRestroomService().determineBadge(4.0, 5, BidetStatus.WORKING));
        assertEquals(ScoreBadge.USABLE,
                context.getRestroomService().determineBadge(3.0, 5, BidetStatus.WEAK_PRESSURE));
    }

    @Test
    void submittingReviewsUpdatesRestroomScoreAndRespectsBidetCap() throws SQLException {
        User mod = context.getUserDao().findByUsername("moderator").orElseThrow();
        Venue venue = context.getRestroomService().createVenue("Test Mall", "MALL", "Makati", "Metro Manila", "Ayala Ave");

        Restroom saved = context.getRestroomService().submitRestroom(
                venue.id(), "Main Wing", "2F", "Near Cinema", GenderAccess.BOTH_SEPARATE,
                BidetStatus.BROKEN, BidetType.PLASTIC_SPRAY, 0.0,
                true, true, true, true, false, null, mod);

        context.getRestroomService().submitReview(saved.id(), mod, 5, 5, 5,
                CrowdLevel.QUIET, "Clean but broken bidet", "2026-12-10");

        Restroom updated = context.getRestroomService().findById(saved.id()).orElseThrow();
        assertEquals(5.00, updated.weightedScore(), 0.001);
        assertEquals(ScoreBadge.EMERGENCY_ONLY.getLabel(), updated.badge());
        assertEquals(1, updated.reviewCount());
    }
}

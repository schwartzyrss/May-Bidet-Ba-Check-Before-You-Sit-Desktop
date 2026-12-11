package ph.maybidetba.service;

import ph.maybidetba.dao.RestroomDao;
import ph.maybidetba.dao.UserDao;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.CrowdLevel;
import ph.maybidetba.model.FlagIssueType;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.User;
import ph.maybidetba.model.Venue;
import ph.maybidetba.model.VerificationStatus;

import java.sql.SQLException;
import java.time.LocalDateTime;

/**
 * Optional demo seeder invoked ONLY when the --seed-demo startup flag is passed.
 */
public class DemoSeedService {

    private final RestroomService restroomService;
    private final ModerationService moderationService;
    private final RestroomDao restroomDao;
    private final UserDao userDao;

    public DemoSeedService(RestroomService restroomService, ModerationService moderationService,
                           RestroomDao restroomDao, UserDao userDao) {
        this.restroomService = restroomService;
        this.moderationService = moderationService;
        this.restroomDao = restroomDao;
        this.userDao = userDao;
    }

    public boolean seedIfEmpty() throws SQLException {
        if (!restroomService.findAll().isEmpty()) {
            return false;
        }
        User mod = userDao.findByUsername("moderator").orElse(null);
        User contrib = userDao.findByUsername("contributor").orElse(null);

        Venue megamall = restroomService.createVenue("SM Megamall", "MALL", "Mandaluyong", "Metro Manila", "EDSA cor. Julia Vargas Ave, Ortigas Center");
        Venue bgcHigh = restroomService.createVenue("Bonifacio High Street Central", "MALL", "Taguig", "Metro Manila", "7th Ave, BGC");
        Venue trinoma = restroomService.createVenue("TriNoma Mall", "MALL", "Quezon City", "Metro Manila", "EDSA cor. North Ave");
        Venue nlexLakeshore = restroomService.createVenue("NLEX Petron Lakeshore", "EXPRESSWAY", "Mexico", "Pampanga", "NLEX Northbound Km 71");
        Venue slexMamplasan = restroomService.createVenue("SLEX Shell Mamplasan", "EXPRESSWAY", "Binan", "Laguna", "SLEX Southbound Km 29");
        Venue glorietta = restroomService.createVenue("Glorietta 4", "MALL", "Makati", "Metro Manila", "Ayala Center, Makati");
        Venue moa = restroomService.createVenue("SM Mall of Asia", "MALL", "Pasay", "Metro Manila", "Seaside Blvd, Bay City");
        Venue tplexRosario = restroomService.createVenue("TPLEX Petron Rosario", "EXPRESSWAY", "Rosario", "La Union", "TPLEX Exit Km 206");

        Restroom r1 = restroomService.submitRestroom(megamall.id(), "Mega Fashion Hall", "3F",
                "Beside Uniqlo & VIP Lounge", GenderAccess.BOTH_SEPARATE, BidetStatus.WORKING, BidetType.STAINLESS_SPRAY,
                0.0, true, true, true, true, true, null, mod);
        restroomService.submitReview(r1.id(), contrib, 5, 5, 5, CrowdLevel.MODERATE,
                "Elite throne! Strong bidet pressure and spotless floor.", "2026-12-01");
        restroomService.submitReview(r1.id(), mod, 5, 4, 5, CrowdLevel.QUIET,
                "Consistent tissue stock even on weekends.", "2026-12-05");

        Restroom r2 = restroomService.submitRestroom(bgcHigh.id(), "Central Square", "B1",
                "Near Marketplace Escalator", GenderAccess.BOTH_SEPARATE, BidetStatus.WORKING, BidetType.STAINLESS_SPRAY,
                0.0, true, true, true, true, true, null, mod);
        restroomService.submitReview(r2.id(), contrib, 5, 5, 4, CrowdLevel.QUIET,
                "Quiet, air-conditioned, great water pressure.", "2026-12-02");

        Restroom r3 = restroomService.submitRestroom(trinoma.id(), "North Wing", "4F",
                "Beside Cinema Ticket Booth", GenderAccess.BOTH_SEPARATE, BidetStatus.WEAK_PRESSURE, BidetType.PLASTIC_SPRAY,
                0.0, false, true, true, true, true, null, mod);
        restroomService.submitReview(r3.id(), contrib, 2, 3, 3, CrowdLevel.BUSY,
                "Trickle pressure during peak mall hours. Bring own tissue.", "2026-11-28");

        Restroom r4 = restroomService.submitRestroom(nlexLakeshore.id(), "Main Station", "GF",
                "Behind Starbucks & Fuel Bay", GenderAccess.BOTH_SEPARATE, BidetStatus.PAY_LOUNGE_ONLY, BidetType.STAINLESS_SPRAY,
                10.0, true, true, true, true, true, null, mod);
        restroomService.submitReview(r4.id(), contrib, 4, 4, 4, CrowdLevel.MODERATE,
                "PHP 10 lounge is worth it on the drive to Baguio!", "2026-12-04");

        Restroom r5 = restroomService.submitRestroom(slexMamplasan.id(), "Food Stop Wing", "GF",
                "Beside Jollibee Exit", GenderAccess.BOTH_SEPARATE, BidetStatus.BROKEN, BidetType.PLASTIC_SPRAY,
                0.0, false, true, true, false, false, null, mod);
        restroomService.submitReview(r5.id(), contrib, 0, 3, 4, CrowdLevel.BUSY,
                "Great stall otherwise, just broken bidet nozzle on stall 2.", "2026-12-06");
        moderationService.flagIssue(r5.id(), contrib, FlagIssueType.BIDET_BROKEN, "Bidet hose detached in stall 2.");

        Restroom r6 = restroomService.submitRestroom(glorietta.id(), "Food Choices Wing", "3F",
                "Beside Coco Milk Tea", GenderAccess.BOTH_SEPARATE, BidetStatus.NONE, BidetType.NONE,
                0.0, true, true, true, true, true, null, mod);
        restroomService.submitReview(r6.id(), contrib, 0, 4, 3, CrowdLevel.MODERATE,
                "Clean and cold aircon, but no handheld bidet installed.", "2026-12-03");

        Restroom r7 = restroomService.submitRestroom(moa.id(), "North Entertainment Wing", "2F",
                "Near Bowling & Arcade", GenderAccess.BOTH_SEPARATE, BidetStatus.WORKING, BidetType.STAINLESS_SPRAY,
                0.0, true, true, true, true, true, null, mod);
        restroomDao.updateVerificationStatus(r7.id(), VerificationStatus.VERIFIED, LocalDateTime.now().minusDays(200));
        restroomService.submitReview(r7.id(), contrib, 4, 4, 4, CrowdLevel.MODERATE,
                "Solid stop before concerts.", "2026-05-10");

        Restroom r8 = restroomService.submitRestroom(tplexRosario.id(), "Traveler Stop", "GF",
                "Main Expressway Building", GenderAccess.ALL_GENDER, BidetStatus.WORKING, BidetType.INTEGRATED,
                0.0, true, true, true, true, true, null, contrib);
        restroomService.submitReview(r8.id(), contrib, 5, 4, 5, CrowdLevel.QUIET,
                "Newly renovated stalls with integrated bidets!", "2026-12-08");

        return true;
    }
}

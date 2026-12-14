package ph.maybidetba;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ph.maybidetba.config.AppPreferences;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.User;
import ph.maybidetba.model.Venue;
import ph.maybidetba.model.VerificationStatus;
import ph.maybidetba.service.SupabaseSyncService;
import ph.maybidetba.util.RestroomMapPane;
import ph.maybidetba.util.VerdictFormatter;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class UsabilityFeaturesTest {

    @TempDir
    Path tempDir;

    @Test
    void favoritesDistinctCitiesQuickCheckInAndVerdictFormatterWorkEndToEnd() throws Exception {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("usability.db"));
        db.initialize();
        AppContext ctx = new AppContext(db);
        ctx.getUserDao().ensureDefaultUsers();

        User contributor = ctx.getUserDao().findByUsername("contributor").orElseThrow();
        User viewer = ctx.getUserDao().findByUsername("viewer").orElseThrow();

        Venue v1 = ctx.getRestroomService().createVenue("SM Megamall", "MALL", "Mandaluyong", "Metro Manila", "EDSA");
        Venue v2 = ctx.getRestroomService().createVenue("Glorietta 4", "MALL", "Makati", "Metro Manila", "Ayala");

        Restroom r1 = ctx.getRestroomService().submitRestroom(
                v1.id(), "Bldg. B", "2F", "Near Food Court",
                GenderAccess.BOTH_SEPARATE, BidetStatus.WORKING, BidetType.STAINLESS_SPRAY,
                0.0, true, true, true, true, true, null, contributor
        );
        ctx.getRestroomService().submitRestroom(
                v2.id(), "", "3F", "Near Cinema",
                GenderAccess.BOTH_SEPARATE, BidetStatus.WORKING, BidetType.PLASTIC_SPRAY,
                10.0, false, true, true, true, false, null, contributor
        );

        // 1. Distinct cities
        List<String> cities = ctx.getRestroomService().findDistinctCities();
        assertEquals(List.of("Makati", "Mandaluyong"), cities);

        // 2. Per-user favorites toggle
        assertFalse(ctx.getFavoriteDao().isFavorite(contributor.id(), r1.id()));
        assertTrue(ctx.getFavoriteDao().toggle(contributor.id(), r1.id()));
        assertTrue(ctx.getFavoriteDao().isFavorite(contributor.id(), r1.id()));
        assertEquals(Set.of(r1.id()), ctx.getFavoriteDao().findFavoriteRestroomIds(contributor.id()));
        assertFalse(ctx.getFavoriteDao().toggle(contributor.id(), r1.id()));
        assertTrue(ctx.getFavoriteDao().findFavoriteRestroomIds(contributor.id()).isEmpty());

        // 3. Actionable queue count includes pending submissions
        assertEquals(2, ctx.getModerationService().getTotalActionableQueueCount());

        // 4. Quick Check-In restores NEEDS_RECHECK -> VERIFIED and refreshes last_verified_at
        ctx.getRestroomDao().updateVerificationStatus(r1.id(), VerificationStatus.NEEDS_RECHECK,
                LocalDateTime.now().minusDays(200));
        assertThrows(SecurityException.class, () -> ctx.getRestroomService().confirmStillWorking(r1.id(), viewer));

        Restroom checkedIn = ctx.getRestroomService().confirmStillWorking(r1.id(), contributor);
        assertEquals(VerificationStatus.VERIFIED, checkedIn.verificationStatus());
        assertNotNull(checkedIn.lastVerifiedAt());
        assertTrue(checkedIn.lastVerifiedAt().isAfter(LocalDateTime.now().minusMinutes(5)));

        // 5. Verdict formatter produces crisp shareable summary
        String verdict = VerdictFormatter.formatShareableVerdict(checkedIn);
        assertTrue(verdict.contains("SM Megamall"));
        assertTrue(verdict.contains("Working Bidet"));
        assertTrue(verdict.contains("Free"));
        assertTrue(verdict.contains("PWD"));
        assertTrue(verdict.contains("Tissue"));

        // 6. Decluttered middot amenity summary & map pin tier classification
        String amenityLine = RestroomMapPane.formatAmenityMiddotSummary(checkedIn);
        assertTrue(amenityLine.contains("Free"));
        assertTrue(amenityLine.contains("PWD"));
        assertTrue(amenityLine.contains("Tissue"));
        assertTrue(amenityLine.contains("•"));
        assertEquals("working", RestroomMapPane.classifyPinTier(checkedIn));

        // 7. Zero-API-key map tile providers & dark-mode tile lightness transform
        assertTrue(RestroomMapPane.getPrimaryTileUrlTemplate().contains("tile.openstreetmap.org"));
        assertFalse(RestroomMapPane.getPrimaryTileUrlTemplate().contains("cartocdn.com"));
        assertTrue(RestroomMapPane.getFallbackTileUrlTemplate().contains("arcgisonline.com"));

        int darkLand = RestroomMapPane.invertLightnessForDarkMap(0xFFF2EFE9);
        assertEquals(0xFF, (darkLand >>> 24) & 0xFF);
        assertTrue(((darkLand >>> 16) & 0xFF) < 40, "Light map land should become dark slate");

        int darkWater = RestroomMapPane.invertLightnessForDarkMap(0xFFAAD3DF);
        int waterR = (darkWater >>> 16) & 0xFF;
        int waterB = darkWater & 0xFF;
        assertTrue(waterB > waterR, "Dark-mode water should preserve cool blue hue");

        int lightText = RestroomMapPane.invertLightnessForDarkMap(0xFF222222);
        assertTrue(((lightText >>> 16) & 0xFF) > 170, "Dark map labels should become crisp light text");
    }

    @Test
    void supabaseSyncEnforcesPublishableKeyHygieneAndIdempotentImport() throws Exception {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("sync.db"));
        db.initialize();
        AppContext ctx = new AppContext(db);
        ctx.getUserDao().ensureDefaultUsers();
        User contributor = ctx.getUserDao().findByUsername("contributor").orElseThrow();

        SupabaseSyncService sync = ctx.getSupabaseSyncService();

        // Must reject secret key in desktop client
        assertThrows(SecurityException.class,
                () -> sync.validateReadOnlyCredentials("https://example.supabase.co", "sb_secret_forbidden"));
        assertThrows(IllegalArgumentException.class,
                () -> new AppPreferences().setSupabasePublishableKey("sb_secret_forbidden"));

        String samplePayload = """
                [
                  {
                    "id": "11111111-1111-1111-1111-111111111111",
                    "location_detail": "2F Main Mall near Food Court",
                    "gender_access": "ALL_GENDER",
                    "bidet_status": "YES",
                    "water_pressure": "STRONG",
                    "has_tissue": true,
                    "has_soap": true,
                    "has_hand_dryer": true,
                    "is_paid": false,
                    "fee_php": 0,
                    "last_reported_at": "2026-01-10T00:00:00Z",
                    "venues": {
                      "canonical_key": "sm-aura-premier-taguig",
                      "name": "SM Aura Premier",
                      "category": "MALL",
                      "branch": "BGC",
                      "city": "Taguig",
                      "province_or_region": "Metro Manila",
                      "address": "26th St, BGC"
                    }
                  }
                ]
                """;

        SupabaseSyncService.SyncResult first = sync.importJsonPayload(samplePayload, contributor);
        assertEquals(1, first.fetchedRows());
        assertEquals(1, first.venuesCreated());
        assertEquals(1, first.restroomsImported());
        assertEquals(0, first.skippedDuplicates());

        // Re-running import must be idempotent (0 duplicates created)
        SupabaseSyncService.SyncResult second = sync.importJsonPayload(samplePayload, contributor);
        assertEquals(1, second.fetchedRows());
        assertEquals(0, second.venuesCreated());
        assertEquals(0, second.restroomsImported());
        assertEquals(1, second.skippedDuplicates());
    }
}

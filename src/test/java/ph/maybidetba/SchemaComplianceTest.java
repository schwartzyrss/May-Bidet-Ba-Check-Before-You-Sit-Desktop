package ph.maybidetba;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.SourcePost;
import ph.maybidetba.model.User;
import ph.maybidetba.model.Venue;
import ph.maybidetba.model.VerificationStatus;
import ph.maybidetba.service.SupabaseSyncService;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SchemaComplianceTest {

    @TempDir
    Path tempDir;

    @Test
    void sqliteContainsAllTablesDocumentedInSchemaMd() throws Exception {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("schema_check.db"));
        db.initialize();

        Set<String> tables = new HashSet<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT name FROM sqlite_master WHERE type='table'");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }

        assertTrue(tables.containsAll(Set.of(
                "schema_migrations",
                "users",
                "venues",
                "restrooms",
                "reviews",
                "status_reports",
                "user_favorites",
                "source_posts",
                "audit_logs"
        )), "Missing tables in SQLite: " + tables);
    }

    @Test
    void fullDesktopMetadataAndSourcePostProvenanceRoundTripCleanly() throws Exception {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("roundtrip.db"));
        db.initialize();
        AppContext ctx = new AppContext(db);
        ctx.getUserDao().ensureDefaultUsers();
        User contributor = ctx.getUserDao().findByUsername("contributor").orElseThrow();

        SupabaseSyncService sync = ctx.getSupabaseSyncService();

        // 1. Pull restroom with ALL 002 desktop metadata columns from Supabase JSON
        String restroomJson = """
                [
                  {
                    "id": "22222222-2222-2222-2222-222222222222",
                    "location_detail": "Bldg. B 2F - Near Food Court",
                    "gender_access": "ALL_GENDER",
                    "bidet_status": "YES",
                    "water_pressure": "STRONG",
                    "has_tissue": true,
                    "has_soap": true,
                    "has_hand_dryer": true,
                    "is_paid": false,
                    "fee_php": 0,
                    "building_wing": "Bldg. B",
                    "floor_level": "2F",
                    "landmark_hint": "Near Food Court",
                    "bidet_type": "JAPANESE_WASHLET",
                    "has_working_lock": true,
                    "has_aircon": true,
                    "is_pwd_accessible": true,
                    "verification_status": "VERIFIED",
                    "last_verified_at": "2026-06-01T10:00:00Z",
                    "venues": {
                      "canonical_key": "sm-megamall-mandaluyong",
                      "name": "SM Megamall",
                      "category": "MALL",
                      "branch": "Bldg. B",
                      "city": "Mandaluyong",
                      "province_or_region": "Metro Manila",
                      "address": "EDSA, Ortigas",
                      "latitude": 14.5847,
                      "longitude": 121.0567
                    }
                  }
                ]
                """;

        SupabaseSyncService.SyncResult res = sync.importJsonPayload(restroomJson, contributor);
        assertEquals(1, res.venuesCreated());
        assertEquals(1, res.restroomsImported());

        List<Restroom> loaded = ctx.getRestroomService().findAll();
        assertEquals(1, loaded.size());
        Restroom r = loaded.get(0);
        assertEquals("Bldg. B", r.buildingWing());
        assertEquals("2F", r.floorLevel());
        assertEquals("Near Food Court", r.landmarkHint());
        assertEquals(BidetType.JAPANESE_WASHLET, r.bidetType());
        assertTrue(r.hasAircon());
        assertTrue(r.pwdAccessible());
        assertEquals(VerificationStatus.VERIFIED, r.verificationStatus());

        // 2. Verify outbound push payload contains all 002 desktop metadata fields
        Venue v = ctx.getVenueDao().findAll().get(0);
        Map<String, Object> venuePayload = sync.buildVenuePayload(v);
        assertEquals("sm-megamall-mandaluyong", venuePayload.get("canonical_key"));
        assertEquals(14.5847, (Double) venuePayload.get("latitude"), 0.0001);

        Map<String, Object> restroomPayload = sync.buildRestroomPayload(r, "venue-uuid", true);
        assertEquals("Bldg. B", restroomPayload.get("building_wing"));
        assertEquals("2F", restroomPayload.get("floor_level"));
        assertEquals("Near Food Court", restroomPayload.get("landmark_hint"));
        assertEquals("JAPANESE_WASHLET", restroomPayload.get("bidet_type"));
        assertEquals(Boolean.TRUE, restroomPayload.get("has_aircon"));
        assertEquals(Boolean.TRUE, restroomPayload.get("is_pwd_accessible"));
        assertEquals("VERIFIED", restroomPayload.get("verification_status"));

        // 3. Import linked source_posts provenance & verify idempotent upsert
        String sourcePostJson = """
                [
                  {
                    "post_hash": "abc123provenancehash",
                    "source_url": "https://www.facebook.com/maybidetba/posts/999",
                    "post_date": "2026-06-01T08:00:00Z",
                    "raw_text": "SM Megamall Bldg. B 2F near Food Court - confirmed may bidet, malakas!",
                    "extraction_confidence": "HIGH",
                    "needs_manual_review": false,
                    "restrooms": {
                      "location_detail": "Bldg. B 2F - Near Food Court",
                      "venues": { "name": "SM Megamall" }
                    }
                  }
                ]
                """;
        assertEquals(1, sync.importSourcePostsJson(sourcePostJson));
        assertEquals(1, sync.importSourcePostsJson(sourcePostJson)); // idempotent re-import

        List<SourcePost> linked = ctx.getSourcePostDao().findByRestroomId(r.id());
        assertEquals(1, linked.size());
        assertEquals("abc123provenancehash", linked.get(0).postHash());
        assertEquals("HIGH", linked.get(0).extractionConfidence());
    }

    @Test
    void supabaseMigrationsContainAllSchemaMdTablesAndRls() throws Exception {
        String m1 = Files.readString(Path.of("supabase/migrations/001_maybidetba_schema.sql"), StandardCharsets.UTF_8).toLowerCase();
        String m2 = Files.readString(Path.of("supabase/migrations/002_desktop_full_sync.sql"), StandardCharsets.UTF_8).toLowerCase();
        String combined = m1 + "\n" + m2;

        for (String expected : List.of(
                "create table if not exists public.venues",
                "create table if not exists public.restrooms",
                "create table if not exists public.source_posts",
                "create table if not exists public.reviews",
                "create table if not exists public.status_reports",
                "create table if not exists public.user_favorites",
                "create table if not exists public.audit_logs",
                "alter table public.venues enable row level security",
                "alter table public.restrooms enable row level security",
                "alter table public.source_posts enable row level security",
                "alter table public.reviews enable row level security",
                "alter table public.status_reports enable row level security",
                "alter table public.user_favorites enable row level security",
                "alter table public.audit_logs enable row level security"
        )) {
            assertTrue(combined.contains(expected), "Missing in Supabase migrations: " + expected);
        }
    }

    @Test
    void dateTimeUtilParsesSqliteAndSupabaseTimestampsSafely() {
        assertEquals(2026, ph.maybidetba.util.DateTimeUtil.fromIso("2026-12-11T09:57:31").getYear());
        assertEquals(2026, ph.maybidetba.util.DateTimeUtil.fromIso("2026-12-11 09:57:31").getYear());
        assertEquals(2026, ph.maybidetba.util.DateTimeUtil.fromIso("2026-12-11T09:57:31.123456+00:00").getYear());
        assertEquals(2026, ph.maybidetba.util.DateTimeUtil.fromIso("2026-12-11T09:57:31Z").getYear());
        assertEquals(2026, ph.maybidetba.util.DateTimeUtil.fromIso("2026-12-11").getYear());
        assertNull(ph.maybidetba.util.DateTimeUtil.fromIso(null));
        assertNull(ph.maybidetba.util.DateTimeUtil.fromIso("   "));
    }

    @Test
    void canonicalKeyAndVenuePayloadIgnoreUnspecifiedCityPlaceholder() {
        assertEquals(
                "yellow-cab-drive-and-dine-nlex",
                SupabaseSyncService.buildCanonicalKey("Yellow Cab Drive and Dine NLEX", "Unspecified")
        );
        assertEquals(
                SupabaseSyncService.buildCanonicalKey("Yellow Cab Drive and Dine NLEX", null),
                SupabaseSyncService.buildCanonicalKey("Yellow Cab Drive and Dine NLEX", "  unspecified ")
        );
        assertEquals(
                "sm-megamall-mandaluyong",
                SupabaseSyncService.buildCanonicalKey("SM Megamall", "Mandaluyong")
        );

        DatabaseManager db = new DatabaseManager(tempDir.resolve("canonical_key.db"));
        AppContext ctx = new AppContext(db);
        Venue v = new Venue(1, "Yellow Cab Drive and Dine NLEX", "RESTAURANT",
                "Unspecified", "Philippines", "NLEX Drive and Dine", null, null);
        Map<String, Object> payload = ctx.getSupabaseSyncService().buildVenuePayload(v);
        assertEquals("yellow-cab-drive-and-dine-nlex", payload.get("canonical_key"));
        assertNull(payload.get("city"));

        Restroom workingUnknownType = new Restroom(
                1, 1, null, "Unspecified", "Main Restroom",
                GenderAccess.BOTH_SEPARATE, BidetStatus.WORKING, null, 0.0,
                false, false, true, false, false, null,
                VerificationStatus.VERIFIED, null, null, null, null,
                null, null, null, null, null, 0, 0, 0, 0, 0, "Unrated", 0
        );
        Map<String, Object> rPayload = ctx.getSupabaseSyncService().buildRestroomPayload(workingUnknownType, "venue-uuid", true);
        assertNull(rPayload.get("bidet_type"));
        assertTrue(rPayload.containsKey("last_reported_at"));
        assertTrue(rPayload.containsKey("last_verified_at"));
    }

    @Test
    void cloudUuidTrackingAndSourcePostUuidMatchingWorkDeterministically() throws Exception {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("uuid_sync.db"));
        db.initialize();
        AppContext ctx = new AppContext(db);
        ctx.getUserDao().ensureDefaultUsers();
        User contributor = ctx.getUserDao().findByUsername("contributor").orElseThrow();
        SupabaseSyncService sync = ctx.getSupabaseSyncService();

        String venueUuid = "11111111-1111-1111-1111-111111111111";
        String restroomUuid = "22222222-2222-2222-2222-222222222222";
        String restroomJson = """
                [
                  {
                    "id": "%s",
                    "location_detail": "2F - Near Cinema",
                    "gender_access": "BOTH_SEPARATE",
                    "bidet_status": "YES",
                    "water_pressure": "STRONG",
                    "venues": {
                      "id": "%s",
                      "canonical_key": "trinoma-quezon-city",
                      "name": "TriNoma",
                      "category": "MALL",
                      "city": "Quezon City",
                      "province_or_region": "Metro Manila"
                    }
                  }
                ]
                """.formatted(restroomUuid, venueUuid);

        SupabaseSyncService.SyncResult first = sync.importJsonPayload(restroomJson, contributor);
        assertEquals(1, first.venuesCreated());
        assertEquals(1, first.restroomsImported());

        Venue v = ctx.getVenueDao().findAll().get(0);
        Restroom r = ctx.getRestroomDao().findAllWithVenue().get(0);
        assertEquals(venueUuid, ctx.getVenueDao().findCloudId(v.id()));
        assertEquals(restroomUuid, ctx.getRestroomDao().findCloudId(r.id()));

        // Re-importing same cloud UUID skips cleanly without creating duplicate
        SupabaseSyncService.SyncResult second = sync.importJsonPayload(restroomJson, contributor);
        assertEquals(0, second.venuesCreated());
        assertEquals(0, second.restroomsImported());
        assertEquals(1, second.skippedDuplicates());

        // Source post matched solely by restroom_id UUID (no joined venue/location_detail required)
        String postJson = """
                [
                  {
                    "restroom_id": "%s",
                    "post_hash": "uuid-matched-hash-001",
                    "raw_text": "TriNoma 2F cinema CR has strong bidet!",
                    "extraction_confidence": "HIGH",
                    "needs_manual_review": false
                  }
                ]
                """.formatted(restroomUuid);
        assertEquals(1, sync.importSourcePostsJson(postJson));
        List<SourcePost> linked = ctx.getSourcePostDao().findByRestroomId(r.id());
        assertEquals(1, linked.size());
        assertEquals("uuid-matched-hash-001", linked.get(0).postHash());

        // Verify 003 auth migration contains profiles table and auth.uid() RLS policies
        String m3 = Files.readString(Path.of("supabase/migrations/003_supabase_auth_and_rls.sql"), StandardCharsets.UTF_8).toLowerCase();
        assertTrue(m3.contains("create table if not exists public.profiles"));
        assertTrue(m3.contains("alter table public.profiles enable row level security"));
        assertTrue(m3.contains("auth.uid()"));
    }
}

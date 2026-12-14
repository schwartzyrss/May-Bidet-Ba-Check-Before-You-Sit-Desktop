package ph.maybidetba;

import com.sun.net.httpserver.HttpServer;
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
import ph.maybidetba.service.SupabaseSyncService;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SupabaseSecurityAndPaginationTest {

    @TempDir
    Path tempDir;

    @Test
    void migration003EnforcesStrictRlsLockdownAndDropsPermissive002Policies() throws Exception {
        Path migration = Path.of("supabase", "migrations", "003_supabase_auth_and_rls.sql");
        assertTrue(Files.exists(migration), "003_supabase_auth_and_rls.sql must exist");
        String sql = Files.readString(migration, StandardCharsets.UTF_8);

        // Must explicitly drop all permissive 002 policies
        List<String> droppedPolicies = List.of(
                "drop policy if exists \"Desktop insert venues\" on public.venues",
                "drop policy if exists \"Desktop update venues\" on public.venues",
                "drop policy if exists \"Desktop insert restrooms\" on public.restrooms",
                "drop policy if exists \"Desktop update restrooms\" on public.restrooms",
                "drop policy if exists \"Desktop insert reviews\" on public.reviews",
                "drop policy if exists \"Desktop update reviews\" on public.reviews",
                "drop policy if exists \"Desktop insert status_reports\" on public.status_reports",
                "drop policy if exists \"Desktop update status_reports\" on public.status_reports",
                "drop policy if exists \"Desktop insert user_favorites\" on public.user_favorites",
                "drop policy if exists \"Desktop delete user_favorites\" on public.user_favorites",
                "drop policy if exists \"Desktop insert audit_logs\" on public.audit_logs"
        );
        for (String stmt : droppedPolicies) {
            assertTrue(sql.toLowerCase().contains(stmt.toLowerCase()),
                    "Missing explicit policy drop: " + stmt);
        }

        // Must enforce strict ownership and protect VERIFIED restrooms
        assertTrue(sql.contains("verification_status <> 'VERIFIED'"),
                "Verified restrooms must be protected from regular user updates/deletes");
        assertTrue(sql.contains("verification_status in ('PENDING', 'NEEDS_RECHECK')"),
                "Regular authenticated users must not self-verify newly inserted restrooms");
        assertTrue(sql.contains("auth.uid() = auth_user_id"),
                "Authenticated write policies must scope strictly to auth.uid() = auth_user_id");
        assertTrue(sql.contains("create or replace function public.confirm_restroom_working"),
                "Safe confirm_restroom_working RPC must be defined for authenticated check-ins");

        // Ensure NO uncommented permissive write policy remains (`with check (true)`)
        for (String line : sql.split("\\R")) {
            String trimmed = line.trim().toLowerCase();
            if (trimmed.startsWith("--")) continue;
            assertFalse(trimmed.contains("with check (true)"),
                    "Found overly permissive write clause in 003 migration: " + line);
        }
    }

    @Test
    void desktopPaginatedFetchRetrievesOver1000RowsWithExplicitOrderByAndHandles416() throws Exception {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("paginated.db"));
        db.initialize();
        AppContext ctx = new AppContext(db);
        SupabaseSyncService sync = ctx.getSupabaseSyncService();

        int totalRows = 2250;
        List<String> rangesSeen = Collections.synchronizedList(new ArrayList<>());
        List<String> queriesSeen = Collections.synchronizedList(new ArrayList<>());

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/rest/v1/reviews", ex -> {
            queriesSeen.add(ex.getRequestURI().getRawQuery());
            String range = ex.getRequestHeaders().getFirst("Range");
            rangesSeen.add(range);
            String[] parts = range.split("-");
            int start = Integer.parseInt(parts[0]);
            int end = Integer.parseInt(parts[1]);

            if (start >= totalRows) {
                ex.sendResponseHeaders(416, -1);
                ex.close();
                return;
            }
            int count = Math.min(end - start + 1, totalRows - start);
            StringBuilder json = new StringBuilder("[");
            for (int i = 0; i < count; i++) {
                if (i > 0) json.append(',');
                int idx = start + i;
                json.append("{\"id\":\"rev-").append(idx).append("\",\"created_at\":\"2026-12-14T00:00:00Z\"}");
            }
            json.append(']');
            byte[] bytes = json.toString().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(206, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            List<Map<String, Object>> rows = sync.fetchAllPaginatedRows(
                    baseUrl + "/rest/v1/reviews?select=id,created_at",
                    "sb_publishable_test_key",
                    "created_at.desc,id.desc",
                    1000
            );
            assertEquals(totalRows, rows.size(), "Must fetch all 2,250 rows across 3 paginated requests");
            assertEquals(List.of("0-999", "1000-1999", "2000-2999"), rangesSeen);
            assertTrue(queriesSeen.stream().allMatch(q -> q.contains("order=created_at.desc%2Cid.desc")));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void desktopUpsertsNeverOverwriteVerifiedRowsAndSkipWritesWhenUnauthenticated() throws Exception {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("rls_desktop.db"));
        db.initialize();
        AppContext ctx = new AppContext(db);
        ctx.getUserDao().ensureDefaultUsers();
        User guest = ctx.getUserDao().findByUsername("viewer").orElseThrow();
        SupabaseSyncService sync = ctx.getSupabaseSyncService();

        List<String> writeRequests = Collections.synchronizedList(new ArrayList<>());
        List<String> preferHeaders = Collections.synchronizedList(new ArrayList<>());
        List<String> authHeaders = Collections.synchronizedList(new ArrayList<>());
        List<String> postBodies = Collections.synchronizedList(new ArrayList<>());

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/rest/v1/", ex -> {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            String query = ex.getRequestURI().getRawQuery() != null ? ex.getRequestURI().getRawQuery() : "";
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

            if (!"GET".equalsIgnoreCase(method)) {
                writeRequests.add(method + " " + path + "?" + query);
                preferHeaders.add(String.valueOf(ex.getRequestHeaders().getFirst("Prefer")));
                authHeaders.add(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
                postBodies.add(body);
            }

            byte[] respBytes;
            int status = 200;
            if ("GET".equalsIgnoreCase(method) && path.endsWith("/venues") && query.contains("canonical_key=eq.sm-megamall-mandaluyong")) {
                respBytes = "[{\"id\":\"venue-verified-uuid\"}]".getBytes(StandardCharsets.UTF_8);
            } else if ("POST".equalsIgnoreCase(method) && path.endsWith("/restrooms")) {
                status = 201;
                respBytes = "[{\"id\":\"restroom-pending-uuid\"}]".getBytes(StandardCharsets.UTF_8);
            } else {
                respBytes = "[]".getBytes(StandardCharsets.UTF_8);
            }
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, respBytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(respBytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

            // 1. Unauthenticated Guest fullSync performs READS ONLY (zero write requests sent to Supabase)
            sync.setAuthAccessToken(null);
            sync.setAuthUserId(null);
            SupabaseSyncService.FullSyncResult guestRes = sync.fullSync(baseUrl, "sb_publishable_test_key", guest);
            assertEquals(0, guestRes.pushedVenues());
            assertEquals(0, guestRes.pushedRestrooms());
            assertTrue(writeRequests.isEmpty(), "Unauthenticated fullSync must not issue any write requests");

            // 2. Authenticated upsertVenue reuses existing verified venue without POSTing merge-duplicates
            sync.setAuthAccessToken("jwt-user-token");
            sync.setAuthUserId("auth-uuid-777");
            Venue existingVenue = new Venue(1L, "SM Megamall", "MALL", "Mandaluyong", "Metro Manila", "EDSA", null, null);
            String resolvedVenueUuid = sync.upsertVenue(baseUrl, "sb_publishable_test_key", existingVenue);
            assertEquals("venue-verified-uuid", resolvedVenueUuid);
            assertTrue(writeRequests.isEmpty(), "Existing verified venue must be reused without POST/overwrite");

            // 3. New restroom insert uses strict POST (no merge-duplicates), JWT, auth_user_id, and PENDING status
            Restroom newCr = new Restroom(
                    1L, 1L, "Mega Fashion Hall", "4F", "New Wing CR",
                    GenderAccess.BOTH_SEPARATE, BidetStatus.WORKING, BidetType.STAINLESS_SPRAY,
                    0.0, true, true, true, true, true, null,
                    VerificationStatus.VERIFIED, LocalDateTime.now(), 1L, LocalDateTime.now(), LocalDateTime.now(),
                    "SM Megamall", "MALL", "Mandaluyong", "Metro Manila", "EDSA",
                    0, 0, 0, 0, 0, "Unrated", 0
            );
            String newUuid = sync.upsertRestroom(baseUrl, "sb_publishable_test_key", newCr, resolvedVenueUuid);
            assertEquals("restroom-pending-uuid", newUuid);
            assertEquals(1, writeRequests.size());
            assertEquals("return=representation", preferHeaders.get(0));
            assertFalse(preferHeaders.get(0).contains("merge-duplicates"));
            assertEquals("Bearer jwt-user-token", authHeaders.get(0));
            assertTrue(postBodies.get(0).contains("\"auth_user_id\":\"auth-uuid-777\""));
            assertTrue(postBodies.get(0).contains("\"verification_status\":\"PENDING\""));
        } finally {
            server.stop(0);
        }
    }
}

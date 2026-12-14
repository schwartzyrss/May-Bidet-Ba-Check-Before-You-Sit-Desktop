package ph.maybidetba.service;

import ph.maybidetba.config.AppPreferences;
import ph.maybidetba.dao.AuditLogDao;
import ph.maybidetba.dao.FavoriteDao;
import ph.maybidetba.dao.RestroomDao;
import ph.maybidetba.dao.ReviewDao;
import ph.maybidetba.dao.SourcePostDao;
import ph.maybidetba.dao.StatusReportDao;
import ph.maybidetba.dao.UserDao;
import ph.maybidetba.dao.VenueDao;
import ph.maybidetba.model.AuditLog;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.CrowdLevel;
import ph.maybidetba.model.FlagIssueType;
import ph.maybidetba.model.FlagStatus;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.Review;
import ph.maybidetba.model.SourcePost;
import ph.maybidetba.model.StatusReport;
import ph.maybidetba.model.User;
import ph.maybidetba.model.Venue;
import ph.maybidetba.model.VerificationStatus;
import ph.maybidetba.util.DateTimeUtil;
import ph.maybidetba.util.NormalizationUtil;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Full 7-table two-way Supabase cloud sync & background auto-save service aligned with SCHEMA.md.
 *
 * Syncs:
 *  - public.venues          (two-way, on_conflict=canonical_key)
 *  - public.restrooms       (two-way incl. all 002 desktop metadata columns, on_conflict=venue_id,location_detail,gender_access)
 *  - public.source_posts    (pull provenance into SQLite source_posts, on_conflict=post_hash)
 *  - public.reviews         (two-way, on_conflict=review_key)
 *  - public.status_reports  (two-way, on_conflict=report_key)
 *  - public.user_favorites  (two-way, on_conflict=username,restroom_id)
 *  - public.audit_logs      (push & auto-save, on_conflict=log_key)
 *
 * SECRET HYGIENE:
 *  - Strictly accepts ONLY SUPABASE_PUBLISHABLE_KEY (sb_publishable_... or anon JWT) for desktop calls.
 *  - Rejects sb_secret_... keys in desktop code.
 */
public class SupabaseSyncService {

    public record SyncResult(int fetchedRows, int venuesCreated, int restroomsImported, int skippedDuplicates) {
    }

    public record FullSyncResult(
            int pulledVenues,
            int pulledRestrooms,
            int pulledReviews,
            int pulledReports,
            int pulledSourcePosts,
            int pulledFavorites,
            int pushedVenues,
            int pushedRestrooms,
            int pushedReviews,
            int pushedReports,
            int pushedFavorites,
            int pushedAuditLogs
    ) {
        public String toSummary() {
            return String.format(
                    "Pulled %dv/%dr/%drev/%dsrc · Pushed %dv/%dr/%drev/%dflg/%dfav/%dlog",
                    pulledVenues, pulledRestrooms, pulledReviews, pulledSourcePosts,
                    pushedVenues, pushedRestrooms, pushedReviews, pushedReports, pushedFavorites, pushedAuditLogs
            );
        }
    }

    private final VenueDao venueDao;
    private final RestroomDao restroomDao;
    private final ReviewDao reviewDao;
    private final StatusReportDao statusReportDao;
    private final FavoriteDao favoriteDao;
    private final SourcePostDao sourcePostDao;
    private final UserDao userDao;
    private final AuditLogDao auditLogDao;
    private final AppPreferences appPreferences;

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final ExecutorService autoSaveExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "supabase-autosave");
        t.setDaemon(true);
        return t;
    });

    private static final int BATCH_SIZE = 100;
    public static final int DEFAULT_PAGE_SIZE = 1000;
    private static final int MAX_PAGINATION_PAGES = 100;

    private volatile Consumer<String> syncStatusListener;
    private volatile String authAccessToken;
    private volatile String authUserId;
    private volatile Supplier<String> tokenRefresher;

    public SupabaseSyncService(VenueDao venueDao, RestroomDao restroomDao, ReviewDao reviewDao,
                               StatusReportDao statusReportDao, FavoriteDao favoriteDao,
                               SourcePostDao sourcePostDao, UserDao userDao,
                               AuditLogDao auditLogDao, AppPreferences appPreferences) {
        this.venueDao = venueDao;
        this.restroomDao = restroomDao;
        this.reviewDao = reviewDao;
        this.statusReportDao = statusReportDao;
        this.favoriteDao = favoriteDao;
        this.sourcePostDao = sourcePostDao;
        this.userDao = userDao;
        this.auditLogDao = auditLogDao;
        this.appPreferences = appPreferences;
    }

    public void setSyncStatusListener(Consumer<String> listener) {
        this.syncStatusListener = listener;
    }

    /** Sets (or clears when null) the active Supabase Auth JWT access token for authenticated PostgREST requests. */
    public void setAuthAccessToken(String accessToken) {
        this.authAccessToken = (accessToken == null || accessToken.isBlank()) ? null : accessToken.trim();
    }

    public String getAuthAccessToken() {
        return authAccessToken;
    }

    /** Sets (or clears when null) the active Supabase Auth user UUID for ownership attribution on new writes. */
    public void setAuthUserId(String authUserId) {
        this.authUserId = (authUserId == null || authUserId.isBlank()) ? null : authUserId.trim();
    }

    public String getAuthUserId() {
        return authUserId;
    }

    /** Returns true only when a live Supabase Auth JWT and user UUID are present for RLS-protected writes. */
    public boolean hasAuthenticatedCloudSession() {
        return authAccessToken != null && !authAccessToken.isBlank()
                && authUserId != null && !authUserId.isBlank();
    }

    /** Optional supplier invoked before authenticated HTTP requests to refresh an expired JWT cleanly. */
    public void setTokenRefresher(Supplier<String> tokenRefresher) {
        this.tokenRefresher = tokenRefresher;
    }

    public static boolean isCloudSyncDisabled() {
        if (Boolean.getBoolean("maybidetba.disableCloudSync")) {
            return true;
        }
        for (StackTraceElement el : Thread.currentThread().getStackTrace()) {
            String cn = el.getClassName();
            if (cn.startsWith("org.junit.") || cn.startsWith("org.apache.maven.surefire.")) {
                return true;
            }
        }
        return false;
    }

    public boolean isConfigured() {
        if (isCloudSyncDisabled()) {
            return false;
        }
        String url = appPreferences.getSupabaseUrl();
        String key = appPreferences.getSupabasePublishableKey();
        return url != null && !url.isBlank()
                && key != null && !key.isBlank()
                && !key.trim().startsWith("sb_secret_");
    }

    public void validateReadOnlyCredentials(String supabaseUrl, String publishableKey) {
        if (supabaseUrl == null || supabaseUrl.isBlank()) {
            throw new IllegalArgumentException("Supabase URL is required (set SUPABASE_URL in .env or Settings).");
        }
        if (publishableKey == null || publishableKey.isBlank()) {
            throw new IllegalArgumentException(
                    "Supabase Publishable Key is required (set SUPABASE_PUBLISHABLE_KEY in .env or Settings).");
        }
        if (publishableKey.trim().startsWith("sb_secret_")) {
            throw new SecurityException(
                    "SECRET HYGIENE VIOLATION: Desktop app must ONLY use SUPABASE_PUBLISHABLE_KEY (sb_publishable_...), never SUPABASE_SECRET_KEY.");
        }
    }

    /** Full 7-table two-way sync aligned with SCHEMA.md using deterministic UUID matching and batched upserts. */
    public FullSyncResult fullSync(String supabaseUrl, String publishableKey, User actor)
            throws IOException, InterruptedException, SQLException {
        validateReadOnlyCredentials(supabaseUrl, publishableKey);
        String baseUrl = supabaseUrl.trim().replaceAll("/+$", "");
        String key = publishableKey.trim();

        // 1. Pull venues + restrooms (captures & persists Supabase cloud_id UUIDs into local SQLite)
        SyncResult pullRes = syncFromSupabase(baseUrl, key, actor);

        // 2. Pull source_posts, reviews, status_reports, and own user_favorites (matched deterministically by cloud_id UUID)
        int pulledSourcePosts = pullSourcePostsIfAvailable(baseUrl, key);
        int pulledReviews = pullReviewsIfAvailable(baseUrl, key);
        int pulledReports = pullStatusReportsIfAvailable(baseUrl, key);
        int pulledFavorites = pullFavoritesIfAvailable(baseUrl, key);

        int pushedVenues = 0;
        int pushedRestrooms = 0;
        int pushedReviews = 0;
        int pushedReports = 0;
        int pushedFavorites = 0;
        int pushedAuditLogs = 0;

        // 3–5. Push operations require an authenticated Supabase Auth JWT (strict RLS lockdown blocks anon writes)
        if (hasAuthenticatedCloudSession()) {
            // 3. Insert-only (ignore-duplicates) local venues & resolve existing cloud UUIDs without overwriting verified venues
            List<Venue> allVenues = venueDao.findAll();
            Map<Long, String> venueUuidByLocalId = batchUpsertVenues(baseUrl, key, allVenues);
            venueDao.batchUpdateCloudIds(venueUuidByLocalId);
            pushedVenues = venueUuidByLocalId.size();

            // 4. Insert-only (ignore-duplicates) unsynced restrooms & resolve cloud UUIDs without overwriting verified restrooms
            List<Restroom> allRestrooms = restroomDao.findAllWithVenue();
            Map<Long, String> restroomUuidByLocalId = batchUpsertRestrooms(baseUrl, key, allRestrooms, venueUuidByLocalId);
            restroomDao.batchUpdateCloudIds(restroomUuidByLocalId);
            pushedRestrooms = restroomUuidByLocalId.size();

            // 5. Push own reviews, status_reports, favorites, and audit_logs with auth_user_id ownership
            Map<String, Map<String, Object>> reviewPayloads = new LinkedHashMap<>();
            Map<String, Map<String, Object>> reportPayloads = new LinkedHashMap<>();
            for (Restroom r : allRestrooms) {
                String rUuid = restroomUuidByLocalId.get(r.id());
                if (rUuid == null) continue;
                for (Review rev : reviewDao.findByRestroomId(r.id())) {
                    if (actor != null && rev.userId() != null && !rev.userId().equals(actor.id())) continue;
                    Map<String, Object> body = buildReviewPayload(rUuid, rev);
                    reviewPayloads.put((String) body.get("review_key"), body);
                }
                for (StatusReport sr : statusReportDao.findByRestroomId(r.id())) {
                    if (actor != null && sr.reportedBy() != null && !sr.reportedBy().equals(actor.id())) continue;
                    Map<String, Object> body = buildStatusReportPayload(rUuid, sr);
                    reportPayloads.put((String) body.get("report_key"), body);
                }
            }
            pushedReviews = batchUpsertRows(baseUrl + "/rest/v1/reviews?on_conflict=review_key", key,
                    new ArrayList<>(reviewPayloads.values()), true);
            pushedReports = batchUpsertRows(baseUrl + "/rest/v1/status_reports?on_conflict=report_key", key,
                    new ArrayList<>(reportPayloads.values()), true);

            Map<String, Map<String, Object>> favPayloads = new LinkedHashMap<>();
            if (actor != null) {
                Set<Long> favIds = favoriteDao.findFavoriteRestroomIds(actor.id());
                for (Long rid : favIds) {
                    String rUuid = restroomUuidByLocalId.get(rid);
                    if (rUuid != null) {
                        Map<String, Object> body = new LinkedHashMap<>();
                        body.put("username", actor.username());
                        body.put("restroom_id", rUuid);
                        body.put("auth_user_id", authUserId);
                        favPayloads.put(actor.username() + "|" + rUuid, body);
                    }
                }
            }
            pushedFavorites = batchUpsertRows(baseUrl + "/rest/v1/user_favorites?on_conflict=username,restroom_id", key,
                    new ArrayList<>(favPayloads.values()), true);

            Map<String, Map<String, Object>> logPayloads = new LinkedHashMap<>();
            for (AuditLog log : auditLogDao.findRecent(100)) {
                Map<String, Object> body = buildAuditLogPayload(log);
                logPayloads.put((String) body.get("log_key"), body);
            }
            pushedAuditLogs = batchUpsertRows(baseUrl + "/rest/v1/audit_logs?on_conflict=log_key", key,
                    new ArrayList<>(logPayloads.values()), true);
        }

        AuditLog syncLog = new AuditLog(
                0,
                actor != null ? actor.id() : null,
                actor != null ? actor.displayName() : "SYSTEM",
                "FULL_SYNC_SUPABASE",
                "restrooms",
                0L,
                String.format("Paginated UUID sync: pulled=%d restrooms/%d rev/%d flg/%d fav/%d src, pushed=%d venues/%d restrooms/%d reviews/%d flags/%d logs",
                        pullRes.restroomsImported(), pulledReviews, pulledReports, pulledFavorites, pulledSourcePosts,
                        pushedVenues, pushedRestrooms, pushedReviews, pushedReports, pushedAuditLogs),
                LocalDateTime.now()
        );
        auditLogDao.insert(syncLog);
        if (hasAuthenticatedCloudSession()) {
            tryUpsertAuditLog(baseUrl, key, syncLog);
        }

        return new FullSyncResult(
                pullRes.venuesCreated(),
                pullRes.restroomsImported(),
                pulledReviews,
                pulledReports,
                pulledSourcePosts,
                pulledFavorites,
                pushedVenues,
                pushedRestrooms,
                pushedReviews,
                pushedReports,
                pushedFavorites,
                pushedAuditLogs
        );
    }

    // ==================== Non-Blocking Auto-Save Hooks ====================

    public void autoSaveVenueAsync(Venue venue) {
        if (!isConfigured() || venue == null) return;
        if (!hasAuthenticatedCloudSession()) {
            notifyListener("Saved locally (sign in with cloud email to sync)");
            return;
        }
        autoSaveExecutor.submit(() -> {
            try {
                upsertVenue(activeBaseUrl(), activeKey(), venue);
                notifyListener("Cloud synced venue: " + venue.name());
            } catch (Exception ignored) {
                notifyListener("Saved locally (cloud sync pending)");
            }
        });
    }

    public void autoSaveRestroomAsync(long restroomId) {
        if (!isConfigured()) return;
        if (!hasAuthenticatedCloudSession()) {
            notifyListener("Saved locally (sign in with cloud email to sync)");
            return;
        }
        autoSaveExecutor.submit(() -> {
            try {
                Restroom r = restroomDao.findById(restroomId).orElse(null);
                if (r == null) return;
                String baseUrl = activeBaseUrl();
                String key = activeKey();
                String vUuid = ensureVenueUuid(baseUrl, key, r.venueId());
                if (vUuid != null) {
                    upsertRestroom(baseUrl, key, r, vUuid);
                    notifyListener("Cloud saved: " + r.venueName());
                }
            } catch (Exception ignored) {
                notifyListener("Saved locally (cloud sync pending)");
            }
        });
    }

    /** Calls the safe SECURITY DEFINER confirm_restroom_working RPC instead of directly overwriting verified rows. */
    public void autoConfirmStillWorkingAsync(long restroomId) {
        if (!isConfigured() || !hasAuthenticatedCloudSession()) return;
        autoSaveExecutor.submit(() -> {
            try {
                String baseUrl = activeBaseUrl();
                String key = activeKey();
                String rUuid = ensureRestroomUuid(baseUrl, key, restroomId);
                if (rUuid == null) return;
                HttpRequest req = baseRequest(URI.create(baseUrl + "/rest/v1/rpc/confirm_restroom_working"), key)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(toJson(Map.of("p_restroom_id", rUuid)), StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (is2xx(resp)) {
                    notifyListener("Cloud confirmed restroom working");
                }
            } catch (Exception ignored) {
            }
        });
    }

    public void autoSaveReviewAsync(long restroomId, Review review) {
        if (!isConfigured() || review == null || !hasAuthenticatedCloudSession()) return;
        autoSaveExecutor.submit(() -> {
            try {
                String baseUrl = activeBaseUrl();
                String key = activeKey();
                String rUuid = ensureRestroomUuid(baseUrl, key, restroomId);
                if (rUuid != null && tryUpsertReview(baseUrl, key, rUuid, review)) {
                    notifyListener("Cloud saved review");
                }
            } catch (Exception ignored) {
            }
        });
    }

    public void autoSaveStatusReportAsync(long restroomId, StatusReport report) {
        if (!isConfigured() || report == null || !hasAuthenticatedCloudSession()) return;
        autoSaveExecutor.submit(() -> {
            try {
                String baseUrl = activeBaseUrl();
                String key = activeKey();
                String rUuid = ensureRestroomUuid(baseUrl, key, restroomId);
                if (rUuid != null && tryUpsertStatusReport(baseUrl, key, rUuid, report)) {
                    notifyListener("Cloud saved status flag");
                }
            } catch (Exception ignored) {
            }
        });
    }

    public void autoSaveFavoriteAsync(String username, long restroomId, boolean favorited) {
        if (!isConfigured() || username == null || username.isBlank() || !hasAuthenticatedCloudSession()) return;
        autoSaveExecutor.submit(() -> {
            try {
                String baseUrl = activeBaseUrl();
                String key = activeKey();
                String rUuid = ensureRestroomUuid(baseUrl, key, restroomId);
                if (rUuid == null) return;
                if (favorited) {
                    tryUpsertFavorite(baseUrl, key, username, rUuid);
                } else {
                    tryDeleteFavorite(baseUrl, key, username, rUuid);
                }
            } catch (Exception ignored) {
            }
        });
    }

    public void autoSaveAuditLogAsync(AuditLog log) {
        if (!isConfigured() || log == null || !hasAuthenticatedCloudSession()) return;
        autoSaveExecutor.submit(() -> tryUpsertAuditLog(activeBaseUrl(), activeKey(), log));
    }

    // ==================== Pull Operations (Paginated + Ordered) ====================

    public SyncResult syncFromSupabase(String supabaseUrl, String publishableKey, User actor)
            throws IOException, InterruptedException, SQLException {
        validateReadOnlyCredentials(supabaseUrl, publishableKey);

        String baseUrl = supabaseUrl.trim().replaceAll("/+$", "");
        String key = publishableKey.trim();

        // Try extended 002 select first with full Range pagination + newest-first ordering;
        // cleanly fall back to core 001 select if 002 hasn't been applied yet
        String extendedSelect = "id,location_detail,gender_access,bidet_status,water_pressure," +
                "has_tissue,has_soap,has_hand_dryer,is_paid,fee_php,last_reported_at,created_at," +
                "building_wing,floor_level,landmark_hint,bidet_type,has_working_lock," +
                "has_aircon,is_pwd_accessible,verification_status,last_verified_at," +
                "venues!inner(id,canonical_key,name,category,branch,city,province_or_region,address,latitude,longitude)";
        List<Map<String, Object>> rows;
        try {
            rows = fetchAllPaginatedRows(
                    baseUrl + "/rest/v1/restrooms?select=" + URLEncoder.encode(extendedSelect, StandardCharsets.UTF_8),
                    key,
                    "created_at.desc,id.desc",
                    DEFAULT_PAGE_SIZE
            );
        } catch (IOException fallbackEx) {
            String coreSelect = "id,location_detail,gender_access,bidet_status,water_pressure," +
                    "has_tissue,has_soap,has_hand_dryer,is_paid,fee_php,last_reported_at,created_at," +
                    "venues!inner(id,canonical_key,name,category,branch,city,province_or_region,address,latitude,longitude)";
            rows = fetchAllPaginatedRows(
                    baseUrl + "/rest/v1/restrooms?select=" + URLEncoder.encode(coreSelect, StandardCharsets.UTF_8),
                    key,
                    "created_at.desc,id.desc",
                    DEFAULT_PAGE_SIZE
            );
        }

        return importParsedRestroomRows(rows, actor);
    }

    /**
     * Fetches ALL pages from a Supabase PostgREST endpoint using Range-Unit/Range pagination
     * and an explicit deterministic ORDER BY clause so datasets > 1,000 rows are never truncated.
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> fetchAllPaginatedRows(String endpointBaseUrl, String key,
                                                           String orderBy, int pageSize)
            throws IOException, InterruptedException {
        int safePageSize = Math.max(1, pageSize);
        String orderedUrl = endpointBaseUrl;
        if (orderBy != null && !orderBy.isBlank()) {
            String sep = endpointBaseUrl.contains("?") ? "&" : "?";
            orderedUrl = endpointBaseUrl + sep + "order=" + URLEncoder.encode(orderBy, StandardCharsets.UTF_8);
        }

        List<Map<String, Object>> allRows = new ArrayList<>();
        for (int page = 0; page < MAX_PAGINATION_PAGES; page++) {
            int start = page * safePageSize;
            int end = start + safePageSize - 1;
            HttpResponse<String> response = sendGetRange(URI.create(orderedUrl), key, start, end);
            if (response.statusCode() == 416) {
                break;
            }
            if (!is2xx(response)) {
                String body = response.body() != null ? response.body() : "";
                throw new IOException("Supabase paginated fetch failed (HTTP " + response.statusCode() + "): "
                        + body.substring(0, Math.min(240, body.length())));
            }
            Object parsed = new MiniJsonParser(response.body()).parse();
            if (!(parsed instanceof List<?> batch)) {
                throw new IllegalArgumentException("Unexpected Supabase response format (expected JSON array).");
            }
            for (Object item : batch) {
                if (item instanceof Map<?, ?> rawRow) {
                    allRows.add((Map<String, Object>) rawRow);
                }
            }
            if (batch.size() < safePageSize) {
                break;
            }
        }
        return allRows;
    }

    /** Parses a Supabase PostgREST JSON array and idempotently merges venues + restrooms into local SQLite. */
    public SyncResult importJsonPayload(String jsonBody, User actor) throws SQLException {
        Object parsed = new MiniJsonParser(jsonBody).parse();
        if (!(parsed instanceof List<?> rows)) {
            throw new IllegalArgumentException("Unexpected Supabase response format (expected JSON array).");
        }
        return importParsedRestroomRows(rows, actor);
    }

    @SuppressWarnings("unchecked")
    private SyncResult importParsedRestroomRows(List<?> rows, User actor) throws SQLException {

        List<Venue> existingVenues = new ArrayList<>(venueDao.findAll());
        List<Restroom> existingRestrooms = new ArrayList<>(restroomDao.findAllWithVenue());
        Map<String, Long> venueLocalIdByCloudId = venueDao.findLocalIdsByCloudId();
        Map<String, Long> restroomLocalIdByCloudId = restroomDao.findLocalIdsByCloudId();
        Map<Long, Venue> venueById = new HashMap<>();
        for (Venue v : existingVenues) venueById.put(v.id(), v);
        Map<Long, Restroom> restroomById = new HashMap<>();
        for (Restroom r : existingRestrooms) restroomById.put(r.id(), r);

        Map<Long, String> venueCloudUpdates = new HashMap<>();
        Map<Long, String> restroomCloudUpdates = new HashMap<>();

        int venuesCreated = 0;
        int restroomsImported = 0;
        int skippedDuplicates = 0;

        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> rawRow)) continue;
            Map<String, Object> row = (Map<String, Object>) rawRow;
            Object venueObj = row.get("venues");
            if (!(venueObj instanceof Map<?, ?> rawVenue)) continue;
            Map<String, Object> vMap = (Map<String, Object>) rawVenue;

            String vName = str(vMap.get("name"));
            if (vName == null || vName.isBlank()) continue;

            String cloudVenueId = str(vMap.get("id"));
            String cloudRestroomId = str(row.get("id"));
            String branch = str(vMap.get("branch"));
            String city = str(vMap.get("city"));
            String province = str(vMap.get("province_or_region"));
            String category = str(vMap.get("category"));
            String address = str(vMap.get("address"));
            Double lat = nullableDouble(vMap.get("latitude"));
            Double lon = nullableDouble(vMap.get("longitude"));

            String effectiveCity = (city != null && !city.isBlank()) ? city : "Unspecified";
            String effectiveProvince = (province != null && !province.isBlank()) ? province : "Philippines";

            Venue matchedVenue = null;
            if (cloudVenueId != null && venueLocalIdByCloudId.containsKey(cloudVenueId)) {
                matchedVenue = venueById.get(venueLocalIdByCloudId.get(cloudVenueId));
            }
            if (matchedVenue == null) {
                matchedVenue = findMatchingVenue(existingVenues, vName, effectiveCity);
            }
            if (matchedVenue == null) {
                matchedVenue = venueDao.insert(new Venue(
                        0, vName,
                        (category != null && !category.isBlank()) ? category : "OTHER",
                        effectiveCity, effectiveProvince,
                        address != null ? address : "", lat, lon
                ));
                existingVenues.add(matchedVenue);
                venueById.put(matchedVenue.id(), matchedVenue);
                venuesCreated++;
            }
            if (cloudVenueId != null && !cloudVenueId.isBlank()) {
                venueLocalIdByCloudId.put(cloudVenueId, matchedVenue.id());
                venueCloudUpdates.put(matchedVenue.id(), cloudVenueId);
            }

            String locationDetail = str(row.get("location_detail"));
            if (locationDetail == null || locationDetail.isBlank()) {
                locationDetail = "General CR";
            }
            String buildingWing = str(row.get("building_wing"));
            if ((buildingWing == null || buildingWing.isBlank()) && branch != null) {
                buildingWing = branch;
            }
            String floorLevel = str(row.get("floor_level"));
            if (floorLevel == null || floorLevel.isBlank()) {
                floorLevel = extractFloorPrefix(locationDetail);
            }
            String landmarkHint = str(row.get("landmark_hint"));
            if (landmarkHint == null || landmarkHint.isBlank()) {
                landmarkHint = locationDetail;
            }

            long targetVenueId = matchedVenue.id();
            Restroom matchedRestroom = null;
            if (cloudRestroomId != null && restroomLocalIdByCloudId.containsKey(cloudRestroomId)) {
                matchedRestroom = restroomById.get(restroomLocalIdByCloudId.get(cloudRestroomId));
            }
            if (matchedRestroom == null) {
                String normLoc = NormalizationUtil.normalize(locationDetail);
                String normLandmark = NormalizationUtil.normalize(landmarkHint);
                for (Restroom er : existingRestrooms) {
                    if (er.venueId() == targetVenueId
                            && (NormalizationUtil.normalize(er.landmarkHint()).equals(normLoc)
                            || NormalizationUtil.normalize(er.landmarkHint()).equals(normLandmark)
                            || NormalizationUtil.normalize(er.floorLevel() + " " + er.landmarkHint()).equals(normLoc)
                            || NormalizationUtil.normalize(buildLocationDetail(er)).equals(normLoc))) {
                        matchedRestroom = er;
                        break;
                    }
                }
            }
            if (matchedRestroom != null) {
                if (cloudRestroomId != null && !cloudRestroomId.isBlank()) {
                    restroomLocalIdByCloudId.put(cloudRestroomId, matchedRestroom.id());
                    restroomCloudUpdates.put(matchedRestroom.id(), cloudRestroomId);
                }
                skippedDuplicates++;
                continue;
            }

            BidetStatus bidetStatus = mapBidetStatusFromSupabase(str(row.get("bidet_status")), str(row.get("water_pressure")));
            BidetType bidetType = mapBidetTypeFromSupabase(str(row.get("bidet_type")), bidetStatus);
            GenderAccess gender = mapGenderFromSupabase(str(row.get("gender_access")));
            VerificationStatus verStatus = mapVerificationFromSupabase(str(row.get("verification_status")));
            double fee = num(row.get("fee_php"), 0.0);
            boolean hasTissue = bool(row.get("has_tissue"), false);
            boolean hasSoap = bool(row.get("has_soap"), false);
            boolean hasLock = bool(row.get("has_working_lock"), true);
            boolean hasAircon = bool(row.get("has_aircon"), false);
            boolean isPwd = bool(row.get("is_pwd_accessible"), gender == GenderAccess.PWD_ONLY);
            LocalDateTime lastVer = parseIsoLocalDateTime(str(row.get("last_verified_at")));
            if (lastVer == null) {
                lastVer = parseIsoLocalDateTime(str(row.get("last_reported_at")));
            }
            LocalDateTime now = LocalDateTime.now();

            Restroom inserted = restroomDao.insert(new Restroom(
                    0,
                    targetVenueId,
                    buildingWing != null ? buildingWing : "",
                    floorLevel,
                    landmarkHint,
                    gender,
                    bidetStatus,
                    bidetType,
                    Math.max(0.0, fee),
                    hasTissue,
                    hasSoap,
                    hasLock,
                    hasAircon,
                    isPwd,
                    null,
                    verStatus,
                    lastVer != null ? lastVer : now,
                    actor != null ? actor.id() : null,
                    now,
                    now,
                    null, null, null, null, null,
                    0.0, 0.0, 0.0, 0.0, 0, "Unrated", 0
            ));
            existingRestrooms.add(inserted);
            restroomById.put(inserted.id(), inserted);
            if (cloudRestroomId != null && !cloudRestroomId.isBlank()) {
                restroomLocalIdByCloudId.put(cloudRestroomId, inserted.id());
                restroomCloudUpdates.put(inserted.id(), cloudRestroomId);
            }
            restroomsImported++;
        }

        venueDao.batchUpdateCloudIds(venueCloudUpdates);
        restroomDao.batchUpdateCloudIds(restroomCloudUpdates);

        auditLogDao.insert(new AuditLog(
                0,
                actor != null ? actor.id() : null,
                actor != null ? actor.displayName() : "SYSTEM",
                "SYNC_SUPABASE",
                "restrooms",
                0L,
                String.format("Supabase sync: fetched=%d, newVenues=%d, imported=%d, skipped=%d",
                        rows.size(), venuesCreated, restroomsImported, skippedDuplicates),
                LocalDateTime.now()
        ));

        return new SyncResult(rows.size(), venuesCreated, restroomsImported, skippedDuplicates);
    }

    public int importSourcePostsJson(String jsonBody) throws SQLException {
        Object parsed = new MiniJsonParser(jsonBody).parse();
        if (!(parsed instanceof List<?> rows)) return 0;
        return importParsedSourcePostRows(rows);
    }

    @SuppressWarnings("unchecked")
    private int importParsedSourcePostRows(List<?> rows) throws SQLException {
        List<Restroom> localRestrooms = restroomDao.findAllWithVenue();
        Map<String, Long> restroomIdByCloudId = restroomDao.findLocalIdsByCloudId();
        int count = 0;
        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> raw)) continue;
            Map<String, Object> m = (Map<String, Object>) raw;
            String postHash = str(m.get("post_hash"));
            String rawText = str(m.get("raw_text"));
            if (postHash == null || postHash.isBlank() || rawText == null || rawText.isBlank()) continue;

            Long localRestroomId = null;
            String cloudRestroomId = str(m.get("restroom_id"));
            if (cloudRestroomId != null) {
                localRestroomId = restroomIdByCloudId.get(cloudRestroomId);
            }
            if (localRestroomId == null && m.get("restrooms") instanceof Map<?, ?> rRaw) {
                Map<String, Object> rMap = (Map<String, Object>) rRaw;
                if (rMap.get("venues") instanceof Map<?, ?> vRaw) {
                    Map<String, Object> vMap = (Map<String, Object>) vRaw;
                    Restroom match = findLocalRestroom(localRestrooms, str(vMap.get("name")), str(rMap.get("location_detail")));
                    if (match != null) {
                        localRestroomId = match.id();
                    }
                }
            }

            sourcePostDao.upsert(new SourcePost(
                    0,
                    postHash,
                    localRestroomId,
                    str(m.get("source_url")),
                    str(m.get("post_date")),
                    rawText,
                    str(m.get("extraction_confidence")) != null ? str(m.get("extraction_confidence")) : "MEDIUM",
                    bool(m.get("needs_manual_review"), false),
                    LocalDateTime.now()
            ));
            count++;
        }
        return count;
    }

    private int pullSourcePostsIfAvailable(String baseUrl, String key) {
        try {
            String sel = URLEncoder.encode(
                    "id,restroom_id,post_hash,source_url,post_date,raw_text,extraction_confidence,needs_manual_review,ingested_at," +
                            "restrooms(location_detail,venues(name))",
                    StandardCharsets.UTF_8);
            List<Map<String, Object>> rows = fetchAllPaginatedRows(
                    baseUrl + "/rest/v1/source_posts?select=" + sel,
                    key,
                    "ingested_at.desc,id.desc",
                    DEFAULT_PAGE_SIZE
            );
            return importParsedSourcePostRows(rows);
        } catch (Exception ignored) {
            return 0;
        }
    }

    @SuppressWarnings("unchecked")
    private int pullReviewsIfAvailable(String baseUrl, String key) {
        try {
            String sel = URLEncoder.encode(
                    "id,restroom_id,reviewer_name,water_pressure_rating,cleanliness_rating,poopability_rating," +
                            "crowd_level,field_notes,visited_date,created_at,restrooms!inner(location_detail,venues!inner(name,city))",
                    StandardCharsets.UTF_8);
            List<Map<String, Object>> rows = fetchAllPaginatedRows(
                    baseUrl + "/rest/v1/reviews?select=" + sel,
                    key,
                    "created_at.desc,id.desc",
                    DEFAULT_PAGE_SIZE
            );

            List<Restroom> localRestrooms = restroomDao.findAllWithVenue();
            Map<String, Long> restroomIdByCloudId = restroomDao.findLocalIdsByCloudId();
            int imported = 0;
            for (Map<String, Object> m : rows) {
                Long localRestroomId = resolveLocalRestroomId(m, restroomIdByCloudId, localRestrooms);
                if (localRestroomId == null) continue;

                String notes = str(m.get("field_notes"));
                String visited = str(m.get("visited_date"));
                String reviewer = str(m.get("reviewer_name"));
                if (notes == null || notes.isBlank()) continue;

                List<Review> existing = reviewDao.findByRestroomId(localRestroomId);
                boolean already = existing.stream().anyMatch(ex ->
                        ex.fieldNotes().equalsIgnoreCase(notes)
                                && (visited == null || ex.visitedDate().equals(visited)));
                if (already) continue;

                CrowdLevel crowd = CrowdLevel.MODERATE;
                String crowdRaw = str(m.get("crowd_level"));
                if (crowdRaw != null) {
                    try { crowd = CrowdLevel.valueOf(crowdRaw.toUpperCase()); } catch (IllegalArgumentException ignored) {}
                }
                reviewDao.insert(new Review(
                        0, localRestroomId, null,
                        reviewer != null && !reviewer.isBlank() ? reviewer : "Community",
                        (int) num(m.get("water_pressure_rating"), 4),
                        Math.max(1, (int) num(m.get("cleanliness_rating"), 4)),
                        Math.max(1, (int) num(m.get("poopability_rating"), 4)),
                        crowd,
                        notes,
                        visited != null && !visited.isBlank() ? visited : DateTimeUtil.formatDateOnly(LocalDateTime.now()),
                        LocalDateTime.now()
                ));
                imported++;
            }
            return imported;
        } catch (Exception ignored) {
            return 0;
        }
    }

    @SuppressWarnings("unchecked")
    private int pullStatusReportsIfAvailable(String baseUrl, String key) {
        try {
            String sel = URLEncoder.encode(
                    "id,restroom_id,reporter_name,issue_type,details,status,created_at,restrooms!inner(location_detail,venues!inner(name))",
                    StandardCharsets.UTF_8);
            List<Map<String, Object>> rows = fetchAllPaginatedRows(
                    baseUrl + "/rest/v1/status_reports?select=" + sel,
                    key,
                    "created_at.desc,id.desc",
                    DEFAULT_PAGE_SIZE
            );

            List<Restroom> localRestrooms = restroomDao.findAllWithVenue();
            Map<String, Long> restroomIdByCloudId = restroomDao.findLocalIdsByCloudId();
            int imported = 0;
            for (Map<String, Object> m : rows) {
                Long localRestroomId = resolveLocalRestroomId(m, restroomIdByCloudId, localRestrooms);
                if (localRestroomId == null) continue;

                String issueRaw = str(m.get("issue_type"));
                if (issueRaw == null) continue;
                FlagIssueType issueType;
                try {
                    issueType = FlagIssueType.valueOf(issueRaw.toUpperCase());
                } catch (IllegalArgumentException e) {
                    continue;
                }
                String details = str(m.get("details"));
                String reporter = str(m.get("reporter_name"));
                FlagStatus status = FlagStatus.OPEN;
                String statusRaw = str(m.get("status"));
                if (statusRaw != null) {
                    try { status = FlagStatus.valueOf(statusRaw.toUpperCase()); } catch (IllegalArgumentException ignored) {}
                }

                List<StatusReport> existing = statusReportDao.findByRestroomId(localRestroomId);
                String safeDet = details != null ? details : "";
                boolean already = existing.stream().anyMatch(ex ->
                        ex.issueType() == issueType
                                && safeDet.equalsIgnoreCase(ex.details() != null ? ex.details() : ""));
                if (already) continue;

                statusReportDao.insert(new StatusReport(
                        0, localRestroomId, null,
                        reporter != null && !reporter.isBlank() ? reporter : "Community",
                        issueType, details, status, null, LocalDateTime.now(), null, null
                ));
                imported++;
            }
            return imported;
        } catch (Exception ignored) {
            return 0;
        }
    }

    @SuppressWarnings("unchecked")
    private int pullFavoritesIfAvailable(String baseUrl, String key) {
        if (!hasAuthenticatedCloudSession()) {
            return 0;
        }
        try {
            String sel = URLEncoder.encode(
                    "username,restroom_id,created_at,restrooms!inner(location_detail,venues!inner(name))",
                    StandardCharsets.UTF_8);
            String uid = URLEncoder.encode(authUserId, StandardCharsets.UTF_8);
            List<Map<String, Object>> rows = fetchAllPaginatedRows(
                    baseUrl + "/rest/v1/user_favorites?select=" + sel + "&auth_user_id=eq." + uid,
                    key,
                    "created_at.desc,restroom_id.desc",
                    DEFAULT_PAGE_SIZE
            );

            List<Restroom> localRestrooms = restroomDao.findAllWithVenue();
            Map<String, Long> restroomIdByCloudId = restroomDao.findLocalIdsByCloudId();
            int imported = 0;
            for (Map<String, Object> m : rows) {
                String username = str(m.get("username"));
                if (username == null || username.isBlank()) continue;
                User localUser = userDao.findByUsername(username)
                        .or(() -> {
                            try { return userDao.findByEmail(username); } catch (SQLException e) { return java.util.Optional.empty(); }
                        })
                        .orElse(null);
                if (localUser == null) continue;

                Long localRestroomId = resolveLocalRestroomId(m, restroomIdByCloudId, localRestrooms);
                if (localRestroomId == null) continue;

                if (!favoriteDao.isFavorite(localUser.id(), localRestroomId)) {
                    favoriteDao.toggle(localUser.id(), localRestroomId);
                    imported++;
                }
            }
            return imported;
        } catch (Exception ignored) {
            return 0;
        }
    }

    @SuppressWarnings("unchecked")
    private Long resolveLocalRestroomId(Map<String, Object> row,
                                        Map<String, Long> restroomIdByCloudId,
                                        List<Restroom> localRestrooms) {
        String cloudRestroomId = str(row.get("restroom_id"));
        if (cloudRestroomId != null && restroomIdByCloudId.containsKey(cloudRestroomId)) {
            return restroomIdByCloudId.get(cloudRestroomId);
        }
        Object rObj = row.get("restrooms");
        if (rObj instanceof Map<?, ?> rRaw) {
            Map<String, Object> rMap = (Map<String, Object>) rRaw;
            Object vObj = rMap.get("venues");
            if (vObj instanceof Map<?, ?> vRaw) {
                Map<String, Object> vMap = (Map<String, Object>) vRaw;
                Restroom match = findLocalRestroom(localRestrooms, str(vMap.get("name")), str(rMap.get("location_detail")));
                if (match != null) {
                    return match.id();
                }
            }
        }
        return null;
    }

    // ==================== Push / Safe Insert Helpers (No Overwrite of Verified Data) ====================

    @SuppressWarnings("unchecked")
    private Map<Long, String> batchUpsertVenues(String baseUrl, String key, List<Venue> venues)
            throws IOException, InterruptedException {
        Map<Long, String> result = new HashMap<>();
        if (venues == null || venues.isEmpty()) return result;

        // First populate any already-known cloud UUIDs from SQLite
        Map<String, Long> knownLocalByCloud = new HashMap<>();
        try {
            knownLocalByCloud.putAll(venueDao.findLocalIdsByCloudId());
        } catch (SQLException ignored) {
        }
        Map<Long, String> knownCloudByLocal = new HashMap<>();
        for (Map.Entry<String, Long> e : knownLocalByCloud.entrySet()) {
            knownCloudByLocal.put(e.getValue(), e.getKey());
        }

        // Pull existing cloud venues (paginated) so we reuse existing canonical_keys WITHOUT overwriting them
        Map<String, String> existingCloudIdByCanonical = new HashMap<>();
        try {
            List<Map<String, Object>> cloudVenues = fetchAllPaginatedRows(
                    baseUrl + "/rest/v1/venues?select=id,canonical_key",
                    key,
                    "created_at.desc,id.desc",
                    DEFAULT_PAGE_SIZE
            );
            for (Map<String, Object> row : cloudVenues) {
                String uuid = str(row.get("id"));
                String ck = str(row.get("canonical_key"));
                if (uuid != null && ck != null) {
                    existingCloudIdByCanonical.putIfAbsent(ck, uuid);
                }
            }
        } catch (Exception ignored) {
        }

        Map<String, List<Long>> newLocalIdsByCanonical = new LinkedHashMap<>();
        Map<String, Map<String, Object>> newPayloadsByCanonical = new LinkedHashMap<>();
        for (Venue v : venues) {
            if (knownCloudByLocal.containsKey(v.id())) {
                result.put(v.id(), knownCloudByLocal.get(v.id()));
                continue;
            }
            Map<String, Object> payload = buildVenuePayload(v);
            String ck = str(payload.get("canonical_key"));
            if (ck == null || ck.isBlank()) continue;
            if (existingCloudIdByCanonical.containsKey(ck)) {
                result.put(v.id(), existingCloudIdByCanonical.get(ck));
                continue;
            }
            newPayloadsByCanonical.putIfAbsent(ck, payload);
            newLocalIdsByCanonical.computeIfAbsent(ck, k -> new ArrayList<>()).add(v.id());
        }

        // Insert ONLY genuinely new venues with ignore-duplicates (never merge-duplicates over verified venues)
        List<Map<String, Object>> payloads = new ArrayList<>(newPayloadsByCanonical.values());
        URI endpoint = URI.create(baseUrl + "/rest/v1/venues?on_conflict=canonical_key");
        for (int start = 0; start < payloads.size(); start += BATCH_SIZE) {
            List<Map<String, Object>> chunk = payloads.subList(start, Math.min(payloads.size(), start + BATCH_SIZE));
            HttpResponse<String> resp = sendPostInsertIgnoreReturn(endpoint, key, toJson(chunk));
            if (!is2xx(resp)) {
                continue;
            }
            Object parsed = new MiniJsonParser(resp.body()).parse();
            if (parsed instanceof List<?> list) {
                for (Object item : list) {
                    if (!(item instanceof Map<?, ?> raw)) continue;
                    Map<String, Object> row = (Map<String, Object>) raw;
                    String uuid = str(row.get("id"));
                    String ck = str(row.get("canonical_key"));
                    if (uuid != null && ck != null && newLocalIdsByCanonical.containsKey(ck)) {
                        for (Long lid : newLocalIdsByCanonical.get(ck)) {
                            result.put(lid, uuid);
                        }
                    }
                }
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<Long, String> batchUpsertRestrooms(String baseUrl, String key, List<Restroom> restrooms,
                                                   Map<Long, String> venueUuidByLocalId)
            throws IOException, InterruptedException {
        Map<Long, String> result = new HashMap<>();
        if (restrooms == null || restrooms.isEmpty()) return result;

        Map<Long, String> knownCloudByLocal = new HashMap<>();
        try {
            for (Map.Entry<String, Long> e : restroomDao.findLocalIdsByCloudId().entrySet()) {
                knownCloudByLocal.put(e.getValue(), e.getKey());
            }
        } catch (SQLException ignored) {
        }

        // Build map of existing cloud restrooms so we NEVER overwrite verified cloud entries
        Map<String, String> existingCloudByComposite = new HashMap<>();
        try {
            List<Map<String, Object>> cloudRows = fetchAllPaginatedRows(
                    baseUrl + "/rest/v1/restrooms?select=id,venue_id,location_detail,gender_access",
                    key,
                    "created_at.desc,id.desc",
                    DEFAULT_PAGE_SIZE
            );
            for (Map<String, Object> row : cloudRows) {
                String uuid = str(row.get("id"));
                String vUuid = str(row.get("venue_id"));
                String loc = str(row.get("location_detail"));
                String gen = str(row.get("gender_access"));
                if (uuid != null && vUuid != null && loc != null && gen != null) {
                    existingCloudByComposite.putIfAbsent(vUuid + "|" + loc + "|" + gen, uuid);
                }
            }
        } catch (Exception ignored) {
        }

        Map<String, List<Long>> localIdsByKey = new LinkedHashMap<>();
        Map<String, Restroom> restroomByKey = new LinkedHashMap<>();
        Map<String, String> venueUuidByKey = new LinkedHashMap<>();

        for (Restroom r : restrooms) {
            if (knownCloudByLocal.containsKey(r.id())) {
                result.put(r.id(), knownCloudByLocal.get(r.id()));
                continue;
            }
            String vUuid = venueUuidByLocalId.get(r.venueId());
            if (vUuid == null) continue;
            String composite = vUuid + "|" + buildLocationDetail(r) + "|" + mapGenderToSupabase(r.genderAccess());
            if (existingCloudByComposite.containsKey(composite)) {
                result.put(r.id(), existingCloudByComposite.get(composite));
                continue;
            }
            localIdsByKey.computeIfAbsent(composite, k -> new ArrayList<>()).add(r.id());
            restroomByKey.putIfAbsent(composite, r);
            venueUuidByKey.putIfAbsent(composite, vUuid);
        }

        // Insert ONLY genuinely new restrooms with ignore-duplicates (never merge-duplicates over verified rows)
        List<String> keys = new ArrayList<>(restroomByKey.keySet());
        URI endpoint = URI.create(baseUrl + "/rest/v1/restrooms?on_conflict=venue_id,location_detail,gender_access");
        for (int start = 0; start < keys.size(); start += BATCH_SIZE) {
            List<String> slice = keys.subList(start, Math.min(keys.size(), start + BATCH_SIZE));
            List<Map<String, Object>> chunkFull = new ArrayList<>(slice.size());
            for (String k : slice) {
                chunkFull.add(buildRestroomPayloadForClientInsert(restroomByKey.get(k), venueUuidByKey.get(k), true));
            }
            HttpResponse<String> resp = sendPostInsertIgnoreReturn(endpoint, key, toJson(chunkFull));
            if (!is2xx(resp)) {
                List<Map<String, Object>> chunkCore = new ArrayList<>(slice.size());
                for (String k : slice) {
                    chunkCore.add(buildRestroomPayloadForClientInsert(restroomByKey.get(k), venueUuidByKey.get(k), false));
                }
                resp = sendPostInsertIgnoreReturn(endpoint, key, toJson(chunkCore));
            }
            if (!is2xx(resp)) {
                continue;
            }
            Object parsed = new MiniJsonParser(resp.body()).parse();
            if (parsed instanceof List<?> list) {
                for (Object item : list) {
                    if (!(item instanceof Map<?, ?> raw)) continue;
                    Map<String, Object> row = (Map<String, Object>) raw;
                    String uuid = str(row.get("id"));
                    String vUuid = str(row.get("venue_id"));
                    String loc = str(row.get("location_detail"));
                    String gen = str(row.get("gender_access"));
                    if (uuid != null && vUuid != null && loc != null && gen != null) {
                        String composite = vUuid + "|" + loc + "|" + gen;
                        if (localIdsByKey.containsKey(composite)) {
                            for (Long lid : localIdsByKey.get(composite)) {
                                result.put(lid, uuid);
                            }
                        }
                    }
                }
            }
        }
        return result;
    }

    private int batchUpsertRows(String endpointUrl, String key, List<Map<String, Object>> rows, boolean ignoreDuplicates) {
        if (rows == null || rows.isEmpty()) return 0;
        int pushed = 0;
        URI endpoint = URI.create(endpointUrl);
        for (int start = 0; start < rows.size(); start += BATCH_SIZE) {
            List<Map<String, Object>> chunk = rows.subList(start, Math.min(rows.size(), start + BATCH_SIZE));
            try {
                HttpResponse<String> resp = ignoreDuplicates
                        ? sendPostInsertIgnore(endpoint, key, toJson(chunk))
                        : sendPostInsertReturn(endpoint, key, toJson(chunk));
                if (is2xx(resp)) {
                    pushed += chunk.size();
                }
            } catch (Exception ignored) {
            }
        }
        return pushed;
    }

    private Map<String, Object> buildReviewPayload(String restroomUuid, Review rev) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("review_key", sha256(restroomUuid + "|" + rev.reviewerName() + "|" + rev.visitedDate() + "|" + rev.fieldNotes()));
        body.put("restroom_id", restroomUuid);
        body.put("reviewer_name", rev.reviewerName());
        body.put("water_pressure_rating", rev.waterPressureRating());
        body.put("cleanliness_rating", rev.cleanlinessRating());
        body.put("poopability_rating", rev.poopabilityRating());
        body.put("crowd_level", rev.crowdLevel().name());
        body.put("field_notes", rev.fieldNotes());
        body.put("visited_date", rev.visitedDate());
        if (authUserId != null && !authUserId.isBlank()) {
            body.put("auth_user_id", authUserId);
        }
        return body;
    }

    private Map<String, Object> buildStatusReportPayload(String restroomUuid, StatusReport sr) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("report_key", sha256(restroomUuid + "|" + sr.reporterName() + "|" + sr.issueType().name() + "|" + (sr.details() != null ? sr.details() : "")));
        body.put("restroom_id", restroomUuid);
        body.put("reporter_name", sr.reporterName());
        body.put("issue_type", sr.issueType().name());
        body.put("details", sr.details());
        body.put("status", sr.status().name());
        if (authUserId != null && !authUserId.isBlank()) {
            body.put("auth_user_id", authUserId);
        }
        return body;
    }

    private Map<String, Object> buildAuditLogPayload(AuditLog log) {
        String actor = log.actorName() != null ? log.actorName() : "SYSTEM";
        String created = log.createdAt() != null ? DateTimeUtil.toIso(log.createdAt()) : "";
        String logKey = sha256(actor + "|" + log.action() + "|" + log.targetTable() + "|" + log.targetId() + "|"
                + (log.summary() != null ? log.summary() : "") + "|" + created);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("log_key", logKey);
        body.put("actor_name", actor);
        body.put("action", log.action());
        body.put("target_table", log.targetTable());
        body.put("target_ref", String.valueOf(log.targetId()));
        body.put("summary", log.summary());
        if (authUserId != null && !authUserId.isBlank()) {
            body.put("auth_user_id", authUserId);
        }
        return body;
    }

    private String ensureVenueUuid(String baseUrl, String key, long localVenueId)
            throws SQLException, IOException, InterruptedException {
        String cached = venueDao.findCloudId(localVenueId);
        if (cached != null && !cached.isBlank()) {
            return cached;
        }
        Venue v = venueDao.findById(localVenueId).orElse(null);
        if (v == null) return null;
        String uuid = upsertVenue(baseUrl, key, v);
        if (uuid != null) {
            venueDao.updateCloudId(localVenueId, uuid);
        }
        return uuid;
    }

    private String ensureRestroomUuid(String baseUrl, String key, long localRestroomId)
            throws SQLException, IOException, InterruptedException {
        String cached = restroomDao.findCloudId(localRestroomId);
        if (cached != null && !cached.isBlank()) {
            return cached;
        }
        Restroom r = restroomDao.findById(localRestroomId).orElse(null);
        if (r == null) return null;
        String vUuid = ensureVenueUuid(baseUrl, key, r.venueId());
        if (vUuid == null) return null;
        String uuid = upsertRestroom(baseUrl, key, r, vUuid);
        if (uuid != null) {
            restroomDao.updateCloudId(localRestroomId, uuid);
        }
        return uuid;
    }

    public Map<String, Object> buildVenuePayload(Venue v) {
        String normalizedCity = normalizeCityForCloud(v.cityMunicipality());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("canonical_key", buildCanonicalKey(v.name(), normalizedCity));
        body.put("name", v.name());
        body.put("category", mapCategoryToSupabase(v.category()));
        body.put("city", normalizedCity);
        body.put("province_or_region", v.provinceRegion());
        body.put("address", v.addressNotes() != null && !v.addressNotes().isBlank() ? v.addressNotes() : null);
        body.put("latitude", v.latitude());
        body.put("longitude", v.longitude());
        if (authUserId != null && !authUserId.isBlank()) {
            body.put("auth_user_id", authUserId);
        }
        return body;
    }

    public Map<String, Object> buildRestroomPayload(Restroom r, String venueUuid, boolean includeDesktopColumns) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("venue_id", venueUuid);
        body.put("location_detail", buildLocationDetail(r));
        body.put("gender_access", mapGenderToSupabase(r.genderAccess()));
        body.put("bidet_status", mapBidetToSupabase(r.bidetStatus()));
        body.put("water_pressure", mapPressureToSupabase(r.bidetStatus(), r.avgWaterPressure()));
        body.put("has_tissue", r.hasTissue());
        body.put("has_soap", r.hasSoap());
        double safeFee = Math.min(9999.99, Math.max(0.0, Math.round(r.accessFeePhp() * 100.0) / 100.0));
        body.put("is_paid", safeFee > 0.0);
        body.put("fee_php", safeFee);
        String lastVerIso = r.lastVerifiedAt() != null ? DateTimeUtil.toIso(r.lastVerifiedAt()) + "Z" : null;
        body.put("last_reported_at", lastVerIso);
        if (includeDesktopColumns) {
            body.put("building_wing", r.buildingWing() != null && !r.buildingWing().isBlank() ? r.buildingWing() : null);
            body.put("floor_level", r.floorLevel());
            body.put("landmark_hint", r.landmarkHint());
            body.put("bidet_type", r.bidetType() != null
                    ? r.bidetType().name()
                    : (r.bidetStatus() == BidetStatus.NONE ? BidetType.NONE.name() : null));
            body.put("has_working_lock", r.hasWorkingLock());
            body.put("has_aircon", r.hasAircon());
            body.put("is_pwd_accessible", r.pwdAccessible());
            body.put("verification_status", r.verificationStatus().name());
            body.put("last_verified_at", lastVerIso);
        }
        if (authUserId != null && !authUserId.isBlank()) {
            body.put("auth_user_id", authUserId);
        }
        return body;
    }

    /** Client inserts must comply with strict RLS (cannot self-mark a new row as VERIFIED). */
    private Map<String, Object> buildRestroomPayloadForClientInsert(Restroom r, String venueUuid, boolean includeDesktopColumns) {
        Map<String, Object> body = buildRestroomPayload(r, venueUuid, includeDesktopColumns);
        if (includeDesktopColumns) {
            String curStatus = str(body.get("verification_status"));
            if (!"PENDING".equals(curStatus) && !"NEEDS_RECHECK".equals(curStatus)) {
                body.put("verification_status", "PENDING");
            }
        }
        return body;
    }

    @SuppressWarnings("unchecked")
    private String lookupVenueUuidByCanonicalKey(String baseUrl, String key, String canonicalKey)
            throws IOException, InterruptedException {
        if (canonicalKey == null || canonicalKey.isBlank()) return null;
        URI uri = URI.create(baseUrl + "/rest/v1/venues?select=id&canonical_key=eq."
                + URLEncoder.encode(canonicalKey, StandardCharsets.UTF_8) + "&limit=1");
        HttpResponse<String> resp = sendGet(uri, key);
        if (!is2xx(resp)) return null;
        Object parsed = new MiniJsonParser(resp.body()).parse();
        if (parsed instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> row) {
            return str(((Map<String, Object>) row).get("id"));
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private String lookupRestroomUuidByCompositeKey(String baseUrl, String key, String venueUuid,
                                                    String locationDetail, String genderAccess)
            throws IOException, InterruptedException {
        URI uri = URI.create(baseUrl + "/rest/v1/restrooms?select=id&venue_id=eq."
                + URLEncoder.encode(venueUuid, StandardCharsets.UTF_8)
                + "&location_detail=eq." + URLEncoder.encode(locationDetail, StandardCharsets.UTF_8)
                + "&gender_access=eq." + URLEncoder.encode(genderAccess, StandardCharsets.UTF_8)
                + "&limit=1");
        HttpResponse<String> resp = sendGet(uri, key);
        if (!is2xx(resp)) return null;
        Object parsed = new MiniJsonParser(resp.body()).parse();
        if (parsed instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> row) {
            return str(((Map<String, Object>) row).get("id"));
        }
        return null;
    }

    /**
     * Resolves an existing venue by canonical_key without overwriting it, or strictly INSERTs a new venue.
     * Never uses merge-duplicates over verified venues.
     */
    @SuppressWarnings("unchecked")
    public String upsertVenue(String baseUrl, String key, Venue v) throws IOException, InterruptedException {
        Map<String, Object> payload = buildVenuePayload(v);
        String canonicalKey = str(payload.get("canonical_key"));

        String existingUuid = lookupVenueUuidByCanonicalKey(baseUrl, key, canonicalKey);
        if (existingUuid != null) {
            if (v.id() > 0) {
                try { venueDao.updateCloudId(v.id(), existingUuid); } catch (SQLException ignored) {}
            }
            return existingUuid;
        }

        HttpResponse<String> resp = sendPostInsertReturn(
                URI.create(baseUrl + "/rest/v1/venues"),
                key,
                toJson(List.of(payload))
        );
        if (resp.statusCode() == 409) {
            String raceUuid = lookupVenueUuidByCanonicalKey(baseUrl, key, canonicalKey);
            if (raceUuid != null && v.id() > 0) {
                try { venueDao.updateCloudId(v.id(), raceUuid); } catch (SQLException ignored) {}
            }
            return raceUuid;
        }
        if (!is2xx(resp)) {
            throw new IOException("Supabase venue insert failed (HTTP " + resp.statusCode() + "): " + resp.body());
        }
        Object parsed = new MiniJsonParser(resp.body()).parse();
        if (parsed instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> row) {
            String uuid = str(((Map<String, Object>) row).get("id"));
            if (uuid != null && v.id() > 0) {
                try { venueDao.updateCloudId(v.id(), uuid); } catch (SQLException ignored) {}
            }
            return uuid;
        }
        return null;
    }

    /**
     * Resolves an existing restroom without overwriting verified data, or strictly INSERTs a new PENDING restroom.
     * Never uses merge-duplicates over verified restrooms.
     */
    @SuppressWarnings("unchecked")
    public String upsertRestroom(String baseUrl, String key, Restroom r, String venueUuid)
            throws IOException, InterruptedException {
        String locDetail = buildLocationDetail(r);
        String gender = mapGenderToSupabase(r.genderAccess());

        String existingUuid = lookupRestroomUuidByCompositeKey(baseUrl, key, venueUuid, locDetail, gender);
        if (existingUuid != null) {
            if (r.id() > 0) {
                try { restroomDao.updateCloudId(r.id(), existingUuid); } catch (SQLException ignored) {}
            }
            return existingUuid;
        }

        URI endpoint = URI.create(baseUrl + "/rest/v1/restrooms");
        HttpResponse<String> resp = sendPostInsertReturn(endpoint, key,
                toJson(List.of(buildRestroomPayloadForClientInsert(r, venueUuid, true))));
        if (resp.statusCode() == 409) {
            String raceUuid = lookupRestroomUuidByCompositeKey(baseUrl, key, venueUuid, locDetail, gender);
            if (raceUuid != null && r.id() > 0) {
                try { restroomDao.updateCloudId(r.id(), raceUuid); } catch (SQLException ignored) {}
            }
            return raceUuid;
        }
        // Fallback to core 001 columns if 002_desktop_full_sync.sql hasn't been applied yet
        if (resp.statusCode() == 400) {
            resp = sendPostInsertReturn(endpoint, key,
                    toJson(List.of(buildRestroomPayloadForClientInsert(r, venueUuid, false))));
        }
        if (!is2xx(resp)) {
            throw new IOException("Supabase restroom insert failed (HTTP " + resp.statusCode() + "): " + resp.body());
        }
        Object parsed = new MiniJsonParser(resp.body()).parse();
        if (parsed instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> row) {
            String uuid = str(((Map<String, Object>) row).get("id"));
            if (uuid != null && r.id() > 0) {
                try { restroomDao.updateCloudId(r.id(), uuid); } catch (SQLException ignored) {}
            }
            return uuid;
        }
        return null;
    }

    private boolean tryUpsertReview(String baseUrl, String key, String restroomUuid, Review rev) {
        try {
            Map<String, Object> body = buildReviewPayload(restroomUuid, rev);
            HttpResponse<String> resp = sendPostInsertIgnore(
                    URI.create(baseUrl + "/rest/v1/reviews?on_conflict=review_key"),
                    key,
                    toJson(List.of(body))
            );
            return is2xx(resp);
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean tryUpsertStatusReport(String baseUrl, String key, String restroomUuid, StatusReport sr) {
        try {
            Map<String, Object> body = buildStatusReportPayload(restroomUuid, sr);
            HttpResponse<String> resp = sendPostInsertIgnore(
                    URI.create(baseUrl + "/rest/v1/status_reports?on_conflict=report_key"),
                    key,
                    toJson(List.of(body))
            );
            return is2xx(resp);
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean tryUpsertFavorite(String baseUrl, String key, String username, String restroomUuid) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("username", username);
            body.put("restroom_id", restroomUuid);
            if (authUserId != null && !authUserId.isBlank()) {
                body.put("auth_user_id", authUserId);
            }
            HttpResponse<String> resp = sendPostInsertIgnore(
                    URI.create(baseUrl + "/rest/v1/user_favorites?on_conflict=username,restroom_id"),
                    key,
                    toJson(List.of(body))
            );
            return is2xx(resp);
        } catch (Exception ignored) {
            return false;
        }
    }

    private void tryDeleteFavorite(String baseUrl, String key, String username, String restroomUuid) {
        try {
            String r = URLEncoder.encode(restroomUuid, StandardCharsets.UTF_8);
            String filter = (authUserId != null && !authUserId.isBlank())
                    ? "auth_user_id=eq." + URLEncoder.encode(authUserId, StandardCharsets.UTF_8) + "&restroom_id=eq." + r
                    : "username=eq." + URLEncoder.encode(username, StandardCharsets.UTF_8) + "&restroom_id=eq." + r;
            HttpRequest.Builder req = baseRequest(
                    URI.create(baseUrl + "/rest/v1/user_favorites?" + filter),
                    key
            ).DELETE();
            httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    private boolean tryUpsertAuditLog(String baseUrl, String key, AuditLog log) {
        try {
            HttpResponse<String> resp = sendPostInsertIgnore(
                    URI.create(baseUrl + "/rest/v1/audit_logs?on_conflict=log_key"),
                    key,
                    toJson(List.of(buildAuditLogPayload(log)))
            );
            return is2xx(resp);
        } catch (Exception ignored) {
            return false;
        }
    }

    // ==================== HTTP & Mapping Helpers ====================

    private HttpRequest.Builder baseRequest(URI uri, String key) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(20))
                .header("apikey", key)
                .header("Accept", "application/json")
                .header("User-Agent", "maybidetba-desktop-client/1.1");
        String userJwt = this.authAccessToken;
        if (this.tokenRefresher != null && userJwt != null && !userJwt.isBlank()) {
            try {
                String refreshed = this.tokenRefresher.get();
                if (refreshed != null && !refreshed.isBlank()) {
                    userJwt = refreshed;
                }
            } catch (Exception ignored) {
            }
        }
        if (userJwt != null && !userJwt.isBlank()) {
            builder.header("Authorization", "Bearer " + userJwt);
        } else if (!key.startsWith("sb_publishable_") && !key.startsWith("sb_secret_")
                && key.chars().filter(c -> c == '.').count() == 2) {
            builder.header("Authorization", "Bearer " + key);
        }
        return builder;
    }

    private HttpResponse<String> sendGet(URI uri, String key) throws IOException, InterruptedException {
        return httpClient.send(baseRequest(uri, key).GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> sendGetRange(URI uri, String key, int start, int end)
            throws IOException, InterruptedException {
        HttpRequest req = baseRequest(uri, key)
                .header("Range-Unit", "items")
                .header("Range", start + "-" + end)
                .GET()
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> sendPostInsertReturn(URI uri, String key, String jsonBody)
            throws IOException, InterruptedException {
        HttpRequest req = baseRequest(uri, key)
                .header("Content-Type", "application/json")
                .header("Prefer", "return=representation")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> sendPostInsertIgnoreReturn(URI uri, String key, String jsonBody)
            throws IOException, InterruptedException {
        HttpRequest req = baseRequest(uri, key)
                .header("Content-Type", "application/json")
                .header("Prefer", "resolution=ignore-duplicates,return=representation")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> sendPostInsertIgnore(URI uri, String key, String jsonBody)
            throws IOException, InterruptedException {
        HttpRequest req = baseRequest(uri, key)
                .header("Content-Type", "application/json")
                .header("Prefer", "resolution=ignore-duplicates,return=minimal")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private boolean is2xx(HttpResponse<?> resp) {
        return resp.statusCode() >= 200 && resp.statusCode() < 300;
    }

    private String activeBaseUrl() {
        return appPreferences.getSupabaseUrl().trim().replaceAll("/+$", "");
    }

    private String activeKey() {
        return appPreferences.getSupabasePublishableKey().trim();
    }

    private void notifyListener(String message) {
        Consumer<String> listener = this.syncStatusListener;
        if (listener != null) {
            listener.accept(message);
        }
    }

    private static String normalizeCityForCloud(String city) {
        if (city == null) return null;
        String trimmed = city.trim();
        if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("unspecified")) {
            return null;
        }
        return trimmed;
    }

    public static String buildCanonicalKey(String venueName, String city) {
        String effectiveCity = normalizeCityForCloud(city);
        String raw = (venueName != null ? venueName : "") + (effectiveCity != null ? " " + effectiveCity : "");
        String ascii = Normalizer.normalize(raw, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        return ascii.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    public static String buildLocationDetail(Restroom r) {
        StringBuilder sb = new StringBuilder();
        if (r.buildingWing() != null && !r.buildingWing().isBlank()) {
            sb.append(r.buildingWing().trim()).append(" ");
        }
        if (r.floorLevel() != null && !r.floorLevel().isBlank()) {
            sb.append(r.floorLevel().trim());
        }
        if (r.landmarkHint() != null && !r.landmarkHint().isBlank()) {
            if (!sb.isEmpty()) sb.append(" - ");
            sb.append(r.landmarkHint().trim());
        }
        return sb.isEmpty() ? "General CR" : sb.toString();
    }

    private Venue findMatchingVenue(List<Venue> existing, String name, String city) {
        String normName = NormalizationUtil.normalize(name);
        String normCity = NormalizationUtil.normalize(city);
        for (Venue v : existing) {
            if (NormalizationUtil.normalize(v.name()).equals(normName)
                    && NormalizationUtil.normalize(v.cityMunicipality()).equals(normCity)) {
                return v;
            }
        }
        return null;
    }

    private Restroom findLocalRestroom(List<Restroom> local, String venueName, String locDetail) {
        if (venueName == null || locDetail == null) return null;
        String nv = NormalizationUtil.normalize(venueName);
        String nl = NormalizationUtil.normalize(locDetail);
        for (Restroom r : local) {
            if (NormalizationUtil.normalize(r.venueName()).equals(nv)
                    && (NormalizationUtil.normalize(buildLocationDetail(r)).equals(nl)
                    || NormalizationUtil.normalize(r.landmarkHint()).equals(nl)
                    || NormalizationUtil.normalize(r.floorLevel() + " " + r.landmarkHint()).equals(nl))) {
                return r;
            }
        }
        return null;
    }

    private String mapCategoryToSupabase(String cat) {
        if (cat == null) return "OTHER";
        return switch (cat.toUpperCase()) {
            case "MALL" -> "MALL";
            case "EXPRESSWAY", "GAS_STATION" -> "GAS_STATION";
            case "CAFE" -> "CAFE";
            case "RESTAURANT" -> "RESTAURANT";
            case "HOTEL" -> "HOTEL";
            case "HOSPITAL" -> "HOSPITAL";
            case "TERMINAL" -> "TERMINAL";
            case "OFFICE" -> "OFFICE";
            default -> "OTHER";
        };
    }

    private String mapGenderToSupabase(GenderAccess g) {
        if (g == null) return "UNKNOWN";
        return switch (g) {
            case MALE -> "MALE";
            case FEMALE -> "FEMALE";
            case ALL_GENDER -> "ALL_GENDER";
            case PWD_ONLY -> "PWD";
            case BOTH_SEPARATE -> "UNKNOWN";
        };
    }

    private String mapBidetToSupabase(BidetStatus b) {
        if (b == null) return "UNKNOWN";
        return switch (b) {
            case WORKING, WEAK_PRESSURE -> "YES";
            case PAY_LOUNGE_ONLY -> "PARTIAL";
            case BROKEN -> "BROKEN";
            case NONE -> "NO";
        };
    }

    private String mapPressureToSupabase(BidetStatus b, double avgPressure) {
        if (b == BidetStatus.WEAK_PRESSURE) return "WEAK";
        if (avgPressure >= 4.0) return "STRONG";
        if (avgPressure >= 2.5) return "MODERATE";
        if (avgPressure > 0.0) return "WEAK";
        return "UNKNOWN";
    }

    private BidetStatus mapBidetStatusFromSupabase(String supaBidet, String supaPressure) {
        if (supaBidet == null) return BidetStatus.NONE;
        return switch (supaBidet.toUpperCase()) {
            case "YES", "PARTIAL" -> "WEAK".equalsIgnoreCase(supaPressure)
                    ? BidetStatus.WEAK_PRESSURE : BidetStatus.WORKING;
            case "BROKEN" -> BidetStatus.BROKEN;
            case "NO", "TABO_ONLY" -> BidetStatus.NONE;
            default -> BidetStatus.WORKING;
        };
    }

    private BidetType mapBidetTypeFromSupabase(String rawType, BidetStatus status) {
        if (rawType != null && !rawType.isBlank()) {
            try { return BidetType.valueOf(rawType.toUpperCase()); } catch (IllegalArgumentException ignored) {}
        }
        return status == BidetStatus.NONE ? BidetType.NONE : null;
    }

    private VerificationStatus mapVerificationFromSupabase(String raw) {
        if (raw != null && !raw.isBlank()) {
            try { return VerificationStatus.valueOf(raw.toUpperCase()); } catch (IllegalArgumentException ignored) {}
        }
        return VerificationStatus.VERIFIED;
    }

    private GenderAccess mapGenderFromSupabase(String supaGender) {
        if (supaGender == null) return GenderAccess.BOTH_SEPARATE;
        return switch (supaGender.toUpperCase()) {
            case "MALE" -> GenderAccess.MALE;
            case "FEMALE" -> GenderAccess.FEMALE;
            case "ALL_GENDER" -> GenderAccess.ALL_GENDER;
            case "PWD" -> GenderAccess.PWD_ONLY;
            default -> GenderAccess.BOTH_SEPARATE;
        };
    }

    private LocalDateTime parseIsoLocalDateTime(String iso) {
        if (iso == null || iso.isBlank()) return null;
        String trimmed = iso.trim().replace("Z", "").replaceAll("[+-]\\d{2}:\\d{2}$", "");
        return DateTimeUtil.fromIso(trimmed);
    }

    private String extractFloorPrefix(String locationDetail) {
        String[] tokens = locationDetail.trim().split("\\s+");
        if (tokens.length > 0 && tokens[0].matches("(?i)(GF|UGF|LGF|B\\d+|\\d+F)")) {
            return tokens[0].toUpperCase();
        }
        return "Main";
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }

    private boolean bool(Object o, boolean fallback) {
        return o instanceof Boolean b ? b : fallback;
    }

    private double num(Object o, double fallback) {
        if (o instanceof Number n) return n.doubleValue();
        if (o instanceof String s && !s.isBlank()) {
            try { return Double.parseDouble(s.trim()); } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    private Double nullableDouble(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.doubleValue();
        if (o instanceof String s && !s.isBlank()) {
            try { return Double.parseDouble(s.trim()); } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Zero-dependency JSON serializer for PostgREST payloads. */
    static String toJson(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean || value instanceof Number) return value.toString();
        if (value instanceof String s) return quoteJson(s);
        if (value instanceof List<?> list) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(toJson(list.get(i)));
            }
            return sb.append(']').toString();
        }
        if (value instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(quoteJson(String.valueOf(entry.getKey()))).append(':').append(toJson(entry.getValue()));
            }
            return sb.append('}').toString();
        }
        return quoteJson(String.valueOf(value));
    }

    private static String quoteJson(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('"').toString();
    }

    /** Zero-dependency recursive-descent JSON parser for PostgREST responses. */
    static final class MiniJsonParser {
        private final String s;
        private int i;

        MiniJsonParser(String s) {
            this.s = s == null ? "" : s;
            this.i = 0;
        }

        Object parse() {
            skipWs();
            if (i >= s.length()) return null;
            return parseValue();
        }

        private Object parseValue() {
            skipWs();
            char c = s.charAt(i);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> expect("true", Boolean.TRUE);
                case 'f' -> expect("false", Boolean.FALSE);
                case 'n' -> expect("null", null);
                default -> parseNumber();
            };
        }

        private Map<String, Object> parseObject() {
            Map<String, Object> map = new LinkedHashMap<>();
            i++;
            skipWs();
            if (peek() == '}') {
                i++;
                return map;
            }
            while (i < s.length()) {
                skipWs();
                String key = parseString();
                skipWs();
                if (peek() != ':') throw new IllegalArgumentException("Expected ':' at index " + i);
                i++;
                map.put(key, parseValue());
                skipWs();
                char next = peek();
                if (next == ',') {
                    i++;
                } else if (next == '}') {
                    i++;
                    break;
                } else {
                    throw new IllegalArgumentException("Expected ',' or '}' at index " + i);
                }
            }
            return map;
        }

        private List<Object> parseArray() {
            List<Object> list = new ArrayList<>();
            i++;
            skipWs();
            if (peek() == ']') {
                i++;
                return list;
            }
            while (i < s.length()) {
                list.add(parseValue());
                skipWs();
                char next = peek();
                if (next == ',') {
                    i++;
                } else if (next == ']') {
                    i++;
                    break;
                } else {
                    throw new IllegalArgumentException("Expected ',' or ']' at index " + i);
                }
            }
            return list;
        }

        private String parseString() {
            if (peek() != '"') throw new IllegalArgumentException("Expected '\"' at index " + i);
            i++;
            StringBuilder sb = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c == '\\' && i < s.length()) {
                    char esc = s.charAt(i++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            String hex = s.substring(i, Math.min(i + 4, s.length()));
                            sb.append((char) Integer.parseInt(hex, 16));
                            i += 4;
                        }
                        default -> sb.append(esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private Object parseNumber() {
            int start = i;
            while (i < s.length() && "0123456789+-.eE".indexOf(s.charAt(i)) >= 0) {
                i++;
            }
            String token = s.substring(start, i);
            return token.contains(".") || token.contains("e") || token.contains("E")
                    ? Double.parseDouble(token)
                    : Long.parseLong(token);
        }

        private Object expect(String lit, Object val) {
            if (!s.startsWith(lit, i)) throw new IllegalArgumentException("Expected " + lit + " at index " + i);
            i += lit.length();
            return val;
        }

        private void skipWs() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private char peek() {
            return i < s.length() ? s.charAt(i) : '\0';
        }
    }
}

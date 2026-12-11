package ph.maybidetba.service;

import ph.maybidetba.config.AppPreferences;
import ph.maybidetba.dao.AuditLogDao;
import ph.maybidetba.dao.FavoriteDao;
import ph.maybidetba.dao.RestroomDao;
import ph.maybidetba.dao.ReviewDao;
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

/**
 * Full two-way Supabase cloud sync & background auto-save service for May Bidet Ba? Desktop.
 *
 * SECRET HYGIENE:
 *  - Strictly accepts ONLY SUPABASE_PUBLISHABLE_KEY (sb_publishable_... or anon JWT) for desktop calls.
 *  - Rejects sb_secret_... keys in desktop code.
 *  - Sends `apikey` header properly for opaque Supabase publishable keys (no invalid Bearer JWT header).
 */
public class SupabaseSyncService {

    public record SyncResult(int fetchedRows, int venuesCreated, int restroomsImported, int skippedDuplicates) {
    }

    public record FullSyncResult(
            int pulledVenues,
            int pulledRestrooms,
            int pulledReviews,
            int pushedVenues,
            int pushedRestrooms,
            int pushedReviews,
            int pushedReports,
            int pushedFavorites
    ) {
        public String toSummary() {
            return String.format(
                    "Pulled %d venues / %d restrooms / %d reviews · Pushed %d venues / %d restrooms / %d reviews / %d flags / %d favorites",
                    pulledVenues, pulledRestrooms, pulledReviews,
                    pushedVenues, pushedRestrooms, pushedReviews, pushedReports, pushedFavorites
            );
        }
    }

    private final VenueDao venueDao;
    private final RestroomDao restroomDao;
    private final ReviewDao reviewDao;
    private final StatusReportDao statusReportDao;
    private final FavoriteDao favoriteDao;
    private final UserDao userDao;
    private final AuditLogDao auditLogDao;
    private final AppPreferences appPreferences;

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final ExecutorService autoSaveExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "supabase-autosave");
        t.setDaemon(true);
        return t;
    });

    private volatile Consumer<String> syncStatusListener;

    public SupabaseSyncService(VenueDao venueDao, RestroomDao restroomDao, ReviewDao reviewDao,
                               StatusReportDao statusReportDao, FavoriteDao favoriteDao,
                               UserDao userDao, AuditLogDao auditLogDao, AppPreferences appPreferences) {
        this.venueDao = venueDao;
        this.restroomDao = restroomDao;
        this.reviewDao = reviewDao;
        this.statusReportDao = statusReportDao;
        this.favoriteDao = favoriteDao;
        this.userDao = userDao;
        this.auditLogDao = auditLogDao;
        this.appPreferences = appPreferences;
    }

    public void setSyncStatusListener(Consumer<String> listener) {
        this.syncStatusListener = listener;
    }

    public boolean isConfigured() {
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

    /** Full two-way sync: pulls cloud records into SQLite, then pushes all local progress up to Supabase. */
    public FullSyncResult fullSync(String supabaseUrl, String publishableKey, User actor)
            throws IOException, InterruptedException, SQLException {
        validateReadOnlyCredentials(supabaseUrl, publishableKey);
        String baseUrl = supabaseUrl.trim().replaceAll("/+$", "");
        String key = publishableKey.trim();

        // 1. Pull venues + restrooms from Supabase into local SQLite
        SyncResult pullRes = syncFromSupabase(baseUrl, key, actor);

        // 2. Pull reviews if public.reviews exists
        int pulledReviews = pullReviewsIfAvailable(baseUrl, key);

        // 3. Push all local venues -> get canonical_key -> UUID map
        List<Venue> allVenues = venueDao.findAll();
        Map<Long, String> venueUuidByLocalId = new HashMap<>();
        int pushedVenues = 0;
        for (Venue v : allVenues) {
            String uuid = upsertVenue(baseUrl, key, v);
            if (uuid != null) {
                venueUuidByLocalId.put(v.id(), uuid);
                pushedVenues++;
            }
        }

        // 4. Push all local restrooms -> get local restroomId -> UUID map
        List<Restroom> allRestrooms = restroomDao.findAllWithVenue();
        Map<Long, String> restroomUuidByLocalId = new HashMap<>();
        int pushedRestrooms = 0;
        for (Restroom r : allRestrooms) {
            String vUuid = venueUuidByLocalId.get(r.venueId());
            if (vUuid == null) {
                continue;
            }
            String rUuid = upsertRestroom(baseUrl, key, r, vUuid);
            if (rUuid != null) {
                restroomUuidByLocalId.put(r.id(), rUuid);
                pushedRestrooms++;
            }
        }

        // 5. Push reviews, status reports, and favorites (gracefully skips if 002_desktop_full_sync.sql hasn't been run yet)
        int pushedReviews = 0;
        int pushedReports = 0;
        for (Restroom r : allRestrooms) {
            String rUuid = restroomUuidByLocalId.get(r.id());
            if (rUuid == null) continue;
            for (Review rev : reviewDao.findByRestroomId(r.id())) {
                if (tryUpsertReview(baseUrl, key, rUuid, rev)) pushedReviews++;
            }
            for (StatusReport sr : statusReportDao.findByRestroomId(r.id())) {
                if (tryUpsertStatusReport(baseUrl, key, rUuid, sr)) pushedReports++;
            }
        }

        int pushedFavorites = 0;
        for (User u : userDao.findAll()) {
            Set<Long> favIds = favoriteDao.findFavoriteRestroomIds(u.id());
            for (Long rid : favIds) {
                String rUuid = restroomUuidByLocalId.get(rid);
                if (rUuid != null && tryUpsertFavorite(baseUrl, key, u.username(), rUuid)) {
                    pushedFavorites++;
                }
            }
        }

        auditLogDao.insert(new AuditLog(
                0,
                actor != null ? actor.id() : null,
                actor != null ? actor.displayName() : "SYSTEM",
                "FULL_SYNC_SUPABASE",
                "restrooms",
                0L,
                String.format("Full sync: pulled=%d restrooms, pushed=%d venues / %d restrooms / %d reviews / %d flags",
                        pullRes.restroomsImported(), pushedVenues, pushedRestrooms, pushedReviews, pushedReports),
                LocalDateTime.now()
        ));

        return new FullSyncResult(
                pullRes.venuesCreated(),
                pullRes.restroomsImported(),
                pulledReviews,
                pushedVenues,
                pushedRestrooms,
                pushedReviews,
                pushedReports,
                pushedFavorites
        );
    }

    // ==================== Non-Blocking Auto-Save Hooks ====================

    public void autoSaveVenueAsync(Venue venue) {
        if (!isConfigured() || venue == null) return;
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

    public void autoSaveReviewAsync(long restroomId, Review review) {
        if (!isConfigured() || review == null) return;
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
        if (!isConfigured() || report == null) return;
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
        if (!isConfigured() || username == null || username.isBlank()) return;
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

    // ==================== Pull Operations ====================

    public SyncResult syncFromSupabase(String supabaseUrl, String publishableKey, User actor)
            throws IOException, InterruptedException, SQLException {
        validateReadOnlyCredentials(supabaseUrl, publishableKey);

        String baseUrl = supabaseUrl.trim().replaceAll("/+$", "");
        String selectExpr = "id,location_detail,gender_access,bidet_status,water_pressure," +
                "has_tissue,has_soap,has_hand_dryer,is_paid,fee_php,last_reported_at," +
                "venues!inner(canonical_key,name,category,branch,city,province_or_region,address)";
        String encodedSelect = URLEncoder.encode(selectExpr, StandardCharsets.UTF_8);
        URI uri = URI.create(baseUrl + "/rest/v1/restrooms?select=" + encodedSelect + "&limit=500");

        HttpResponse<String> response = sendGet(uri, publishableKey.trim());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Supabase sync failed (HTTP " + response.statusCode() + "): "
                    + response.body().substring(0, Math.min(240, response.body().length())));
        }

        return importJsonPayload(response.body(), actor);
    }

    @SuppressWarnings("unchecked")
    private int pullReviewsIfAvailable(String baseUrl, String key) {
        try {
            String sel = URLEncoder.encode(
                    "reviewer_name,water_pressure_rating,cleanliness_rating,poopability_rating," +
                            "crowd_level,field_notes,visited_date,restrooms!inner(location_detail,venues!inner(name,city))",
                    StandardCharsets.UTF_8);
            HttpResponse<String> resp = sendGet(URI.create(baseUrl + "/rest/v1/reviews?select=" + sel + "&limit=500"), key);
            if (!is2xx(resp)) return 0;

            Object parsed = new MiniJsonParser(resp.body()).parse();
            if (!(parsed instanceof List<?> rows)) return 0;

            List<Restroom> localRestrooms = restroomDao.findAllWithVenue();
            int imported = 0;
            for (Object item : rows) {
                if (!(item instanceof Map<?, ?> raw)) continue;
                Map<String, Object> m = (Map<String, Object>) raw;
                Map<String, Object> rMap = (Map<String, Object>) m.get("restrooms");
                if (rMap == null) continue;
                Map<String, Object> vMap = (Map<String, Object>) rMap.get("venues");
                if (vMap == null) continue;

                String vName = str(vMap.get("name"));
                String loc = str(rMap.get("location_detail"));
                Restroom match = findLocalRestroom(localRestrooms, vName, loc);
                if (match == null) continue;

                String notes = str(m.get("field_notes"));
                String visited = str(m.get("visited_date"));
                String reviewer = str(m.get("reviewer_name"));
                if (notes == null || notes.isBlank()) continue;

                List<Review> existing = reviewDao.findByRestroomId(match.id());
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
                        0, match.id(), null,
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

    /** Parses a Supabase PostgREST JSON array and idempotently merges venues + restrooms into local SQLite. */
    @SuppressWarnings("unchecked")
    public SyncResult importJsonPayload(String jsonBody, User actor) throws SQLException {
        Object parsed = new MiniJsonParser(jsonBody).parse();
        if (!(parsed instanceof List<?> rows)) {
            throw new IllegalArgumentException("Unexpected Supabase response format (expected JSON array).");
        }

        List<Venue> existingVenues = new ArrayList<>(venueDao.findAll());
        List<Restroom> existingRestrooms = new ArrayList<>(restroomDao.findAllWithVenue());

        int venuesCreated = 0;
        int restroomsImported = 0;
        int skippedDuplicates = 0;

        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> rawRow)) {
                continue;
            }
            Map<String, Object> row = (Map<String, Object>) rawRow;
            Object venueObj = row.get("venues");
            if (!(venueObj instanceof Map<?, ?> rawVenue)) {
                continue;
            }
            Map<String, Object> vMap = (Map<String, Object>) rawVenue;

            String vName = str(vMap.get("name"));
            if (vName == null || vName.isBlank()) {
                continue;
            }
            String branch = str(vMap.get("branch"));
            String city = str(vMap.get("city"));
            String province = str(vMap.get("province_or_region"));
            String category = str(vMap.get("category"));
            String address = str(vMap.get("address"));

            String effectiveCity = (city != null && !city.isBlank()) ? city : "Unspecified";
            String effectiveProvince = (province != null && !province.isBlank()) ? province : "Philippines";

            Venue matchedVenue = findMatchingVenue(existingVenues, vName, effectiveCity);
            if (matchedVenue == null) {
                matchedVenue = venueDao.insert(new Venue(
                        0, vName,
                        (category != null && !category.isBlank()) ? category : "OTHER",
                        effectiveCity, effectiveProvince,
                        address != null ? address : "", null, null
                ));
                existingVenues.add(matchedVenue);
                venuesCreated++;
            }

            String locationDetail = str(row.get("location_detail"));
            if (locationDetail == null || locationDetail.isBlank()) {
                locationDetail = "General CR";
            }

            long targetVenueId = matchedVenue.id();
            String normLoc = NormalizationUtil.normalize(locationDetail);
            boolean duplicate = existingRestrooms.stream().anyMatch(er ->
                    er.venueId() == targetVenueId
                            && (NormalizationUtil.normalize(er.landmarkHint()).equals(normLoc)
                            || NormalizationUtil.normalize(er.floorLevel() + " " + er.landmarkHint()).equals(normLoc)
                            || NormalizationUtil.normalize(buildLocationDetail(er)).equals(normLoc)));
            if (duplicate) {
                skippedDuplicates++;
                continue;
            }

            BidetStatus bidetStatus = mapBidetStatusFromSupabase(str(row.get("bidet_status")), str(row.get("water_pressure")));
            GenderAccess gender = mapGenderFromSupabase(str(row.get("gender_access")));
            double fee = num(row.get("fee_php"), 0.0);
            boolean hasTissue = bool(row.get("has_tissue"), false);
            boolean hasSoap = bool(row.get("has_soap"), false);
            boolean isPwd = gender == GenderAccess.PWD_ONLY;
            LocalDateTime now = LocalDateTime.now();

            Restroom inserted = restroomDao.insert(new Restroom(
                    0,
                    targetVenueId,
                    branch != null ? branch : "",
                    extractFloorPrefix(locationDetail),
                    locationDetail,
                    gender,
                    bidetStatus,
                    bidetStatus == BidetStatus.NONE ? BidetType.NONE : BidetType.STAINLESS_SPRAY,
                    Math.max(0.0, fee),
                    hasTissue,
                    hasSoap,
                    true,
                    false,
                    isPwd,
                    null,
                    VerificationStatus.VERIFIED,
                    now,
                    actor != null ? actor.id() : null,
                    now,
                    now,
                    null, null, null, null, null,
                    0.0, 0.0, 0.0, 0.0, 0, "Unrated", 0
            ));
            existingRestrooms.add(inserted);
            restroomsImported++;
        }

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

    // ==================== Push / Upsert Helpers ====================

    private String ensureVenueUuid(String baseUrl, String key, long localVenueId)
            throws SQLException, IOException, InterruptedException {
        for (Venue v : venueDao.findAll()) {
            if (v.id() == localVenueId) {
                return upsertVenue(baseUrl, key, v);
            }
        }
        return null;
    }

    private String ensureRestroomUuid(String baseUrl, String key, long localRestroomId)
            throws SQLException, IOException, InterruptedException {
        Restroom r = restroomDao.findById(localRestroomId).orElse(null);
        if (r == null) return null;
        String vUuid = ensureVenueUuid(baseUrl, key, r.venueId());
        if (vUuid == null) return null;
        return upsertRestroom(baseUrl, key, r, vUuid);
    }

    @SuppressWarnings("unchecked")
    public String upsertVenue(String baseUrl, String key, Venue v) throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("canonical_key", buildCanonicalKey(v.name(), v.cityMunicipality()));
        body.put("name", v.name());
        body.put("category", mapCategoryToSupabase(v.category()));
        body.put("city", v.cityMunicipality());
        body.put("province_or_region", v.provinceRegion());
        body.put("address", v.addressNotes() != null && !v.addressNotes().isBlank() ? v.addressNotes() : null);

        HttpResponse<String> resp = sendPostUpsert(
                URI.create(baseUrl + "/rest/v1/venues?on_conflict=canonical_key"),
                key,
                toJson(List.of(body))
        );
        if (!is2xx(resp)) {
            throw new IOException("Supabase venue upsert failed (HTTP " + resp.statusCode() + "): " + resp.body());
        }
        Object parsed = new MiniJsonParser(resp.body()).parse();
        if (parsed instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> row) {
            return str(((Map<String, Object>) row).get("id"));
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public String upsertRestroom(String baseUrl, String key, Restroom r, String venueUuid)
            throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("venue_id", venueUuid);
        body.put("location_detail", buildLocationDetail(r));
        body.put("gender_access", mapGenderToSupabase(r.genderAccess()));
        body.put("bidet_status", mapBidetToSupabase(r.bidetStatus()));
        body.put("water_pressure", mapPressureToSupabase(r.bidetStatus(), r.avgWaterPressure()));
        body.put("has_tissue", r.hasTissue());
        body.put("has_soap", r.hasSoap());
        body.put("is_paid", !r.isFree());
        body.put("fee_php", r.accessFeePhp());
        if (r.lastVerifiedAt() != null) {
            body.put("last_reported_at", DateTimeUtil.toIso(r.lastVerifiedAt()) + "Z");
        }

        HttpResponse<String> resp = sendPostUpsert(
                URI.create(baseUrl + "/rest/v1/restrooms?on_conflict=venue_id,location_detail,gender_access"),
                key,
                toJson(List.of(body))
        );
        if (!is2xx(resp)) {
            throw new IOException("Supabase restroom upsert failed (HTTP " + resp.statusCode() + "): " + resp.body());
        }
        Object parsed = new MiniJsonParser(resp.body()).parse();
        if (parsed instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> row) {
            return str(((Map<String, Object>) row).get("id"));
        }
        return null;
    }

    private boolean tryUpsertReview(String baseUrl, String key, String restroomUuid, Review rev) {
        try {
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

            HttpResponse<String> resp = sendPostUpsert(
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
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("report_key", sha256(restroomUuid + "|" + sr.reporterName() + "|" + sr.issueType().name() + "|" + sr.details()));
            body.put("restroom_id", restroomUuid);
            body.put("reporter_name", sr.reporterName());
            body.put("issue_type", sr.issueType().name());
            body.put("details", sr.details());
            body.put("status", sr.status().name());

            HttpResponse<String> resp = sendPostUpsert(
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
            HttpResponse<String> resp = sendPostUpsert(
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
            String u = URLEncoder.encode(username, StandardCharsets.UTF_8);
            String r = URLEncoder.encode(restroomUuid, StandardCharsets.UTF_8);
            HttpRequest.Builder req = baseRequest(
                    URI.create(baseUrl + "/rest/v1/user_favorites?username=eq." + u + "&restroom_id=eq." + r),
                    key
            ).DELETE();
            httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    // ==================== HTTP & Mapping Helpers ====================

    private HttpRequest.Builder baseRequest(URI uri, String key) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(20))
                .header("apikey", key)
                .header("Accept", "application/json")
                .header("User-Agent", "maybidetba-desktop-client/1.0");
        if (!key.startsWith("sb_publishable_") && !key.startsWith("sb_secret_")
                && key.chars().filter(c -> c == '.').count() == 2) {
            builder.header("Authorization", "Bearer " + key);
        }
        return builder;
    }

    private HttpResponse<String> sendGet(URI uri, String key) throws IOException, InterruptedException {
        return httpClient.send(baseRequest(uri, key).GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> sendPostUpsert(URI uri, String key, String jsonBody)
            throws IOException, InterruptedException {
        HttpRequest req = baseRequest(uri, key)
                .header("Content-Type", "application/json")
                .header("Prefer", "resolution=merge-duplicates,return=representation")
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

    public static String buildCanonicalKey(String venueName, String city) {
        String raw = (venueName != null ? venueName : "") + " " + (city != null ? city : "");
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
                    || NormalizationUtil.normalize(r.landmarkHint()).equals(nl))) {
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

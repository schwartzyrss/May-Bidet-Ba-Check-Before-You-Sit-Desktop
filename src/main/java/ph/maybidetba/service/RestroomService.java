package ph.maybidetba.service;

import ph.maybidetba.dao.AuditLogDao;
import ph.maybidetba.dao.RestroomDao;
import ph.maybidetba.dao.ReviewDao;
import ph.maybidetba.dao.VenueDao;
import ph.maybidetba.model.AuditLog;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.CrowdLevel;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.Review;
import ph.maybidetba.model.ScoreBadge;
import ph.maybidetba.model.User;
import ph.maybidetba.model.Venue;
import ph.maybidetba.model.VerificationStatus;
import ph.maybidetba.util.DateTimeUtil;
import ph.maybidetba.util.NormalizationUtil;
import ph.maybidetba.util.ValidationUtil;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class RestroomService {

    public static final double WEIGHT_POOPABILITY = 0.40;
    public static final double WEIGHT_CLEANLINESS = 0.30;
    public static final double WEIGHT_WATER_PRESSURE = 0.30;
    public static final int STALE_DAYS_THRESHOLD = 180;

    private final VenueDao venueDao;
    private final RestroomDao restroomDao;
    private final ReviewDao reviewDao;
    private final AuditLogDao auditLogDao;
    private SupabaseSyncService supabaseSyncService;

    public RestroomService(VenueDao venueDao, RestroomDao restroomDao,
                           ReviewDao reviewDao, AuditLogDao auditLogDao) {
        this.venueDao = venueDao;
        this.restroomDao = restroomDao;
        this.reviewDao = reviewDao;
        this.auditLogDao = auditLogDao;
    }

    public void setSupabaseSyncService(SupabaseSyncService supabaseSyncService) {
        this.supabaseSyncService = supabaseSyncService;
    }

    public List<Venue> findAllVenues() throws SQLException {
        return venueDao.findAll();
    }

    public List<Venue> findPotentialDuplicateVenues(String venueName, String cityMunicipality) throws SQLException {
        String normName = NormalizationUtil.normalize(venueName);
        String normCity = NormalizationUtil.normalize(cityMunicipality);
        if (normName.isEmpty() || normCity.isEmpty()) {
            return List.of();
        }
        List<Venue> matches = new ArrayList<>();
        for (Venue existing : venueDao.findAll()) {
            if (!NormalizationUtil.normalize(existing.cityMunicipality()).equals(normCity)) {
                continue;
            }
            String exNorm = NormalizationUtil.normalize(existing.name());
            if (exNorm.equals(normName)) {
                matches.add(existing);
                continue;
            }
            boolean containsMatch = (normName.length() >= 4 && exNorm.contains(normName))
                    || (exNorm.length() >= 4 && normName.contains(exNorm));
            int distance = NormalizationUtil.levenshteinDistance(normName, exNorm);
            if (containsMatch || distance <= 3) {
                matches.add(existing);
            }
        }
        return matches;
    }

    public Venue createVenue(String name, String category, String cityMunicipality,
                             String provinceRegion, String addressNotes) throws SQLException {
        if (ValidationUtil.isBlank(name) || ValidationUtil.isBlank(cityMunicipality) || ValidationUtil.isBlank(provinceRegion)) {
            throw new IllegalArgumentException("Venue name, city/municipality, and province/region are required.");
        }
        Venue v = new Venue(0, name.trim(),
                ValidationUtil.isBlank(category) ? "OTHER" : category.trim(),
                cityMunicipality.trim(), provinceRegion.trim(),
                ValidationUtil.safeTrim(addressNotes), null, null);
        Venue saved = venueDao.insert(v);
        if (supabaseSyncService != null) {
            supabaseSyncService.autoSaveVenueAsync(saved);
        }
        return saved;
    }

    public List<Restroom> findAll() throws SQLException {
        return restroomDao.findAllWithVenue();
    }

    public Optional<Restroom> findById(long id) throws SQLException {
        return restroomDao.findById(id);
    }

    public List<Restroom> findEmergency(boolean workingBidetOnly, boolean freeOnly,
                                        boolean pwdOnly, boolean tissueOnly, String query) throws SQLException {
        return restroomDao.findEmergency(workingBidetOnly, freeOnly, pwdOnly, tissueOnly, query);
    }

    public List<String> findDistinctCities() throws SQLException {
        return restroomDao.findDistinctCities();
    }

    /**
     * One-click "Still Working" quick check-in: refreshes last_verified_at so active restrooms
     * stay fresh past the 180-day threshold without requiring a full review.
     */
    public Restroom confirmStillWorking(long restroomId, User actor) throws SQLException {
        if (actor != null && actor.role() != null && !actor.role().canContribute()) {
            throw new SecurityException("Viewer accounts cannot check in. Switch to Contributor or higher.");
        }
        Restroom existing = restroomDao.findById(restroomId)
                .orElseThrow(() -> new IllegalArgumentException("Restroom #" + restroomId + " not found."));
        VerificationStatus nextStatus = (existing.verificationStatus() == VerificationStatus.NEEDS_RECHECK
                || existing.verificationStatus() == VerificationStatus.PENDING)
                ? VerificationStatus.VERIFIED
                : existing.verificationStatus();
        LocalDateTime now = LocalDateTime.now();
        restroomDao.updateVerificationStatus(restroomId, nextStatus, now);
        logAudit(actor, "CONFIRM_WORKING", "restrooms", restroomId,
                "Quick check-in confirmed restroom #" + restroomId + " is still working.");
        if (supabaseSyncService != null) {
            supabaseSyncService.autoConfirmStillWorkingAsync(restroomId);
        }
        return restroomDao.findById(restroomId).orElse(existing);
    }

    public List<Review> findReviews(long restroomId) throws SQLException {
        return reviewDao.findByRestroomId(restroomId);
    }

    public Restroom submitRestroom(long venueId, String buildingWing, String floorLevel, String landmarkHint,
                                   GenderAccess genderAccess, BidetStatus bidetStatus, BidetType bidetType,
                                   double accessFeePhp, boolean hasTissue, boolean hasSoap,
                                   boolean hasWorkingLock, boolean hasAircon, boolean pwdAccessible,
                                   String photoPath, User actor) throws SQLException {
        if (actor != null && actor.role() != null && !actor.role().canContribute()) {
            throw new SecurityException("Viewer accounts cannot submit restrooms. Switch to Contributor or higher.");
        }
        validateRestroomInputs(venueId, floorLevel, landmarkHint, genderAccess, bidetStatus, accessFeePhp);
        VerificationStatus initialStatus = (actor != null && actor.role().canModerate())
                ? VerificationStatus.VERIFIED
                : VerificationStatus.PENDING;
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime verifiedAt = initialStatus == VerificationStatus.VERIFIED ? now : null;

        Restroom toInsert = new Restroom(
                0, venueId, ValidationUtil.safeTrim(buildingWing), floorLevel.trim(), landmarkHint.trim(),
                genderAccess, bidetStatus, bidetType != null ? bidetType : BidetType.NONE,
                Math.max(0.0, accessFeePhp), hasTissue, hasSoap, hasWorkingLock, hasAircon, pwdAccessible,
                photoPath, initialStatus, verifiedAt, actor != null ? actor.id() : null, now, now,
                null, null, null, null, null, 0.0, 0.0, 0.0, 0.0, 0,
                determineBadge(0.0, 0, bidetStatus).getLabel(), 0
        );
        Restroom saved = restroomDao.insert(toInsert);
        logAudit(actor, "SUBMIT_RESTROOM", "restrooms", saved.id(),
                "Submitted restroom '" + saved.floorLevel() + " - " + saved.landmarkHint() + "' (" + initialStatus + ")");
        if (supabaseSyncService != null) {
            supabaseSyncService.autoSaveRestroomAsync(saved.id());
        }
        return saved;
    }

    public Restroom updateRestroom(Restroom existing, long venueId, String buildingWing, String floorLevel,
                                   String landmarkHint, GenderAccess genderAccess, BidetStatus bidetStatus,
                                   BidetType bidetType, double accessFeePhp, boolean hasTissue, boolean hasSoap,
                                   boolean hasWorkingLock, boolean hasAircon, boolean pwdAccessible,
                                   String photoPath, User actor) throws SQLException {
        if (actor != null && actor.role() != null && !actor.role().canContribute()) {
            throw new SecurityException("Viewer accounts cannot edit restrooms.");
        }
        validateRestroomInputs(venueId, floorLevel, landmarkHint, genderAccess, bidetStatus, accessFeePhp);
        Restroom updated = new Restroom(
                existing.id(), venueId, ValidationUtil.safeTrim(buildingWing), floorLevel.trim(), landmarkHint.trim(),
                genderAccess, bidetStatus, bidetType != null ? bidetType : BidetType.NONE,
                Math.max(0.0, accessFeePhp), hasTissue, hasSoap, hasWorkingLock, hasAircon, pwdAccessible,
                photoPath, existing.verificationStatus(), existing.lastVerifiedAt(), existing.createdBy(),
                existing.createdAt(), LocalDateTime.now(),
                existing.venueName(), existing.venueCategory(), existing.venueCity(), existing.venueProvince(),
                existing.venueAddress(), existing.avgPoopability(), existing.avgCleanliness(),
                existing.avgWaterPressure(), existing.weightedScore(), existing.reviewCount(),
                existing.badge(), existing.openFlagCount()
        );
        restroomDao.update(updated);
        logAudit(actor, "UPDATE_RESTROOM", "restrooms", existing.id(),
                "Updated restroom #" + existing.id());
        if (supabaseSyncService != null) {
            supabaseSyncService.autoSaveRestroomAsync(existing.id());
        }
        return restroomDao.findById(existing.id()).orElse(updated);
    }

    public Review submitReview(long restroomId, User actor, int waterPressureRating,
                               int cleanlinessRating, int poopabilityRating,
                               CrowdLevel crowdLevel, String fieldNotes, String visitedDate) throws SQLException {
        if (actor != null && actor.role() != null && !actor.role().canContribute()) {
            throw new SecurityException("Viewer accounts cannot submit reviews. Switch to Contributor or higher.");
        }
        if (waterPressureRating < 0 || waterPressureRating > 5) {
            throw new IllegalArgumentException("Water pressure rating must be between 0 and 5.");
        }
        if (!ValidationUtil.isValidRating(cleanlinessRating) || !ValidationUtil.isValidRating(poopabilityRating)) {
            throw new IllegalArgumentException("Cleanliness and Poopability ratings must be between 1 and 5.");
        }
        if (ValidationUtil.isBlank(fieldNotes)) {
            throw new IllegalArgumentException("Field notes are required.");
        }
        String effectiveVisited = ValidationUtil.isBlank(visitedDate)
                ? DateTimeUtil.formatDateOnly(LocalDateTime.now())
                : visitedDate.trim();
        Review review = new Review(
                0, restroomId, actor != null ? actor.id() : null,
                actor != null ? actor.displayName() : "Anonymous",
                waterPressureRating, cleanlinessRating, poopabilityRating,
                crowdLevel != null ? crowdLevel : CrowdLevel.MODERATE,
                fieldNotes.trim(), effectiveVisited, LocalDateTime.now()
        );
        Review saved = reviewDao.insert(review);
        logAudit(actor, "SUBMIT_REVIEW", "reviews", saved.id(),
                "Review on restroom #" + restroomId + " (Poop=" + poopabilityRating
                        + ", Clean=" + cleanlinessRating + ", Pressure=" + waterPressureRating + ")");
        if (supabaseSyncService != null) {
            supabaseSyncService.autoSaveReviewAsync(restroomId, saved);
        }
        return saved;
    }

    public double computeWeightedScore(double poopability, double cleanliness, double waterPressure) {
        double raw = (WEIGHT_POOPABILITY * poopability)
                + (WEIGHT_CLEANLINESS * cleanliness)
                + (WEIGHT_WATER_PRESSURE * waterPressure);
        return Math.round(raw * 100.0) / 100.0;
    }

    public ScoreBadge determineBadge(double weightedScore, int reviewCount, BidetStatus bidetStatus) {
        if (bidetStatus == BidetStatus.NONE || bidetStatus == BidetStatus.BROKEN) {
            return ScoreBadge.EMERGENCY_ONLY;
        }
        if (reviewCount <= 0) {
            return ScoreBadge.UNRATED;
        }
        if (weightedScore >= 4.50) {
            return ScoreBadge.ELITE_THRONE;
        }
        if (weightedScore >= 3.70) {
            return ScoreBadge.BIDET_APPROVED;
        }
        if (weightedScore >= 2.80) {
            return ScoreBadge.USABLE;
        }
        return ScoreBadge.EMERGENCY_ONLY;
    }

    public int runFreshnessSweep() throws SQLException {
        return runFreshnessSweep(LocalDateTime.now());
    }

    public int runFreshnessSweep(LocalDateTime referenceNow) throws SQLException {
        LocalDateTime cutoff = referenceNow.minusDays(STALE_DAYS_THRESHOLD);
        List<Restroom> stale = restroomDao.findVerifiedOlderThan(cutoff);
        for (Restroom r : stale) {
            restroomDao.updateVerificationStatus(r.id(), VerificationStatus.NEEDS_RECHECK, r.lastVerifiedAt());
            auditLogDao.insert(new AuditLog(
                    0, null, "SYSTEM", "MARK_NEEDS_RECHECK", "restrooms", r.id(),
                    "Verified timestamp older than " + STALE_DAYS_THRESHOLD + " days; marked NEEDS_RECHECK.",
                    referenceNow
            ));
        }
        return stale.size();
    }

    private void validateRestroomInputs(long venueId, String floorLevel, String landmarkHint,
                                        GenderAccess genderAccess, BidetStatus bidetStatus, double accessFeePhp) {
        if (venueId <= 0) {
            throw new IllegalArgumentException("Please select or create a venue.");
        }
        if (ValidationUtil.isBlank(floorLevel)) {
            throw new IllegalArgumentException("Floor level is required.");
        }
        if (ValidationUtil.isBlank(landmarkHint)) {
            throw new IllegalArgumentException("Landmark hint is required.");
        }
        if (genderAccess == null || bidetStatus == null) {
            throw new IllegalArgumentException("Gender access and bidet status are required.");
        }
        if (accessFeePhp < 0) {
            throw new IllegalArgumentException("Access fee cannot be negative.");
        }
    }

    private void logAudit(User actor, String action, String targetTable, long targetId, String summary) throws SQLException {
        AuditLog entry = new AuditLog(
                0,
                actor != null ? actor.id() : null,
                actor != null ? actor.displayName() : "SYSTEM",
                action, targetTable, targetId, summary, LocalDateTime.now()
        );
        auditLogDao.insert(entry);
        if (supabaseSyncService != null) {
            supabaseSyncService.autoSaveAuditLogAsync(entry);
        }
    }
}

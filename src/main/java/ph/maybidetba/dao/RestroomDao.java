package ph.maybidetba.dao;

import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.ScoreBadge;
import ph.maybidetba.model.VerificationStatus;
import ph.maybidetba.util.DateTimeUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class RestroomDao {

    private static final String SQL_INSERT =
            "INSERT INTO restrooms (venue_id, building_wing, floor_level, landmark_hint, gender_access, " +
            "bidet_status, bidet_type, access_fee_php, has_tissue, has_soap, has_working_lock, has_aircon, " +
            "is_pwd_accessible, photo_path, verification_status, last_verified_at, created_by, created_at, updated_at) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String SQL_UPDATE =
            "UPDATE restrooms SET venue_id = ?, building_wing = ?, floor_level = ?, landmark_hint = ?, " +
            "gender_access = ?, bidet_status = ?, bidet_type = ?, access_fee_php = ?, has_tissue = ?, " +
            "has_soap = ?, has_working_lock = ?, has_aircon = ?, is_pwd_accessible = ?, photo_path = ?, " +
            "verification_status = ?, last_verified_at = ?, updated_at = ? WHERE id = ?";

    private static final String SQL_FIND_BY_ID =
            "SELECT r.id, r.venue_id, r.building_wing, r.floor_level, r.landmark_hint, r.gender_access, " +
            "r.bidet_status, r.bidet_type, r.access_fee_php, r.has_tissue, r.has_soap, r.has_working_lock, " +
            "r.has_aircon, r.is_pwd_accessible, r.photo_path, r.verification_status, r.last_verified_at, " +
            "r.created_by, r.created_at, r.updated_at, " +
            "v.name AS venue_name, v.category AS venue_category, v.city_municipality AS venue_city, " +
            "v.province_region AS venue_province, COALESCE(v.address_notes, '') AS venue_address, " +
            "COALESCE(rev.avg_poop, 0.0) AS avg_poopability, " +
            "COALESCE(rev.avg_clean, 0.0) AS avg_cleanliness, " +
            "COALESCE(rev.avg_press, 0.0) AS avg_water_pressure, " +
            "COALESCE(rev.rev_count, 0) AS review_count, " +
            "COALESCE(flg.flag_count, 0) AS open_flag_count " +
            "FROM restrooms r " +
            "JOIN venues v ON r.venue_id = v.id " +
            "LEFT JOIN (SELECT restroom_id, AVG(poopability_rating) AS avg_poop, AVG(cleanliness_rating) AS avg_clean, " +
            "  AVG(water_pressure_rating) AS avg_press, COUNT(*) AS rev_count FROM reviews GROUP BY restroom_id) rev ON rev.restroom_id = r.id " +
            "LEFT JOIN (SELECT restroom_id, COUNT(*) AS flag_count FROM status_reports WHERE status = 'OPEN' GROUP BY restroom_id) flg ON flg.restroom_id = r.id " +
            "WHERE r.id = ?";

    private static final String SQL_FIND_ALL =
            "SELECT r.id, r.venue_id, r.building_wing, r.floor_level, r.landmark_hint, r.gender_access, " +
            "r.bidet_status, r.bidet_type, r.access_fee_php, r.has_tissue, r.has_soap, r.has_working_lock, " +
            "r.has_aircon, r.is_pwd_accessible, r.photo_path, r.verification_status, r.last_verified_at, " +
            "r.created_by, r.created_at, r.updated_at, " +
            "v.name AS venue_name, v.category AS venue_category, v.city_municipality AS venue_city, " +
            "v.province_region AS venue_province, COALESCE(v.address_notes, '') AS venue_address, " +
            "COALESCE(rev.avg_poop, 0.0) AS avg_poopability, " +
            "COALESCE(rev.avg_clean, 0.0) AS avg_cleanliness, " +
            "COALESCE(rev.avg_press, 0.0) AS avg_water_pressure, " +
            "COALESCE(rev.rev_count, 0) AS review_count, " +
            "COALESCE(flg.flag_count, 0) AS open_flag_count " +
            "FROM restrooms r " +
            "JOIN venues v ON r.venue_id = v.id " +
            "LEFT JOIN (SELECT restroom_id, AVG(poopability_rating) AS avg_poop, AVG(cleanliness_rating) AS avg_clean, " +
            "  AVG(water_pressure_rating) AS avg_press, COUNT(*) AS rev_count FROM reviews GROUP BY restroom_id) rev ON rev.restroom_id = r.id " +
            "LEFT JOIN (SELECT restroom_id, COUNT(*) AS flag_count FROM status_reports WHERE status = 'OPEN' GROUP BY restroom_id) flg ON flg.restroom_id = r.id " +
            "ORDER BY (0.40 * COALESCE(rev.avg_poop, 0) + 0.30 * COALESCE(rev.avg_clean, 0) + 0.30 * COALESCE(rev.avg_press, 0)) DESC, v.name ASC";

    private static final String SQL_FIND_EMERGENCY =
            "SELECT r.id, r.venue_id, r.building_wing, r.floor_level, r.landmark_hint, r.gender_access, " +
            "r.bidet_status, r.bidet_type, r.access_fee_php, r.has_tissue, r.has_soap, r.has_working_lock, " +
            "r.has_aircon, r.is_pwd_accessible, r.photo_path, r.verification_status, r.last_verified_at, " +
            "r.created_by, r.created_at, r.updated_at, " +
            "v.name AS venue_name, v.category AS venue_category, v.city_municipality AS venue_city, " +
            "v.province_region AS venue_province, COALESCE(v.address_notes, '') AS venue_address, " +
            "COALESCE(rev.avg_poop, 0.0) AS avg_poopability, " +
            "COALESCE(rev.avg_clean, 0.0) AS avg_cleanliness, " +
            "COALESCE(rev.avg_press, 0.0) AS avg_water_pressure, " +
            "COALESCE(rev.rev_count, 0) AS review_count, " +
            "COALESCE(flg.flag_count, 0) AS open_flag_count " +
            "FROM restrooms r " +
            "JOIN venues v ON r.venue_id = v.id " +
            "LEFT JOIN (SELECT restroom_id, AVG(poopability_rating) AS avg_poop, AVG(cleanliness_rating) AS avg_clean, " +
            "  AVG(water_pressure_rating) AS avg_press, COUNT(*) AS rev_count FROM reviews GROUP BY restroom_id) rev ON rev.restroom_id = r.id " +
            "LEFT JOIN (SELECT restroom_id, COUNT(*) AS flag_count FROM status_reports WHERE status = 'OPEN' GROUP BY restroom_id) flg ON flg.restroom_id = r.id " +
            "WHERE r.verification_status != 'ARCHIVED' " +
            "AND (? = 0 OR r.bidet_status = 'WORKING') " +
            "AND (? = 0 OR r.access_fee_php <= 0.0) " +
            "AND (? = 0 OR r.is_pwd_accessible = 1) " +
            "AND (? = 0 OR r.has_tissue = 1) " +
            "AND (? = '' OR LOWER(v.city_municipality) LIKE ? OR LOWER(v.province_region) LIKE ? OR LOWER(v.name) LIKE ? OR LOWER(r.landmark_hint) LIKE ?) " +
            "ORDER BY CASE r.bidet_status WHEN 'WORKING' THEN 0 WHEN 'WEAK_PRESSURE' THEN 1 WHEN 'PAY_LOUNGE_ONLY' THEN 2 WHEN 'BROKEN' THEN 3 ELSE 4 END, " +
            "(0.40 * COALESCE(rev.avg_poop, 0) + 0.30 * COALESCE(rev.avg_clean, 0) + 0.30 * COALESCE(rev.avg_press, 0)) DESC, v.name ASC";

    private static final String SQL_FIND_BY_VERIFICATION =
            "SELECT r.id, r.venue_id, r.building_wing, r.floor_level, r.landmark_hint, r.gender_access, " +
            "r.bidet_status, r.bidet_type, r.access_fee_php, r.has_tissue, r.has_soap, r.has_working_lock, " +
            "r.has_aircon, r.is_pwd_accessible, r.photo_path, r.verification_status, r.last_verified_at, " +
            "r.created_by, r.created_at, r.updated_at, " +
            "v.name AS venue_name, v.category AS venue_category, v.city_municipality AS venue_city, " +
            "v.province_region AS venue_province, COALESCE(v.address_notes, '') AS venue_address, " +
            "COALESCE(rev.avg_poop, 0.0) AS avg_poopability, " +
            "COALESCE(rev.avg_clean, 0.0) AS avg_cleanliness, " +
            "COALESCE(rev.avg_press, 0.0) AS avg_water_pressure, " +
            "COALESCE(rev.rev_count, 0) AS review_count, " +
            "COALESCE(flg.flag_count, 0) AS open_flag_count " +
            "FROM restrooms r " +
            "JOIN venues v ON r.venue_id = v.id " +
            "LEFT JOIN (SELECT restroom_id, AVG(poopability_rating) AS avg_poop, AVG(cleanliness_rating) AS avg_clean, " +
            "  AVG(water_pressure_rating) AS avg_press, COUNT(*) AS rev_count FROM reviews GROUP BY restroom_id) rev ON rev.restroom_id = r.id " +
            "LEFT JOIN (SELECT restroom_id, COUNT(*) AS flag_count FROM status_reports WHERE status = 'OPEN' GROUP BY restroom_id) flg ON flg.restroom_id = r.id " +
            "WHERE r.verification_status = ? ORDER BY r.updated_at DESC";

    private static final String SQL_FIND_VERIFIED_OLDER_THAN =
            "SELECT r.id, r.venue_id, r.building_wing, r.floor_level, r.landmark_hint, r.gender_access, " +
            "r.bidet_status, r.bidet_type, r.access_fee_php, r.has_tissue, r.has_soap, r.has_working_lock, " +
            "r.has_aircon, r.is_pwd_accessible, r.photo_path, r.verification_status, r.last_verified_at, " +
            "r.created_by, r.created_at, r.updated_at, " +
            "v.name AS venue_name, v.category AS venue_category, v.city_municipality AS venue_city, " +
            "v.province_region AS venue_province, COALESCE(v.address_notes, '') AS venue_address, " +
            "0.0 AS avg_poopability, 0.0 AS avg_cleanliness, 0.0 AS avg_water_pressure, 0 AS review_count, 0 AS open_flag_count " +
            "FROM restrooms r JOIN venues v ON r.venue_id = v.id " +
            "WHERE r.verification_status = 'VERIFIED' " +
            "AND COALESCE(r.last_verified_at, r.updated_at, r.created_at) < ?";

    private static final String SQL_UPDATE_VERIFICATION =
            "UPDATE restrooms SET verification_status = ?, last_verified_at = ?, updated_at = ? WHERE id = ?";

    private static final String SQL_UPDATE_BIDET_STATUS =
            "UPDATE restrooms SET bidet_status = ?, updated_at = ? WHERE id = ?";

    private static final String SQL_DISTINCT_CITIES =
            "SELECT DISTINCT v.city_municipality FROM venues v " +
            "JOIN restrooms r ON r.venue_id = v.id " +
            "WHERE r.verification_status != 'ARCHIVED' AND TRIM(v.city_municipality) != '' " +
            "ORDER BY LOWER(v.city_municipality) ASC";

    private final DatabaseManager db;

    public RestroomDao(DatabaseManager db) {
        this.db = db;
    }

    public Restroom insert(Restroom r) throws SQLException {
        LocalDateTime now = r.createdAt() != null ? r.createdAt() : LocalDateTime.now();
        LocalDateTime updated = r.updatedAt() != null ? r.updatedAt() : now;
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_INSERT, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, r.venueId());
            ps.setString(2, r.buildingWing());
            ps.setString(3, r.floorLevel().trim());
            ps.setString(4, r.landmarkHint().trim());
            ps.setString(5, r.genderAccess().name());
            ps.setString(6, r.bidetStatus().name());
            if (r.bidetType() != null) {
                ps.setString(7, r.bidetType().name());
            } else if (r.bidetStatus() == BidetStatus.NONE) {
                ps.setString(7, BidetType.NONE.name());
            } else {
                ps.setNull(7, Types.VARCHAR);
            }
            ps.setDouble(8, r.accessFeePhp());
            ps.setInt(9, r.hasTissue() ? 1 : 0);
            ps.setInt(10, r.hasSoap() ? 1 : 0);
            ps.setInt(11, r.hasWorkingLock() ? 1 : 0);
            ps.setInt(12, r.hasAircon() ? 1 : 0);
            ps.setInt(13, r.pwdAccessible() ? 1 : 0);
            ps.setString(14, r.photoPath());
            ps.setString(15, r.verificationStatus().name());
            ps.setString(16, DateTimeUtil.toIso(r.lastVerifiedAt()));
            if (r.createdBy() != null) {
                ps.setLong(17, r.createdBy());
            } else {
                ps.setNull(17, Types.INTEGER);
            }
            ps.setString(18, DateTimeUtil.toIso(now));
            ps.setString(19, DateTimeUtil.toIso(updated));
            ps.executeUpdate();
            long id = r.id();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    id = keys.getLong(1);
                }
            }
            return findById(id).orElse(r);
        }
    }

    public void update(Restroom r) throws SQLException {
        LocalDateTime now = LocalDateTime.now();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_UPDATE)) {
            ps.setLong(1, r.venueId());
            ps.setString(2, r.buildingWing());
            ps.setString(3, r.floorLevel().trim());
            ps.setString(4, r.landmarkHint().trim());
            ps.setString(5, r.genderAccess().name());
            ps.setString(6, r.bidetStatus().name());
            if (r.bidetType() != null) {
                ps.setString(7, r.bidetType().name());
            } else if (r.bidetStatus() == BidetStatus.NONE) {
                ps.setString(7, BidetType.NONE.name());
            } else {
                ps.setNull(7, Types.VARCHAR);
            }
            ps.setDouble(8, r.accessFeePhp());
            ps.setInt(9, r.hasTissue() ? 1 : 0);
            ps.setInt(10, r.hasSoap() ? 1 : 0);
            ps.setInt(11, r.hasWorkingLock() ? 1 : 0);
            ps.setInt(12, r.hasAircon() ? 1 : 0);
            ps.setInt(13, r.pwdAccessible() ? 1 : 0);
            ps.setString(14, r.photoPath());
            ps.setString(15, r.verificationStatus().name());
            ps.setString(16, DateTimeUtil.toIso(r.lastVerifiedAt()));
            ps.setString(17, DateTimeUtil.toIso(now));
            ps.setLong(18, r.id());
            ps.executeUpdate();
        }
    }

    public Optional<Restroom> findById(long id) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_ID)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public List<Restroom> findAllWithVenue() throws SQLException {
        List<Restroom> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_ALL);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        }
        return list;
    }

    public List<Restroom> findEmergency(boolean workingBidetOnly, boolean freeOnly,
                                        boolean pwdOnly, boolean tissueOnly, String cityOrVenueQuery) throws SQLException {
        String q = cityOrVenueQuery == null ? "" : cityOrVenueQuery.trim().toLowerCase();
        String like = "%" + q + "%";
        List<Restroom> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_EMERGENCY)) {
            ps.setInt(1, workingBidetOnly ? 1 : 0);
            ps.setInt(2, freeOnly ? 1 : 0);
            ps.setInt(3, pwdOnly ? 1 : 0);
            ps.setInt(4, tissueOnly ? 1 : 0);
            ps.setString(5, q);
            ps.setString(6, like);
            ps.setString(7, like);
            ps.setString(8, like);
            ps.setString(9, like);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        }
        return list;
    }

    public List<Restroom> findByVerificationStatus(VerificationStatus status) throws SQLException {
        List<Restroom> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_VERIFICATION)) {
            ps.setString(1, status.name());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        }
        return list;
    }

    public List<Restroom> findVerifiedOlderThan(LocalDateTime cutoff) throws SQLException {
        List<Restroom> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_VERIFIED_OLDER_THAN)) {
            ps.setString(1, DateTimeUtil.toIso(cutoff));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        }
        return list;
    }

    public void updateVerificationStatus(long id, VerificationStatus status, LocalDateTime lastVerifiedAt) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_UPDATE_VERIFICATION)) {
            ps.setString(1, status.name());
            ps.setString(2, DateTimeUtil.toIso(lastVerifiedAt));
            ps.setString(3, DateTimeUtil.toIso(LocalDateTime.now()));
            ps.setLong(4, id);
            ps.executeUpdate();
        }
    }

    public void updateBidetStatus(long id, BidetStatus bidetStatus) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_UPDATE_BIDET_STATUS)) {
            ps.setString(1, bidetStatus.name());
            ps.setString(2, DateTimeUtil.toIso(LocalDateTime.now()));
            ps.setLong(3, id);
            ps.executeUpdate();
        }
    }

    public List<String> findDistinctCities() throws SQLException {
        List<String> cities = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_DISTINCT_CITIES);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String c = rs.getString(1);
                if (c != null && !c.isBlank()) {
                    cities.add(c.trim());
                }
            }
        }
        return cities;
    }

    private Restroom mapRow(ResultSet rs) throws SQLException {
        long createdByVal = rs.getLong("created_by");
        Long createdByObj = rs.wasNull() ? null : createdByVal;
        BidetStatus bidetStatus = BidetStatus.valueOf(rs.getString("bidet_status"));
        String bTypeRaw = rs.getString("bidet_type");
        BidetType bidetType = bTypeRaw != null
                ? BidetType.valueOf(bTypeRaw)
                : (bidetStatus == BidetStatus.NONE ? BidetType.NONE : null);

        double avgPoop = round2(rs.getDouble("avg_poopability"));
        double avgClean = round2(rs.getDouble("avg_cleanliness"));
        double avgPress = round2(rs.getDouble("avg_water_pressure"));
        int revCount = rs.getInt("review_count");
        double weighted = round2(0.40 * avgPoop + 0.30 * avgClean + 0.30 * avgPress);
        String badge = computeBadge(weighted, revCount, bidetStatus).getLabel();

        return new Restroom(
                rs.getLong("id"),
                rs.getLong("venue_id"),
                rs.getString("building_wing"),
                rs.getString("floor_level"),
                rs.getString("landmark_hint"),
                GenderAccess.valueOf(rs.getString("gender_access")),
                bidetStatus,
                bidetType,
                rs.getDouble("access_fee_php"),
                rs.getInt("has_tissue") == 1,
                rs.getInt("has_soap") == 1,
                rs.getInt("has_working_lock") == 1,
                rs.getInt("has_aircon") == 1,
                rs.getInt("is_pwd_accessible") == 1,
                rs.getString("photo_path"),
                VerificationStatus.valueOf(rs.getString("verification_status")),
                DateTimeUtil.fromIso(rs.getString("last_verified_at")),
                createdByObj,
                DateTimeUtil.fromIso(rs.getString("created_at")),
                DateTimeUtil.fromIso(rs.getString("updated_at")),
                rs.getString("venue_name"),
                rs.getString("venue_category"),
                rs.getString("venue_city"),
                rs.getString("venue_province"),
                rs.getString("venue_address"),
                avgPoop,
                avgClean,
                avgPress,
                weighted,
                revCount,
                badge,
                rs.getInt("open_flag_count")
        );
    }

    private ScoreBadge computeBadge(double weightedScore, int reviewCount, BidetStatus bidetStatus) {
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

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    public String findCloudId(long localId) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT cloud_id FROM restrooms WHERE id = ?")) {
            ps.setLong(1, localId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString("cloud_id") : null;
            }
        }
    }

    public Map<String, Long> findLocalIdsByCloudId() throws SQLException {
        Map<String, Long> map = new HashMap<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT id, cloud_id FROM restrooms WHERE cloud_id IS NOT NULL");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String cid = rs.getString("cloud_id");
                if (cid != null && !cid.isBlank()) {
                    map.put(cid, rs.getLong("id"));
                }
            }
        }
        return map;
    }

    public void updateCloudId(long localId, String cloudId) throws SQLException {
        if (cloudId == null || cloudId.isBlank()) return;
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement("UPDATE restrooms SET cloud_id = ? WHERE id = ?")) {
            ps.setString(1, cloudId.trim());
            ps.setLong(2, localId);
            ps.executeUpdate();
        }
    }

    public void batchUpdateCloudIds(Map<Long, String> cloudIdByLocalId) throws SQLException {
        if (cloudIdByLocalId == null || cloudIdByLocalId.isEmpty()) return;
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement("UPDATE restrooms SET cloud_id = ? WHERE id = ?")) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                for (Map.Entry<Long, String> entry : cloudIdByLocalId.entrySet()) {
                    if (entry.getValue() == null || entry.getValue().isBlank()) continue;
                    ps.setString(1, entry.getValue().trim());
                    ps.setLong(2, entry.getKey());
                    ps.addBatch();
                }
                ps.executeBatch();
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(prev);
            }
        }
    }
}

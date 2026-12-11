package ph.maybidetba.dao;

import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.CrowdLevel;
import ph.maybidetba.model.Review;
import ph.maybidetba.util.DateTimeUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class ReviewDao {

    private static final String SQL_INSERT =
            "INSERT INTO reviews (restroom_id, user_id, water_pressure_rating, cleanliness_rating, " +
            "poopability_rating, crowd_level, field_notes, visited_date, created_at) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String SQL_FIND_BY_RESTROOM =
            "SELECT r.id, r.restroom_id, r.user_id, COALESCE(u.display_name, 'Anonymous') AS reviewer_name, " +
            "r.water_pressure_rating, r.cleanliness_rating, r.poopability_rating, " +
            "r.crowd_level, r.field_notes, r.visited_date, r.created_at " +
            "FROM reviews r LEFT JOIN users u ON r.user_id = u.id " +
            "WHERE r.restroom_id = ? ORDER BY r.created_at DESC, r.id DESC";

    private final DatabaseManager db;

    public ReviewDao(DatabaseManager db) {
        this.db = db;
    }

    public Review insert(Review review) throws SQLException {
        LocalDateTime now = review.createdAt() != null ? review.createdAt() : LocalDateTime.now();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_INSERT, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, review.restroomId());
            if (review.userId() != null) {
                ps.setLong(2, review.userId());
            } else {
                ps.setNull(2, Types.INTEGER);
            }
            ps.setInt(3, review.waterPressureRating());
            ps.setInt(4, review.cleanlinessRating());
            ps.setInt(5, review.poopabilityRating());
            ps.setString(6, review.crowdLevel().name());
            ps.setString(7, review.fieldNotes());
            ps.setString(8, review.visitedDate());
            ps.setString(9, DateTimeUtil.toIso(now));
            ps.executeUpdate();
            long id = review.id();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    id = keys.getLong(1);
                }
            }
            return new Review(id, review.restroomId(), review.userId(), review.reviewerName(),
                    review.waterPressureRating(), review.cleanlinessRating(), review.poopabilityRating(),
                    review.crowdLevel(), review.fieldNotes(), review.visitedDate(), now);
        }
    }

    public List<Review> findByRestroomId(long restroomId) throws SQLException {
        List<Review> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_RESTROOM)) {
            ps.setLong(1, restroomId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long uid = rs.getLong("user_id");
                    Long uidObj = rs.wasNull() ? null : uid;
                    list.add(new Review(
                            rs.getLong("id"),
                            rs.getLong("restroom_id"),
                            uidObj,
                            rs.getString("reviewer_name"),
                            rs.getInt("water_pressure_rating"),
                            rs.getInt("cleanliness_rating"),
                            rs.getInt("poopability_rating"),
                            CrowdLevel.valueOf(rs.getString("crowd_level")),
                            rs.getString("field_notes"),
                            rs.getString("visited_date"),
                            DateTimeUtil.fromIso(rs.getString("created_at"))
                    ));
                }
            }
        }
        return list;
    }
}

package ph.maybidetba.dao;

import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.util.DateTimeUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

public class FavoriteDao {

    private static final String SQL_FIND_BY_USER =
            "SELECT restroom_id FROM user_favorites WHERE user_id = ?";
    private static final String SQL_EXISTS =
            "SELECT 1 FROM user_favorites WHERE user_id = ? AND restroom_id = ?";
    private static final String SQL_INSERT =
            "INSERT OR IGNORE INTO user_favorites (user_id, restroom_id, created_at) VALUES (?, ?, ?)";
    private static final String SQL_DELETE =
            "DELETE FROM user_favorites WHERE user_id = ? AND restroom_id = ?";

    private final DatabaseManager db;

    public FavoriteDao(DatabaseManager db) {
        this.db = db;
    }

    public Set<Long> findFavoriteRestroomIds(long userId) throws SQLException {
        Set<Long> ids = new HashSet<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_USER)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
        }
        return ids;
    }

    public boolean isFavorite(long userId, long restroomId) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_EXISTS)) {
            ps.setLong(1, userId);
            ps.setLong(2, restroomId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Toggles favorite state and returns true if now favorited, false if removed. */
    public boolean toggle(long userId, long restroomId) throws SQLException {
        if (isFavorite(userId, restroomId)) {
            try (Connection conn = db.getConnection();
                 PreparedStatement ps = conn.prepareStatement(SQL_DELETE)) {
                ps.setLong(1, userId);
                ps.setLong(2, restroomId);
                ps.executeUpdate();
            }
            return false;
        }
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_INSERT)) {
            ps.setLong(1, userId);
            ps.setLong(2, restroomId);
            ps.setString(3, DateTimeUtil.toIso(LocalDateTime.now()));
            ps.executeUpdate();
        }
        return true;
    }
}

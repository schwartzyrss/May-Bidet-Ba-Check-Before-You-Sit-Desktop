package ph.maybidetba.dao;

import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.AuditLog;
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

public class AuditLogDao {

    private static final String SQL_INSERT =
            "INSERT INTO audit_logs (actor_id, action, target_table, target_id, summary, created_at) " +
            "VALUES (?, ?, ?, ?, ?, ?)";
    private static final String SQL_FIND_RECENT =
            "SELECT a.id, a.actor_id, COALESCE(u.display_name, 'SYSTEM') AS actor_name, " +
            "a.action, a.target_table, a.target_id, a.summary, a.created_at " +
            "FROM audit_logs a LEFT JOIN users u ON a.actor_id = u.id " +
            "ORDER BY a.id DESC LIMIT ?";

    private final DatabaseManager db;

    public AuditLogDao(DatabaseManager db) {
        this.db = db;
    }

    public AuditLog insert(AuditLog log) throws SQLException {
        LocalDateTime now = log.createdAt() != null ? log.createdAt() : LocalDateTime.now();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_INSERT, Statement.RETURN_GENERATED_KEYS)) {
            if (log.actorId() != null) {
                ps.setLong(1, log.actorId());
            } else {
                ps.setNull(1, Types.INTEGER);
            }
            ps.setString(2, log.action());
            ps.setString(3, log.targetTable());
            ps.setLong(4, log.targetId());
            ps.setString(5, log.summary());
            ps.setString(6, DateTimeUtil.toIso(now));
            ps.executeUpdate();
            long id = log.id();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    id = keys.getLong(1);
                }
            }
            return new AuditLog(id, log.actorId(), log.actorName(), log.action(),
                    log.targetTable(), log.targetId(), log.summary(), now);
        }
    }

    public List<AuditLog> findRecent(int limit) throws SQLException {
        List<AuditLog> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_RECENT)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long actorId = rs.getLong("actor_id");
                    Long actorObj = rs.wasNull() ? null : actorId;
                    list.add(new AuditLog(
                            rs.getLong("id"),
                            actorObj,
                            rs.getString("actor_name"),
                            rs.getString("action"),
                            rs.getString("target_table"),
                            rs.getLong("target_id"),
                            rs.getString("summary"),
                            DateTimeUtil.fromIso(rs.getString("created_at"))
                    ));
                }
            }
        }
        return list;
    }
}

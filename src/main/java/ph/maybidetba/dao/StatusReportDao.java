package ph.maybidetba.dao;

import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.FlagIssueType;
import ph.maybidetba.model.FlagStatus;
import ph.maybidetba.model.StatusReport;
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

public class StatusReportDao {

    private static final String SQL_INSERT =
            "INSERT INTO status_reports (restroom_id, reported_by, issue_type, details, status, created_at) " +
            "VALUES (?, ?, ?, ?, ?, ?)";
    private static final String SQL_FIND_OPEN =
            "SELECT sr.id, sr.restroom_id, sr.reported_by, COALESCE(u.display_name, 'Anonymous') AS reporter_name, " +
            "sr.issue_type, sr.details, sr.status, sr.resolved_by, sr.created_at, " +
            "r.building_wing, r.floor_level, r.landmark_hint, v.name AS venue_name " +
            "FROM status_reports sr " +
            "JOIN restrooms r ON sr.restroom_id = r.id " +
            "JOIN venues v ON r.venue_id = v.id " +
            "LEFT JOIN users u ON sr.reported_by = u.id " +
            "WHERE sr.status = 'OPEN' ORDER BY sr.created_at DESC";
    private static final String SQL_FIND_BY_RESTROOM =
            "SELECT sr.id, sr.restroom_id, sr.reported_by, COALESCE(u.display_name, 'Anonymous') AS reporter_name, " +
            "sr.issue_type, sr.details, sr.status, sr.resolved_by, sr.created_at " +
            "FROM status_reports sr LEFT JOIN users u ON sr.reported_by = u.id " +
            "WHERE sr.restroom_id = ? ORDER BY sr.created_at DESC";
    private static final String SQL_COUNT_CRITICAL_SINCE =
            "SELECT COUNT(*) FROM status_reports " +
            "WHERE restroom_id = ? AND status = 'OPEN' " +
            "AND issue_type IN ('BIDET_BROKEN', 'NO_WATER') AND created_at >= ?";
    private static final String SQL_UPDATE_STATUS =
            "UPDATE status_reports SET status = ?, resolved_by = ? WHERE id = ?";

    private final DatabaseManager db;

    public StatusReportDao(DatabaseManager db) {
        this.db = db;
    }

    public StatusReport insert(StatusReport report) throws SQLException {
        LocalDateTime now = report.createdAt() != null ? report.createdAt() : LocalDateTime.now();
        FlagStatus status = report.status() != null ? report.status() : FlagStatus.OPEN;
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_INSERT, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, report.restroomId());
            if (report.reportedBy() != null) {
                ps.setLong(2, report.reportedBy());
            } else {
                ps.setNull(2, Types.INTEGER);
            }
            ps.setString(3, report.issueType().name());
            ps.setString(4, report.details());
            ps.setString(5, status.name());
            ps.setString(6, DateTimeUtil.toIso(now));
            ps.executeUpdate();
            long id = report.id();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    id = keys.getLong(1);
                }
            }
            return new StatusReport(id, report.restroomId(), report.reportedBy(), report.reporterName(),
                    report.issueType(), report.details(), status, null, now,
                    report.restroomLabel(), report.venueName());
        }
    }

    public List<StatusReport> findOpenReports() throws SQLException {
        List<StatusReport> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_OPEN);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs, true));
            }
        }
        return list;
    }

    public List<StatusReport> findByRestroomId(long restroomId) throws SQLException {
        List<StatusReport> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_RESTROOM)) {
            ps.setLong(1, restroomId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs, false));
                }
            }
        }
        return list;
    }

    public int countOpenCriticalFlagsSince(long restroomId, LocalDateTime since) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_COUNT_CRITICAL_SINCE)) {
            ps.setLong(1, restroomId);
            ps.setString(2, DateTimeUtil.toIso(since));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public void updateStatus(long reportId, FlagStatus newStatus, Long resolvedBy) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_UPDATE_STATUS)) {
            ps.setString(1, newStatus.name());
            if (resolvedBy != null) {
                ps.setLong(2, resolvedBy);
            } else {
                ps.setNull(2, Types.INTEGER);
            }
            ps.setLong(3, reportId);
            ps.executeUpdate();
        }
    }

    private StatusReport mapRow(ResultSet rs, boolean withRestroomInfo) throws SQLException {
        long repBy = rs.getLong("reported_by");
        Long repByObj = rs.wasNull() ? null : repBy;
        long resBy = rs.getLong("resolved_by");
        Long resByObj = rs.wasNull() ? null : resBy;
        String venueName = withRestroomInfo ? rs.getString("venue_name") : null;
        String restroomLabel = null;
        if (withRestroomInfo) {
            String wing = rs.getString("building_wing");
            String wingPart = (wing != null && !wing.isBlank()) ? wing + " • " : "";
            restroomLabel = venueName + " — " + wingPart + rs.getString("floor_level")
                    + " (" + rs.getString("landmark_hint") + ")";
        }
        return new StatusReport(
                rs.getLong("id"),
                rs.getLong("restroom_id"),
                repByObj,
                rs.getString("reporter_name"),
                FlagIssueType.valueOf(rs.getString("issue_type")),
                rs.getString("details"),
                FlagStatus.valueOf(rs.getString("status")),
                resByObj,
                DateTimeUtil.fromIso(rs.getString("created_at")),
                restroomLabel,
                venueName
        );
    }
}

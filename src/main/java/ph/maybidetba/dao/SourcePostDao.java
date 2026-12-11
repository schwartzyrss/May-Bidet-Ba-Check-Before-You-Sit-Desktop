package ph.maybidetba.dao;

import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.SourcePost;
import ph.maybidetba.util.DateTimeUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class SourcePostDao {

    private static final String SQL_UPSERT =
            "INSERT INTO source_posts (post_hash, restroom_id, source_url, post_date, raw_text, " +
            "extraction_confidence, needs_manual_review, ingested_at) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?) " +
            "ON CONFLICT(post_hash) DO UPDATE SET " +
            "restroom_id = excluded.restroom_id, source_url = excluded.source_url, " +
            "post_date = excluded.post_date, raw_text = excluded.raw_text, " +
            "extraction_confidence = excluded.extraction_confidence, " +
            "needs_manual_review = excluded.needs_manual_review";

    private static final String SQL_FIND_BY_RESTROOM =
            "SELECT id, post_hash, restroom_id, source_url, post_date, raw_text, " +
            "extraction_confidence, needs_manual_review, ingested_at " +
            "FROM source_posts WHERE restroom_id = ? ORDER BY COALESCE(post_date, ingested_at) DESC";

    private static final String SQL_FIND_ALL =
            "SELECT id, post_hash, restroom_id, source_url, post_date, raw_text, " +
            "extraction_confidence, needs_manual_review, ingested_at " +
            "FROM source_posts ORDER BY ingested_at DESC";

    private final DatabaseManager db;

    public SourcePostDao(DatabaseManager db) {
        this.db = db;
    }

    public void upsert(SourcePost post) throws SQLException {
        LocalDateTime now = post.ingestedAt() != null ? post.ingestedAt() : LocalDateTime.now();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_UPSERT)) {
            ps.setString(1, post.postHash());
            if (post.restroomId() != null) {
                ps.setLong(2, post.restroomId());
            } else {
                ps.setNull(2, Types.INTEGER);
            }
            ps.setString(3, post.sourceUrl());
            ps.setString(4, post.postDate());
            ps.setString(5, post.rawText());
            ps.setString(6, post.extractionConfidence() != null ? post.extractionConfidence() : "MEDIUM");
            ps.setInt(7, post.needsManualReview() ? 1 : 0);
            ps.setString(8, DateTimeUtil.toIso(now));
            ps.executeUpdate();
        }
    }

    public List<SourcePost> findByRestroomId(long restroomId) throws SQLException {
        List<SourcePost> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_RESTROOM)) {
            ps.setLong(1, restroomId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        }
        return list;
    }

    public List<SourcePost> findAll() throws SQLException {
        List<SourcePost> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_ALL);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        }
        return list;
    }

    private SourcePost mapRow(ResultSet rs) throws SQLException {
        long rid = rs.getLong("restroom_id");
        Long restroomId = rs.wasNull() ? null : rid;
        return new SourcePost(
                rs.getLong("id"),
                rs.getString("post_hash"),
                restroomId,
                rs.getString("source_url"),
                rs.getString("post_date"),
                rs.getString("raw_text"),
                rs.getString("extraction_confidence"),
                rs.getInt("needs_manual_review") == 1,
                DateTimeUtil.fromIso(rs.getString("ingested_at"))
        );
    }
}

package ph.maybidetba.dao;

import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.User;
import ph.maybidetba.model.UserRole;
import ph.maybidetba.util.DateTimeUtil;
import ph.maybidetba.util.PasswordUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class UserDao {

    private static final String SQL_INSERT =
            "INSERT INTO users (username, password_hash, display_name, role, created_at) VALUES (?, ?, ?, ?, ?)";
    private static final String SQL_FIND_BY_USERNAME =
            "SELECT id, username, password_hash, display_name, role, created_at FROM users WHERE username = ?";
    private static final String SQL_FIND_ALL =
            "SELECT id, username, password_hash, display_name, role, created_at FROM users ORDER BY id ASC";
    private static final String SQL_UPDATE_ROLE =
            "UPDATE users SET role = ? WHERE id = ?";

    private final DatabaseManager db;

    public UserDao(DatabaseManager db) {
        this.db = db;
    }

    public User insert(User user) throws SQLException {
        LocalDateTime now = user.createdAt() != null ? user.createdAt() : LocalDateTime.now();
        String hash = user.passwordHash() != null ? user.passwordHash() : PasswordUtil.hash("changeme");
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_INSERT, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, user.username());
            ps.setString(2, hash);
            ps.setString(3, user.displayName());
            ps.setString(4, user.role().name());
            ps.setString(5, DateTimeUtil.toIso(now));
            ps.executeUpdate();
            long id = user.id();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    id = keys.getLong(1);
                }
            }
            return new User(id, user.username(), hash, user.displayName(), user.role(), now);
        }
    }

    public Optional<User> findByUsername(String username) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_USERNAME)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public Optional<User> findByEmail(String email) throws SQLException {
        if (email == null || email.isBlank()) return Optional.empty();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT id, username, password_hash, display_name, role, created_at FROM users WHERE LOWER(email) = LOWER(?)")) {
            ps.setString(1, email.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public Optional<User> findByCloudAuthId(String cloudAuthId) throws SQLException {
        if (cloudAuthId == null || cloudAuthId.isBlank()) return Optional.empty();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT id, username, password_hash, display_name, role, created_at FROM users WHERE cloud_auth_id = ?")) {
            ps.setString(1, cloudAuthId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    /**
     * Inserts or links a locally cached user record for a Supabase Auth member so local SQLite foreign keys
     * (reviews, favorites, audit_logs) work seamlessly across Desktop and Mobile PWA.
     */
    public User upsertCloudAuthUser(String cloudAuthId, String email, String preferredUsername, String displayName)
            throws SQLException {
        String cleanEmail = email != null ? email.trim().toLowerCase() : null;
        String cleanAuthId = cloudAuthId != null ? cloudAuthId.trim() : null;
        String safeDisplay = (displayName != null && !displayName.isBlank())
                ? displayName.trim()
                : (cleanEmail != null ? cleanEmail.split("@")[0] : "Member");

        Optional<User> existing = findByCloudAuthId(cleanAuthId);
        if (existing.isEmpty() && cleanEmail != null) {
            existing = findByEmail(cleanEmail);
        }
        String candidateUser = normalizeUsernameCandidate(preferredUsername, cleanEmail);
        if (existing.isEmpty() && candidateUser != null) {
            Optional<User> byUser = findByUsername(candidateUser);
            if (byUser.isPresent()) {
                existing = byUser;
            }
        }

        if (existing.isPresent()) {
            User u = existing.get();
            try (Connection conn = db.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "UPDATE users SET cloud_auth_id = COALESCE(?, cloud_auth_id), email = COALESCE(?, email), display_name = ? WHERE id = ?")) {
                ps.setString(1, cleanAuthId);
                ps.setString(2, cleanEmail);
                ps.setString(3, safeDisplay);
                ps.setLong(4, u.id());
                ps.executeUpdate();
            }
            return new User(u.id(), u.username(), u.passwordHash(), safeDisplay, u.role(), u.createdAt());
        }

        String uniqueUsername = candidateUser != null ? candidateUser : "member";
        int suffix = 1;
        while (findByUsername(uniqueUsername).isPresent()) {
            uniqueUsername = candidateUser + "_" + (++suffix);
        }

        LocalDateTime now = LocalDateTime.now();
        String randomHash = PasswordUtil.hash("supabase-auth-" + (cleanAuthId != null ? cleanAuthId : System.nanoTime()));
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO users (username, password_hash, display_name, role, created_at, cloud_auth_id, email) VALUES (?, ?, ?, ?, ?, ?, ?)",
                     Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, uniqueUsername);
            ps.setString(2, randomHash);
            ps.setString(3, safeDisplay);
            ps.setString(4, UserRole.CONTRIBUTOR.name());
            ps.setString(5, DateTimeUtil.toIso(now));
            ps.setString(6, cleanAuthId);
            ps.setString(7, cleanEmail);
            ps.executeUpdate();
            long id = 0;
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    id = keys.getLong(1);
                }
            }
            return new User(id, uniqueUsername, randomHash, safeDisplay, UserRole.CONTRIBUTOR, now);
        }
    }

    private static String normalizeUsernameCandidate(String preferred, String email) {
        String raw = (preferred != null && !preferred.isBlank())
                ? preferred
                : (email != null && email.contains("@") ? email.substring(0, email.indexOf('@')) : "member");
        String cleaned = raw.trim().toLowerCase().replaceAll("[^a-z0-9_.-]", "_");
        if (cleaned.length() < 3) {
            cleaned = cleaned + "_user";
        }
        if (cleaned.length() > 30) {
            cleaned = cleaned.substring(0, 30);
        }
        return cleaned;
    }

    public List<User> findAll() throws SQLException {
        List<User> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_ALL);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        }
        return list;
    }

    public void updateRole(long userId, UserRole newRole) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_UPDATE_ROLE)) {
            ps.setString(1, newRole.name());
            ps.setLong(2, userId);
            ps.executeUpdate();
        }
    }

    public void ensureDefaultUsers() throws SQLException {
        if (findByUsername("viewer").isEmpty()) {
            insert(new User(0, "viewer", PasswordUtil.hash("viewer123"), "Guest Viewer", UserRole.VIEWER, LocalDateTime.now()));
        }
        if (findByUsername("contributor").isEmpty()) {
            insert(new User(0, "contributor", PasswordUtil.hash("contrib123"), "Juan Dela Cruz (Contributor)", UserRole.CONTRIBUTOR, LocalDateTime.now()));
        }
        if (findByUsername("moderator").isEmpty()) {
            insert(new User(0, "moderator", PasswordUtil.hash("mod123"), "Maria Santos (Moderator)", UserRole.MODERATOR, LocalDateTime.now()));
        }
        if (findByUsername("admin").isEmpty()) {
            insert(new User(0, "admin", PasswordUtil.hash("admin123"), "Admin Ops", UserRole.ADMIN, LocalDateTime.now()));
        }
    }

    private User mapRow(ResultSet rs) throws SQLException {
        return new User(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("password_hash"),
                rs.getString("display_name"),
                UserRole.valueOf(rs.getString("role")),
                DateTimeUtil.fromIso(rs.getString("created_at"))
        );
    }
}

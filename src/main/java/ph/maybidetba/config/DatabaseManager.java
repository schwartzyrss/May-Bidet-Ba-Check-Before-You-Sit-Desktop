package ph.maybidetba.config;

import ph.maybidetba.util.DateTimeUtil;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

public class DatabaseManager {

    public static final String DEFAULT_DB_DIR = "data";
    public static final String DEFAULT_DB_FILE = "maybidetba.db";

    private static final List<String> MIGRATIONS = List.of(
            "V1__init",
            "V2__indexes",
            "V3__favorites",
            "V4__source_posts",
            "V5__cloud_uuids_and_auth"
    );

    private final String jdbcUrl;
    private final Path dbFilePath;

    public DatabaseManager() {
        this(resolveDefaultDbPath());
    }

    public static Path resolveDefaultDbPath() {
        String appHome = System.getProperty("maybidetba.home");
        if (appHome != null && !appHome.isBlank()) {
            return Paths.get(appHome.trim(), DEFAULT_DB_DIR, DEFAULT_DB_FILE);
        }
        return Paths.get(DEFAULT_DB_DIR, DEFAULT_DB_FILE);
    }

    public DatabaseManager(Path dbFilePath) {
        this.dbFilePath = dbFilePath;
        this.jdbcUrl = "jdbc:sqlite:" + dbFilePath.toAbsolutePath();
    }

    public Path getDbFilePath() {
        return dbFilePath;
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    public Connection getConnection() throws SQLException {
        Connection conn = DriverManager.getConnection(jdbcUrl);
        try (PreparedStatement fk = conn.prepareStatement("PRAGMA foreign_keys = ON");
             PreparedStatement busy = conn.prepareStatement("PRAGMA busy_timeout = 5000")) {
            fk.execute();
            busy.execute();
        }
        return conn;
    }

    public void initialize() {
        try {
            if (dbFilePath.getParent() != null) {
                Files.createDirectories(dbFilePath.getParent());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create database directory: " + dbFilePath.getParent(), e);
        }

        try (Connection conn = getConnection()) {
            enableWalMode(conn);
            for (String version : MIGRATIONS) {
                applyMigration(conn, version, "/db/migrations/" + version + ".sql");
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to initialize SQLite database", e);
        }
    }

    private void enableWalMode(Connection conn) throws SQLException {
        try (PreparedStatement wal = conn.prepareStatement("PRAGMA journal_mode = WAL");
             ResultSet rs = wal.executeQuery()) {
            rs.next();
        }
        try (PreparedStatement sync = conn.prepareStatement("PRAGMA synchronous = NORMAL")) {
            sync.execute();
        }
    }

    private void applyMigration(Connection conn, String version, String resourcePath) throws SQLException {
        if (isMigrationApplied(conn, version)) {
            return;
        }
        String sql = readResource(resourcePath);
        String[] statements = sql.split(";");
        boolean prevAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            for (String raw : statements) {
                String stmt = raw.trim();
                if (stmt.isEmpty()) {
                    continue;
                }
                try (PreparedStatement ps = conn.prepareStatement(stmt)) {
                    ps.execute();
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO schema_migrations (version, applied_at) VALUES (?, ?)")) {
                ps.setString(1, version);
                ps.setString(2, DateTimeUtil.toIso(LocalDateTime.now()));
                ps.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(prevAutoCommit);
        }
    }

    private boolean isMigrationApplied(Connection conn, String version) {
        try (PreparedStatement checkTable = conn.prepareStatement(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='schema_migrations'");
             ResultSet rs = checkTable.executeQuery()) {
            if (!rs.next()) {
                return false;
            }
        } catch (SQLException e) {
            return false;
        }

        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM schema_migrations WHERE version = ?")) {
            ps.setString(1, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            return false;
        }
    }

    private String readResource(String resourcePath) {
        try (InputStream is = getClass().getResourceAsStream(resourcePath)) {
            if (is == null) {
                throw new IllegalStateException("Migration resource not found: " + resourcePath);
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                return reader.lines().collect(Collectors.joining("\n"));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read migration resource: " + resourcePath, e);
        }
    }
}

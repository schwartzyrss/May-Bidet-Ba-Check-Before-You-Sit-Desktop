package ph.maybidetba.service;

import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.Restroom;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class DataManagerService {

    private static final String SQL_VACUUM_INTO = "VACUUM INTO ?";
    private static final String SQL_PROBE_RESTROOMS =
            "SELECT name FROM sqlite_master WHERE type='table' AND name='restrooms'";

    private final DatabaseManager db;

    public DataManagerService(DatabaseManager db) {
        this.db = db;
    }

    public void exportRestroomsCsv(List<Restroom> restrooms, Path outputPath) throws IOException {
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        StringBuilder sb = new StringBuilder();
        sb.append("ID,Venue,Category,CityMunicipality,ProvinceRegion,BuildingWing,Floor,LandmarkHint,GenderAccess,BidetStatus,BidetType,FeePHP,PWD,Tissue,Soap,Lock,Aircon,WeightedScore,Badge,VerificationStatus,ReviewCount\n");
        for (Restroom r : restrooms) {
            sb.append(r.id()).append(',')
                    .append(csv(r.venueName())).append(',')
                    .append(csv(r.venueCategory())).append(',')
                    .append(csv(r.venueCity())).append(',')
                    .append(csv(r.venueProvince())).append(',')
                    .append(csv(r.buildingWing())).append(',')
                    .append(csv(r.floorLevel())).append(',')
                    .append(csv(r.landmarkHint())).append(',')
                    .append(csv(r.genderAccess() != null ? r.genderAccess().name() : "")).append(',')
                    .append(csv(r.bidetStatus() != null ? r.bidetStatus().name() : "")).append(',')
                    .append(csv(r.bidetType() != null ? r.bidetType().name() : "")).append(',')
                    .append(String.format("%.2f", r.accessFeePhp())).append(',')
                    .append(r.pwdAccessible()).append(',')
                    .append(r.hasTissue()).append(',')
                    .append(r.hasSoap()).append(',')
                    .append(r.hasWorkingLock()).append(',')
                    .append(r.hasAircon()).append(',')
                    .append(String.format("%.2f", r.weightedScore())).append(',')
                    .append(csv(r.badge())).append(',')
                    .append(csv(r.verificationStatus() != null ? r.verificationStatus().name() : "")).append(',')
                    .append(r.reviewCount())
                    .append('\n');
        }
        Files.writeString(outputPath, sb.toString(), StandardCharsets.UTF_8);
    }

    public void backupDatabase(Path destination) throws SQLException, IOException {
        if (destination.getParent() != null) {
            Files.createDirectories(destination.getParent());
        }
        Files.deleteIfExists(destination);
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_VACUUM_INTO)) {
            ps.setString(1, destination.toAbsolutePath().toString());
            ps.execute();
        }
    }

    public void restoreDatabase(Path source) throws SQLException, IOException {
        if (!Files.exists(source)) {
            throw new IllegalArgumentException("Backup file does not exist: " + source);
        }
        String probeUrl = "jdbc:sqlite:" + source.toAbsolutePath();
        try (Connection probe = DriverManager.getConnection(probeUrl);
             PreparedStatement ps = probe.prepareStatement(SQL_PROBE_RESTROOMS);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new IllegalArgumentException("Selected file is not a valid May Bidet Ba database backup.");
            }
        }
        Path target = db.getDbFilePath();
        if (target.getParent() != null) {
            Files.createDirectories(target.getParent());
        }
        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        db.initialize();
    }

    private String csv(String s) {
        if (s == null) {
            return "\"\"";
        }
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}

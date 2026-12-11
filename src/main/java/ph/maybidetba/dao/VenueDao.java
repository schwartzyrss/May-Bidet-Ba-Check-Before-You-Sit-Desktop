package ph.maybidetba.dao;

import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.Venue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class VenueDao {

    private static final String SQL_INSERT =
            "INSERT INTO venues (name, category, city_municipality, province_region, address_notes, latitude, longitude) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?)";
    private static final String SQL_FIND_BY_ID =
            "SELECT id, name, category, city_municipality, province_region, address_notes, latitude, longitude FROM venues WHERE id = ?";
    private static final String SQL_FIND_BY_CITY_LIKE =
            "SELECT id, name, category, city_municipality, province_region, address_notes, latitude, longitude " +
            "FROM venues WHERE LOWER(city_municipality) = LOWER(?) ORDER BY name ASC";
    private static final String SQL_FIND_ALL =
            "SELECT id, name, category, city_municipality, province_region, address_notes, latitude, longitude " +
            "FROM venues ORDER BY name ASC";

    private final DatabaseManager db;

    public VenueDao(DatabaseManager db) {
        this.db = db;
    }

    public Venue insert(Venue venue) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_INSERT, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, venue.name().trim());
            ps.setString(2, venue.category().trim());
            ps.setString(3, venue.cityMunicipality().trim());
            ps.setString(4, venue.provinceRegion().trim());
            ps.setString(5, venue.addressNotes() != null ? venue.addressNotes().trim() : "");
            if (venue.latitude() != null) {
                ps.setDouble(6, venue.latitude());
            } else {
                ps.setNull(6, Types.REAL);
            }
            if (venue.longitude() != null) {
                ps.setDouble(7, venue.longitude());
            } else {
                ps.setNull(7, Types.REAL);
            }
            ps.executeUpdate();
            long id = venue.id();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    id = keys.getLong(1);
                }
            }
            return new Venue(id, venue.name().trim(), venue.category().trim(),
                    venue.cityMunicipality().trim(), venue.provinceRegion().trim(),
                    venue.addressNotes() != null ? venue.addressNotes().trim() : "",
                    venue.latitude(), venue.longitude());
        }
    }

    public Optional<Venue> findById(long id) throws SQLException {
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_ID)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public List<Venue> findByCityIgnoreCase(String cityMunicipality) throws SQLException {
        List<Venue> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_CITY_LIKE)) {
            ps.setString(1, cityMunicipality.trim());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        }
        return list;
    }

    public List<Venue> findAll() throws SQLException {
        List<Venue> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_ALL);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        }
        return list;
    }

    private Venue mapRow(ResultSet rs) throws SQLException {
        double lat = rs.getDouble("latitude");
        Double latObj = rs.wasNull() ? null : lat;
        double lon = rs.getDouble("longitude");
        Double lonObj = rs.wasNull() ? null : lon;
        return new Venue(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getString("city_municipality"),
                rs.getString("province_region"),
                rs.getString("address_notes"),
                latObj,
                lonObj
        );
    }
}

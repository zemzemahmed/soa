package com.locadrive.flotte.repository;

import com.locadrive.flotte.model.VehiclePosition;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * PostgreSQL JDBC implementation of {@link PositionRepository} storing the latest GPS position per vehicle.
 */
public class JdbcPositionRepository implements PositionRepository {

    private static final String SQL_UPSERT =
            """
            INSERT INTO vehicle_positions (vehicule_id, latitude, longitude, vitesse, recorded_at, kilometrage)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (vehicule_id) DO UPDATE SET
                latitude = EXCLUDED.latitude,
                longitude = EXCLUDED.longitude,
                vitesse = EXCLUDED.vitesse,
                recorded_at = EXCLUDED.recorded_at,
                kilometrage = EXCLUDED.kilometrage
            """;
    private static final String SQL_FIND_BY_VEHICLE =
            "SELECT vehicule_id, latitude, longitude, vitesse, recorded_at, kilometrage "
                    + "FROM vehicle_positions WHERE vehicule_id = ?";
    private static final String SQL_FIND_ALL =
            "SELECT vehicule_id, latitude, longitude, vitesse, recorded_at, kilometrage "
                    + "FROM vehicle_positions ORDER BY vehicule_id";

    private final DataSource dataSource;

    public JdbcPositionRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    }

    @Override
    public void saveLatestPosition(VehiclePosition position) {
        Objects.requireNonNull(position, "position must not be null");
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_UPSERT)) {
            ps.setString(1, position.vehiculeId());
            ps.setDouble(2, position.latitude());
            ps.setDouble(3, position.longitude());
            ps.setDouble(4, position.vitesse());
            ps.setTimestamp(5, Timestamp.from(position.timestamp().truncatedTo(ChronoUnit.MICROS)));
            ps.setDouble(6, position.kilometrage());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de saveLatestPosition(" + position.vehiculeId() + ")", e);
        }
    }

    @Override
    public Optional<VehiclePosition> findLatestPosition(String vehiculeId) {
        if (vehiculeId == null) {
            return Optional.empty();
        }
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_VEHICLE)) {
            ps.setString(1, vehiculeId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de findLatestPosition(" + vehiculeId + ")", e);
        }
    }

    @Override
    public Map<String, VehiclePosition> findAllLatestPositions() {
        Map<String, VehiclePosition> result = new LinkedHashMap<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_ALL);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                VehiclePosition position = mapRow(rs);
                result.put(position.vehiculeId(), position);
            }
            return Map.copyOf(result);
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de findAllLatestPositions()", e);
        }
    }

    private static VehiclePosition mapRow(ResultSet rs) throws SQLException {
        return new VehiclePosition(
                rs.getString("vehicule_id"),
                rs.getDouble("latitude"),
                rs.getDouble("longitude"),
                rs.getDouble("vitesse"),
                rs.getTimestamp("recorded_at").toInstant(),
                rs.getDouble("kilometrage"));
    }
}

package com.locadrive.flotte.repository;

import com.locadrive.flotte.model.Vehicle;
import com.locadrive.flotte.model.VehicleStatus;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * JDBC implementation of {@link VehicleRepository} backed by PostgreSQL.
 */
public class JdbcVehicleRepository implements VehicleRepository {

    private static final String SQL_FIND_BY_ID =
            "SELECT id, registration_number, brand, model, status FROM vehicles WHERE id = ?";
    private static final String SQL_EXISTS_BY_ID =
            "SELECT 1 FROM vehicles WHERE id = ?";
    private static final String SQL_FIND_ALL =
            "SELECT id, registration_number, brand, model, status FROM vehicles ORDER BY id";
    private static final String SQL_UPSERT =
            """
            INSERT INTO vehicles (id, registration_number, brand, model, status)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (id) DO UPDATE SET
                registration_number = EXCLUDED.registration_number,
                brand = EXCLUDED.brand,
                model = EXCLUDED.model,
                status = EXCLUDED.status
            """;

    private final DataSource dataSource;

    public JdbcVehicleRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    }

    @Override
    public Optional<Vehicle> findById(String vehiculeId) {
        if (vehiculeId == null) {
            return Optional.empty();
        }
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_ID)) {
            ps.setString(1, vehiculeId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de findById(" + vehiculeId + ")", e);
        }
    }

    @Override
    public boolean existsById(String vehiculeId) {
        if (vehiculeId == null) {
            return false;
        }
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_EXISTS_BY_ID)) {
            ps.setString(1, vehiculeId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de existsById(" + vehiculeId + ")", e);
        }
    }

    @Override
    public List<Vehicle> findAll() {
        List<Vehicle> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_ALL);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(mapRow(rs));
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de findAll()", e);
        }
    }

    @Override
    public Vehicle save(Vehicle vehicle) {
        Objects.requireNonNull(vehicle, "vehicle must not be null");
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_UPSERT)) {
            ps.setString(1, vehicle.id());
            ps.setString(2, vehicle.registrationNumber());
            ps.setString(3, vehicle.brand());
            ps.setString(4, vehicle.model());
            ps.setString(5, vehicle.status().name());
            ps.executeUpdate();
            return vehicle;
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de save(" + vehicle.id() + ")", e);
        }
    }

    private static Vehicle mapRow(ResultSet rs) throws SQLException {
        return new Vehicle(
                rs.getString("id"),
                rs.getString("registration_number"),
                rs.getString("brand"),
                rs.getString("model"),
                VehicleStatus.valueOf(rs.getString("status")));
    }
}

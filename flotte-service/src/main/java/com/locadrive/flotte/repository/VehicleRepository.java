package com.locadrive.flotte.repository;

import com.locadrive.flotte.model.Vehicle;

import java.util.List;
import java.util.Optional;

/**
 * Repository contract for accessing fleet vehicle records.
 * Designed to allow swapping in a PostgreSQL/JDBC/JPA implementation without altering business or gRPC layers.
 */
public interface VehicleRepository {

    Optional<Vehicle> findById(String vehiculeId);

    boolean existsById(String vehiculeId);

    List<Vehicle> findAll();

    Vehicle save(Vehicle vehicle);
}

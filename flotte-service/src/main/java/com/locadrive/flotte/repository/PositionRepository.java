package com.locadrive.flotte.repository;

import com.locadrive.flotte.model.VehiclePosition;

import java.util.Map;
import java.util.Optional;

/**
 * Repository contract for storing and retrieving the latest known GPS position of each vehicle.
 */
public interface PositionRepository {

    void saveLatestPosition(VehiclePosition position);

    Optional<VehiclePosition> findLatestPosition(String vehiculeId);

    Map<String, VehiclePosition> findAllLatestPositions();
}

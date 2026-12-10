package com.locadrive.flotte.repository;

import com.locadrive.flotte.model.VehiclePosition;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory {@link PositionRepository} storing each vehicle's latest GPS position.
 */
public class InMemoryPositionRepository implements PositionRepository {

    private final ConcurrentHashMap<String, VehiclePosition> latestPositions = new ConcurrentHashMap<>();

    @Override
    public void saveLatestPosition(VehiclePosition position) {
        Objects.requireNonNull(position, "position must not be null");
        latestPositions.put(position.vehiculeId(), position);
    }

    @Override
    public Optional<VehiclePosition> findLatestPosition(String vehiculeId) {
        if (vehiculeId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(latestPositions.get(vehiculeId));
    }

    @Override
    public Map<String, VehiclePosition> findAllLatestPositions() {
        return Map.copyOf(latestPositions);
    }
}

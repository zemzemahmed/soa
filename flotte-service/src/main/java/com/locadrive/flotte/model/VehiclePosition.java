package com.locadrive.flotte.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Latest or streamed GPS telemetry reading for a vehicle.
 */
public record VehiclePosition(
        String vehiculeId,
        double latitude,
        double longitude,
        double vitesse,
        Instant timestamp) {

    public VehiclePosition {
        Objects.requireNonNull(vehiculeId, "vehiculeId must not be null");
        Objects.requireNonNull(timestamp, "timestamp must not be null");
    }
}

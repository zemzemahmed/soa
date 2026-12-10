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
        Instant timestamp,
        double kilometrage) {

    public VehiclePosition {
        Objects.requireNonNull(vehiculeId, "vehiculeId must not be null");
        Objects.requireNonNull(timestamp, "timestamp must not be null");
        if (!Double.isFinite(kilometrage) || kilometrage < 0.0) {
            throw new IllegalArgumentException("kilometrage must be finite and >= 0");
        }
    }

    public VehiclePosition(
            String vehiculeId,
            double latitude,
            double longitude,
            double vitesse,
            Instant timestamp) {
        this(vehiculeId, latitude, longitude, vitesse, timestamp, 0.0);
    }
}

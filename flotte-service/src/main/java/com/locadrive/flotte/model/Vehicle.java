package com.locadrive.flotte.model;

import java.util.Objects;

/**
 * Minimal vehicle domain representation required by the fleet gRPC service.
 */
public record Vehicle(
        String id,
        String registrationNumber,
        String brand,
        String model,
        VehicleStatus status) {

    public Vehicle {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(registrationNumber, "registrationNumber must not be null");
        Objects.requireNonNull(brand, "brand must not be null");
        Objects.requireNonNull(model, "model must not be null");
        Objects.requireNonNull(status, "status must not be null");
        if (id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
    }

    public boolean isOperational() {
        return status == VehicleStatus.AVAILABLE;
    }
}

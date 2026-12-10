package com.locadrive.flotte.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Represents a time-bounded reservation block on a vehicle.
 */
public record ReservationBlock(
        String reservationId,
        String vehiculeId,
        Instant dateDebut,
        Instant dateFin,
        Instant createdAt) {

    public ReservationBlock {
        Objects.requireNonNull(reservationId, "reservationId must not be null");
        Objects.requireNonNull(vehiculeId, "vehiculeId must not be null");
        Objects.requireNonNull(dateDebut, "dateDebut must not be null");
        Objects.requireNonNull(dateFin, "dateFin must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        if (!dateDebut.isBefore(dateFin)) {
            throw new IllegalArgumentException("dateDebut must be strictly before dateFin");
        }
    }

    /**
     * Checks half-open interval overlap: newStart < existingEnd AND newEnd > existingStart.
     */
    public boolean overlaps(Instant newStart, Instant newEnd) {
        return newStart.isBefore(dateFin) && newEnd.isAfter(dateDebut);
    }

    /**
     * Checks whether another block request carries the exact same reservation identity and period.
     */
    public boolean matchesBookingDetails(String otherVehiculeId, Instant otherStart, Instant otherEnd) {
        return vehiculeId.equals(otherVehiculeId)
                && dateDebut.equals(otherStart)
                && dateFin.equals(otherEnd);
    }
}

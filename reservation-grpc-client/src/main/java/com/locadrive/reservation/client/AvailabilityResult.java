package com.locadrive.reservation.client;

/**
 * Result returned by {@code VerifierDisponibilite}.
 */
public record AvailabilityResult(String vehiculeId, boolean disponible, String message) {
}

package com.locadrive.reservation.client;

/**
 * Result returned by {@code LibererVehicule}.
 */
public record ReleaseResult(boolean success, String message, int blocsLiberes) {
}

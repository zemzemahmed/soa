package com.locadrive.reservation.client;

/**
 * Result returned by {@code BloquerVehicule}.
 */
public record BlockResult(boolean success, String message) {
}

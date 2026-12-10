package com.locadrive.flotte.service;

/**
 * Domain result of checking vehicle availability for a rental period.
 */
public record AvailabilityDecision(String vehiculeId, boolean disponible, String message) {
}

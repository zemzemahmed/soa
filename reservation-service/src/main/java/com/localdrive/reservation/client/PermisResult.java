package com.localdrive.reservation.client;

/**
 * Outcome of a permit verification.
 *
 * @param valide  whether the permit is valid
 * @param verifie false when the permit service could not be reached (fallback path)
 */
public record PermisResult(boolean valide, boolean verifie) {

    public static PermisResult accepted() {
        return new PermisResult(true, true);
    }

    public static PermisResult rejected() {
        return new PermisResult(false, true);
    }

    public static PermisResult unavailable() {
        return new PermisResult(false, false);
    }
}

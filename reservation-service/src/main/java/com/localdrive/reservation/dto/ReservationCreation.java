package com.localdrive.reservation.dto;

/**
 * Result of the reservation creation use case.
 *
 * @param pendingVerification true when the permit service was unavailable and the
 *                            reservation was saved as EN_ATTENTE_VERIFICATION (HTTP 202).
 */
public record ReservationCreation(ReservationResponse reservation, boolean pendingVerification) {
}

package com.locadrive.flotte.exception;

/**
 * Raised when a vehicle cannot be blocked (overlapping reservation, operational status, or reservation ID conflict).
 */
public class VehicleUnavailableException extends RuntimeException {
    public VehicleUnavailableException(String message) {
        super(message);
    }
}

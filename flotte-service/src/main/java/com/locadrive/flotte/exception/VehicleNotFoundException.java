package com.locadrive.flotte.exception;

/**
 * Raised when a requested vehicle ID does not exist in the fleet repository.
 */
public class VehicleNotFoundException extends RuntimeException {
    public VehicleNotFoundException(String vehiculeId) {
        super("Vehicule introuvable : " + vehiculeId);
    }
}

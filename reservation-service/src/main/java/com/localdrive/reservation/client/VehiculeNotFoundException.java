package com.localdrive.reservation.client;

public class VehiculeNotFoundException extends RuntimeException {

    public VehiculeNotFoundException(String message) {
        super(message);
    }
}

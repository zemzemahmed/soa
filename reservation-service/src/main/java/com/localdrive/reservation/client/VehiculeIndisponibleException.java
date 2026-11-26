package com.localdrive.reservation.client;

public class VehiculeIndisponibleException extends RuntimeException {

    public VehiculeIndisponibleException(String message) {
        super(message);
    }
}
